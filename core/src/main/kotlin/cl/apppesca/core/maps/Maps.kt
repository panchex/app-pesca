package cl.apppesca.core.maps

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.util.Locale

/** Paquetes de mapa offline por provincia (RF-9.3). Los archivos se sirven desde un servidor del dueño. */
@Serializable
data class MapPack(
    val id: String,
    val region: String,
    val name: String,
    val file: String,
    val sizeMB: Double? = null,
    val builtAt: String? = null,
)

@Serializable
data class MapPacksFile(
    val schema: String,
    val schemaVersion: Int,
    val label: String? = null,
    val baseUrl: String,
    val attribution: String,
    val packs: List<MapPack>,
) {
    companion object {
        const val SCHEMA = "app-pesca/map-packs"
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): MapPacksFile {
            val f = json.decodeFromString(serializer(), text)
            require(f.schema == SCHEMA) { "schema inesperado: ${f.schema}" }
            return f
        }
    }

    /** URL de descarga; null si la base aún es el marcador ${'$'}{MAPS_BASE_URL} (no configurada). */
    fun downloadUrl(pack: MapPack, configuredBase: String?): String? {
        val base = (configuredBase ?: baseUrl).trimEnd('/')
        if (base.isBlank() || base.contains("\${")) return null
        if (!base.startsWith("https://")) return null
        return "$base/${pack.file}"
    }
}

/**
 * Índice de mapas del servidor propio (`<base>/mapas/index.json`), que mantiene el servidor.
 * Un archivo por región y uno por provincia, con los ids OSM de data/maps/zones/chile-zonas.json
 * (por ejemplo r1568630). [bbox] es [oeste, sur, este, norte].
 */
@Serializable
data class ServerPack(
    val id: String,
    val name: String = "",
    val tipo: String = TIPO_PROVINCIA,
    val parentId: String? = null,
    val file: String,
    val sizeBytes: Long,
    val sha256: String,
    val builtAt: String = "",
    val maxZoom: Int = 14,
    val bbox: List<Double>? = null,
    val ref: String? = null,
) {
    val isRegion get() = tipo == TIPO_REGION

    companion object {
        const val TIPO_REGION = "region"
        const val TIPO_PROVINCIA = "provincia"
    }
}

@Serializable
data class MapIndex(val schema: String, val packs: List<ServerPack>) {
    /** Paquetes válidos por id (los que no cumplen el formato se ignoran). */
    val byId: Map<String, ServerPack> by lazy { packs.filter { isValid(it) }.associateBy { it.id } }

    companion object {
        const val SCHEMA = "app-pesca/map-index-v1"
        private val json = Json { ignoreUnknownKeys = true }
        private val idRx = Regex("^r[0-9]{1,12}$")
        private val fileRx = Regex("^[A-Za-z0-9._-]{1,120}\\.pmtiles$")
        private val shaRx = Regex("^[0-9a-f]{64}$")

        fun parse(text: String): MapIndex {
            val f = json.decodeFromString(serializer(), text)
            require(f.schema == SCHEMA) { "schema inesperado: ${f.schema}" }
            return f
        }

        fun isValid(p: ServerPack) = idRx.matches(p.id) && fileRx.matches(p.file) && shaRx.matches(p.sha256) &&
            p.sizeBytes > 0 && p.maxZoom in 0..16 && (p.tipo == ServerPack.TIPO_REGION || p.tipo == ServerPack.TIPO_PROVINCIA) &&
            (p.parentId == null || idRx.matches(p.parentId))

        /** `https://dominio` → URL del índice. */
        fun indexUrl(base: String) = "${base.trimEnd('/')}/mapas/index.json"
        fun fileUrl(base: String, p: ServerPack) = "${base.trimEnd('/')}/mapas/${p.file}"
    }
}

/**
 * Estilo MapLibre mínimo para un archivo vectorial local (pmtiles:// o mbtiles://).
 * Capas del esquema de Protomaps basemap (lo que produce tools/maps/extract_province.sh): earth, water, roads.
 * Sin etiquetas de texto: requieren fuentes (glyphs) locales, que quedan pendientes. Es un estilo de partida.
 */
object MapStyle {
    fun forLocalFile(absolutePath: String, attribution: String, dark: Boolean): String =
        forLocalFiles(listOf(absolutePath), attribution, dark)

    /**
     * Varios archivos del mismo esquema (mapa base y provincias bajadas del servidor): cada uno es una
     * fuente con sus capas; el primero queda abajo y las provincias, con más detalle, encima.
     */
    fun forLocalFiles(absolutePaths: List<String>, attribution: String, dark: Boolean): String {
        if (absolutePaths.isEmpty()) return emptyStyle(dark)
        val bg = if (dark) "#1f3b57" else "#aad3df" // mar: en Protomaps la tierra es la capa earth
        val water = if (dark) "#1f3b57" else "#aad3df"
        val road = if (dark) "#5b6670" else "#ffffff"
        val land = if (dark) "#1a2129" else "#f2efe9"
        val style = buildJsonObject {
            put("version", 8)
            put("name", "app-pesca-offline")
            putJsonObject("sources") {
                absolutePaths.forEachIndexed { i, path ->
                    val scheme = if (path.endsWith(".mbtiles")) "mbtiles" else "pmtiles"
                    putJsonObject(src(i)) {
                        put("type", "vector")
                        put("url", "$scheme://file://$path")
                        if (i == 0) put("attribution", attribution)
                    }
                }
            }
            putJsonArray("layers") {
                add(layer("fondo", "background", null, null, null, mapOf("background-color" to bg)))
                absolutePaths.indices.forEach { i ->
                    val sfx = if (i == 0) "" else "-$i"
                    add(layer("tierra$sfx", "fill", src(i), "earth", null, mapOf("fill-color" to land)))
                    add(layer("agua$sfx", "fill", src(i), "water", null, mapOf("fill-color" to water)))
                    add(layer("caminos$sfx", "line", src(i), "roads", null, mapOf("line-color" to road)))
                }
            }
        }
        return style.toString()
    }

    /** Estilo sin fuentes: solo el color de fondo. */
    fun emptyStyle(dark: Boolean): String = buildJsonObject {
        put("version", 8)
        put("name", "app-pesca-vacio")
        putJsonObject("sources") {}
        putJsonArray("layers") {
            add(layer("fondo", "background", null, null, null, mapOf("background-color" to if (dark) "#1a2129" else "#f2efe9")))
        }
    }.toString()

    private fun src(i: Int) = if (i == 0) "base" else "zona$i"

    private fun layer(id: String, type: String, source: String?, sourceLayer: String?, layout: JsonObject?, paint: Map<String, String>) = buildJsonObject {
        put("id", id)
        put("type", type)
        if (source != null && sourceLayer != null) { put("source", source); put("source-layer", sourceLayer) }
        if (layout != null) put("layout", layout)
        put("paint", JsonObject(paint.mapValues { JsonPrimitive(it.value) }))
    }

    @Suppress("unused")
    private val empty = JsonArray(emptyList())
}

/** "Ir al spot" (RF-9.4): abre Google Maps o Waze con el punto. Sale del teléfono solo porque el usuario lo pide. */
object Navigation {
    private fun f(x: Double) = String.format(Locale.ROOT, "%.6f", x)
    fun googleMaps(lat: Double, lon: Double) =
        "https://www.google.com/maps/dir/?api=1&destination=${URLEncoder.encode("${f(lat)},${f(lon)}", "UTF-8")}"
    fun waze(lat: Double, lon: Double) = "https://waze.com/ul?ll=${f(lat)}%2C${f(lon)}&navigate=yes"
    fun geoUri(lat: Double, lon: Double) = "geo:${f(lat)},${f(lon)}?q=${f(lat)},${f(lon)}"
}
