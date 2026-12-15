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

@Serializable
data class ZoneProvince(val id: String, val name: String, val bbox: Bbox)

@Serializable
data class ZoneRegion(val id: String, val name: String, val ref: String? = null, val bbox: Bbox, val provinces: List<ZoneProvince> = emptyList())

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
