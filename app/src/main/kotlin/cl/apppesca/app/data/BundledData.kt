package cl.apppesca.app.data

import android.content.Context
import cl.apppesca.core.config.AppConfig
import cl.apppesca.core.maps.MapPacksFile
import cl.apppesca.core.regulations.RegulationsMirror
import cl.apppesca.core.species.SpeciesCatalog
import cl.apppesca.core.spots.BaseSpotsFile
import cl.apppesca.core.spots.WaterBody
import cl.apppesca.core.spots.WaterBodyFile
import cl.apppesca.core.tides.SecondaryPoint
import cl.apppesca.core.tides.TideStation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Datos empaquetados en el APK (copiados desde data/ y config/ del repo al compilar).
 * Si existe la versión "real" se usa; si no, la de ejemplo, que la app muestra con su etiqueta.
 */
class BundledData(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun read(path: String): String? = runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
    private fun list(dir: String): List<String> = runCatching { context.assets.list(dir)?.toList() }.getOrNull().orEmpty()

    val config: AppConfig by lazy { read("config/app-config.json")?.let(AppConfig::parse) ?: AppConfig() }

    /** Estaciones: todas las de data/tides/stations/ (la sintética viene marcada NO REAL). */
    val stations: List<TideStation> by lazy {
        list("data/tides/stations").filter { it.endsWith(".json") }.mapNotNull { f ->
            read("data/tides/stations/$f")?.let { runCatching { TideStation.parse(it) }.getOrNull() }
        }
    }

    @Serializable private data class SecondaryFile(val status: String, val items: List<SecondaryPoint> = emptyList())
    val secondaries: List<SecondaryPoint> by lazy {
        read("data/tides/secondary/puntos.json")?.let { json.decodeFromString(SecondaryFile.serializer(), it).items }.orEmpty()
    }

    /** Espejo de normativa: el real si existe, si no el de ejemplo (marcado). */
    val regulations: RegulationsMirror? by lazy {
        val real = list("data/regulations/real").firstOrNull { it.endsWith(".json") }
        val text = real?.let { read("data/regulations/real/$it") } ?: read("data/regulations/ejemplo.json")
        text?.let { runCatching { RegulationsMirror.parse(it) }.getOrNull() }
    }

    val species: SpeciesCatalog? by lazy { read("data/species/catalog.json")?.let { runCatching { SpeciesCatalog.parseChecked(it) }.getOrNull() } }

    val waterBodies: Pair<WaterBodyFile?, List<WaterBody>> by lazy {
        val real = list("data/waterbodies/real").filter { it.endsWith(".json") }
        val files = if (real.isNotEmpty()) real.map { "data/waterbodies/real/$it" } else listOf("data/waterbodies/ejemplo.json")
        val parsed = files.mapNotNull { f -> read(f)?.let { runCatching { json.decodeFromString(WaterBodyFile.serializer(), it) }.getOrNull() } }
        parsed.firstOrNull() to parsed.flatMap { it.items }
    }

    val zones: cl.apppesca.core.maps.ZonesFile? by lazy {
        read("data/maps/zones/chile-zonas.json")?.let { runCatching { cl.apppesca.core.maps.ZonesFile.parse(it) }.getOrNull() }
    }
    /** Las 16 regiones (código ISO y nombre) para elegir la región de un spot. */
    val regions: List<Pair<String, String>> by lazy {
        read("data/geo/regiones-lista.json")?.let { t ->
            runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(t).let { it as kotlinx.serialization.json.JsonObject }["regions"]
                    .let { it as kotlinx.serialization.json.JsonArray }
                    .map { r -> (r as kotlinx.serialization.json.JsonObject).let { o ->
                        (o["code"] as kotlinx.serialization.json.JsonPrimitive).content to (o["name"] as kotlinx.serialization.json.JsonPrimitive).content
                    } }
            }.getOrNull()
        }.orEmpty()
    }
    val mapPacks: MapPacksFile? by lazy { read("data/maps/packs.json")?.let { runCatching { MapPacksFile.parse(it) }.getOrNull() } }
    val baseSpots: BaseSpotsFile? by lazy { read("data/spots-base/validated.json")?.let { runCatching { BaseSpotsFile.parse(it) }.getOrNull() } }
}
