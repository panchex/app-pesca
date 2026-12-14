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
 * Estilo MapLibre mínimo para un archivo vectorial local (pmtiles:// o mbtiles://).
 * Capas del esquema de Protomaps basemap (lo que produce tools/maps/extract_province.sh): earth, water, roads.
 * Sin etiquetas de texto: requieren fuentes (glyphs) locales, que quedan pendientes. Es un estilo de partida.
 */
object MapStyle {
    fun forLocalFile(absolutePath: String, attribution: String, dark: Boolean): String {
        val scheme = if (absolutePath.endsWith(".mbtiles")) "mbtiles" else "pmtiles"
        val bg = if (dark) "#1f3b57" else "#aad3df" // mar: en Protomaps la tierra es la capa earth
        val water = if (dark) "#1f3b57" else "#aad3df"
        val road = if (dark) "#5b6670" else "#ffffff"
        val land = if (dark) "#1a2129" else "#f2efe9"
        val style = buildJsonObject {
            put("version", 8)
            put("name", "app-pesca-offline")
            putJsonObject("sources") {
                putJsonObject("base") {
                    put("type", "vector")
                    put("url", "$scheme://file://$absolutePath")
                    put("attribution", attribution)
                }
            }
            putJsonArray("layers") {
                add(layer("fondo", "background", null, null, mapOf("background-color" to bg)))
                add(layer("tierra", "fill", "earth", null, mapOf("fill-color" to land)))
                add(layer("agua", "fill", "water", null, mapOf("fill-color" to water)))
                add(layer("caminos", "line", "roads", null, mapOf("line-color" to road)))
            }
        }
        return style.toString()
    }

    private fun layer(id: String, type: String, sourceLayer: String?, layout: JsonObject?, paint: Map<String, String>) = buildJsonObject {
        put("id", id)
        put("type", type)
        if (sourceLayer != null) { put("source", "base"); put("source-layer", sourceLayer) }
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
