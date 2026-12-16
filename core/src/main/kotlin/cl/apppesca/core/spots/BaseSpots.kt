package cl.apppesca.core.spots

import cl.apppesca.core.model.WaterType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Catálogo de spots base (RF-12): solo puntos que el dueño validó a mano.
 * El repositorio lo trae vacío a propósito; los candidatos de OpenStreetMap no se publican como validados.
 */
@Serializable
data class BaseSpot(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val waterType: WaterType,
    val waterBodyId: String? = null,
    val regionCode: String? = null,
    val commune: String? = null,
    /** fuente pública que lo respalda (por ejemplo, el id OSM) */
    val source: String,
    val validatedOn: String,
    val accessNote: String? = null,
    /** mar_playa, mar_roca, mar_bote, rio, lago_playa, lago_roca; null si no está clasificado */
    val fishingType: cl.apppesca.core.model.FishingType? = null,
)

@Serializable
data class BaseSpotsFile(
    val schema: String,
    val schemaVersion: Int,
    val status: String,
    val note: String? = null,
    val items: List<BaseSpot>,
) {
    companion object {
        const val SCHEMA = "app-pesca/spots-base"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        fun parse(text: String): BaseSpotsFile {
            val f = json.decodeFromString(serializer(), text)
            require(f.schema == SCHEMA) { "schema inesperado: ${f.schema}" }
            require(f.status != "validado" || f.items.all { it.validatedOn.isNotBlank() }) { "spot sin fecha de validación" }
            return f
        }
    }
}

/** Ficha pública local de un spot base: lo que la app muestra al tocarlo. */
data class BaseSpotSheet(
    val spot: BaseSpot,
    val tideLine: String?,
    val windLine: String?,
    val ruleLine: String?,
    val accessWarning: String = ACCESS_WARNING,
) {
    companion object {
        const val ACCESS_WARNING = "Verifica el acceso: puede ser terreno privado o tener restricciones."
    }
}
