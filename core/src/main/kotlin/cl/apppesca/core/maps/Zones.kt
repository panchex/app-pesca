package cl.apppesca.core.maps

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** Rectángulo geográfico en grados (sur, oeste, norte, este). */
@Serializable
data class Bbox(val south: Double, val west: Double, val north: Double, val east: Double) {
    val isValid get() = south < north && west < east && south >= -90 && north <= 90 && west >= -180 && east <= 180

    /**
     * Recorte para descargar: deja fuera la Antártica (al sur de 56,5° S) y, si el área cruza al
     * continente, las islas lejanas al oeste de 76° O (Juan Fernández, Desventuradas). Un área que está
     * entera al oeste (Isla de Pascua) se deja tal cual.
     */
    fun clampForDownload(): Bbox {
        val s = max(south, MIN_LAT)
        val w = if (east > MAINLAND_WEST) max(west, MAINLAND_WEST) else west
        return Bbox(min(s, north - 0.01), w, north, east)
    }

    companion object {
        const val MIN_LAT = -56.5
        const val MAINLAND_WEST = -76.0
    }
}

/**
 * Contornos simplificados (opcional): anillos exteriores como listas de [lon, lat]. Sirven para saber
 * en qué región y provincia cae un punto sin enviarlo a ningún servidor.
 */
@Serializable
data class ZoneProvince(val id: String, val name: String, val bbox: Bbox, val rings: List<List<List<Double>>> = emptyList())

@Serializable
data class ZoneRegion(
    val id: String,
    val name: String,
    val ref: String? = null,
    val bbox: Bbox,
    val provinces: List<ZoneProvince> = emptyList(),
    val rings: List<List<List<Double>>> = emptyList(),
)

/** Región y provincia sugeridas para un punto. exact = cayó dentro de un contorno; si no, es por rectángulo. */
data class ZoneGuess(val region: ZoneRegion, val province: ZoneProvince?, val exact: Boolean)

/**
 * Busca la región y la provincia de un punto en el teléfono. Con contornos, usa el que contiene el
 * punto; sin contornos (o si el punto cae en el mar, fuera de todos), elige el rectángulo donde el
 * punto queda más adentro o, si no cae en ninguno, el más cercano a menos de [maxOutsideDeg] grados.
 */
object ZoneLocator {
    fun locate(file: ZonesFile, lat: Double, lon: Double, maxOutsideDeg: Double = 0.5): ZoneGuess? {
        val exactRegion = file.regions.firstOrNull { inside(it.rings, lat, lon) }
        val region = exactRegion ?: best(file.regions, { it.bbox }, lat, lon, maxOutsideDeg) ?: return null
        val exactProv = region.provinces.firstOrNull { inside(it.rings, lat, lon) }
        val prov = exactProv ?: best(region.provinces, { it.bbox }, lat, lon, maxOutsideDeg)
        return ZoneGuess(region, prov, exactRegion != null && (prov == null || exactProv != null))
    }

    private fun inside(rings: List<List<List<Double>>>, lat: Double, lon: Double): Boolean {
        var hit = false
        rings.forEach { r -> if (r.size >= 3 && inRing(r, lat, lon)) hit = !hit }
        return hit
    }

    private fun inRing(ring: List<List<Double>>, lat: Double, lon: Double): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val (xi, yi) = ring[i][0] to ring[i][1]
            val (xj, yj) = ring[j][0] to ring[j][1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** Margen: distancia (en grados) del punto al borde más cercano; negativa si está fuera. */
    private fun margin(b: Bbox, lat: Double, lon: Double): Double {
        val dy = min(lat - b.south, b.north - lat)
        val dx = min(lon - b.west, b.east - lon)
        return if (dy >= 0 && dx >= 0) min(dy, dx) else -kotlin.math.hypot(max(0.0, -dy), max(0.0, -dx))
    }

    private fun <T> best(items: List<T>, box: (T) -> Bbox, lat: Double, lon: Double, maxOutside: Double): T? =
        items.maxByOrNull { margin(box(it), lat, lon) }?.takeIf { margin(box(it), lat, lon) >= -maxOutside }
}

/**
 * Lista de regiones y provincias de Chile con su rectángulo, sacada de OpenStreetMap por
 * tools/maps/build_zones.py (se genera en GitHub Actions; no se escribe a mano).
 */
@Serializable
data class ZonesFile(
    val schema: String = "",
    val source: String = "",
    val generatedAt: String = "",
    val attribution: String = "",
    val regions: List<ZoneRegion> = emptyList(),
) {
    companion object {
        const val SCHEMA = "app-pesca/zones-v1"
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): ZonesFile = json.decodeFromString(serializer(), text)
    }
}

/** Conteo de teselas en la cuadrícula web (XYZ) que usan MapLibre y OpenFreeMap. */
object TileMath {
    fun tileX(lon: Double, z: Int): Int {
        val n = 1 shl z
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun tileY(lat: Double, z: Int): Int {
        val n = 1 shl z
        val l = lat.coerceIn(-85.0511, 85.0511) * PI / 180.0
        return floor((1.0 - ln(tan(l) + 1.0 / kotlin.math.cos(l)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun count(b: Bbox, z: Int): Long {
        val nx = (tileX(b.east, z) - tileX(b.west, z) + 1).toLong()
        val ny = (tileY(b.south, z) - tileY(b.north, z) + 1).toLong()
        return nx * ny
    }

    fun count(b: Bbox, minZ: Int, maxZ: Int): Long = (minZ..maxZ).sumOf { count(b, it) }

    /** Mayor zoom máximo (entre minZ y cap) cuya descarga no pasa de [limit] teselas, o null si ni minZ cabe. */
    fun bestMaxZoom(b: Bbox, minZ: Int, cap: Int, limit: Long): Int? {
        var best: Int? = null
        for (z in minZ..cap) {
            if (count(b, minZ, z) <= limit) best = z else break
        }
        return best
    }
}

/**
 * Límites de descarga sin conexión de OpenFreeMap (https://openfreemap.org/tos/, leído el 15-12-2026):
 * cada descarga, iniciada por el usuario, de a lo más 3.000 teselas y 50 MB, con a lo más 4 pedidos
 * en paralelo y un User-Agent propio de la app.
 */
object OfflineLimits {
    const val MAX_TILES = 3000L
    const val MAX_BYTES = 50L * 1024 * 1024
    const val MAX_PARALLEL = 4
    const val MIN_ZOOM = 5
    const val MAX_ZOOM = 14

    data class Plan(val bbox: Bbox, val minZoom: Int, val maxZoom: Int, val tiles: Long)

    /** Plan de descarga para un área: el mayor detalle que cabe en el límite, o null si no cabe. */
    fun plan(area: Bbox): Plan? {
        val b = area.clampForDownload()
        if (!b.isValid) return null
        val z = TileMath.bestMaxZoom(b, MIN_ZOOM, MAX_ZOOM, MAX_TILES) ?: return null
        return Plan(b, MIN_ZOOM, z, TileMath.count(b, MIN_ZOOM, z))
    }
}
