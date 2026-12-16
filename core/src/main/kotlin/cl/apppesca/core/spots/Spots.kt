package cl.apppesca.core.spots

import cl.apppesca.core.geo.Geo
import cl.apppesca.core.geo.LatLon
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.WaterType
import java.text.Normalizer
import kotlin.random.Random

/** Error de validación con la clave del texto a mostrar (strings.xml). */
class ValidationException(val field: String, val messageKey: String) : IllegalArgumentException(messageKey)

data class SpotInput(
    val name: String,
    val lat: Double,
    val lon: Double,
    val waterType: WaterType,
    val waterBodyId: String? = null,
    val waterBodyName: String? = null,
    val regionCode: String? = null,
    val commune: String? = null,
    val notes: String? = null,
    val province: String? = null,
    val fishingType: cl.apppesca.core.model.FishingType? = null,
)

object SpotRules {
    /** Valida y normaliza. En mar no hay nombre de cuerpo de agua: solo la región (RF-1.2). */
    fun validate(s: SpotInput): SpotInput {
        val name = s.name.trim()
        if (name.isEmpty()) throw ValidationException("name", "spots_error_nombre")
        if (!s.lat.isFinite() || s.lat !in -90.0..90.0) throw ValidationException("lat", "spots_error_coordenada")
        if (!s.lon.isFinite() || s.lon !in -180.0..180.0) throw ValidationException("lon", "spots_error_coordenada")
        val sea = s.waterType == WaterType.MAR
        return s.copy(
            name = name,
            waterBodyId = if (sea) null else s.waterBodyId,
            waterBodyName = if (sea) null else s.waterBodyName?.trim()?.ifEmpty { null },
            notes = s.notes?.trim()?.ifEmpty { null },
            province = s.province?.trim()?.ifEmpty { null },
            // Un tipo de pesca que no corresponde al agua (p. ej. "mar roca" en un lago) se descarta.
            fishingType = s.fishingType?.takeIf { it.water == s.waterType },
        )
    }

    fun create(input: SpotInput, id: String, now: Long): Spot {
        val v = validate(input)
        return Spot(
            id = id, name = v.name, lat = v.lat, lon = v.lon, waterType = v.waterType,
            waterBodyId = v.waterBodyId, waterBodyName = v.waterBodyName, regionCode = v.regionCode,
            commune = v.commune, notes = v.notes, province = v.province, fishingType = v.fishingType, createdAt = now, updatedAt = now,
        )
    }

    fun update(cur: Spot, input: SpotInput, now: Long): Spot {
        val v = validate(input)
        return cur.copy(
            name = v.name, lat = v.lat, lon = v.lon, waterType = v.waterType, waterBodyId = v.waterBodyId,
            waterBodyName = v.waterBodyName, regionCode = v.regionCode, commune = v.commune, notes = v.notes,
            province = v.province, fishingType = v.fishingType, updatedAt = now,
        )
    }
}

/**
 * Punto desplazado para una ficha pública (RF-22.2): el usuario lo elige dentro de 200 m del real.
 * El punto real nunca sale del teléfono. Esta función solo valida o propone; no envía nada.
 */
object DisplacedPoint {
    const val MAX_METERS = 200.0

    fun isValid(real: LatLon, chosen: LatLon, maxM: Double = MAX_METERS): Boolean =
        Geo.distanceKm(real, chosen) * 1000 <= maxM

    /** Propuesta inicial al azar entre 60 y 200 m, para que el usuario la mueva si quiere. */
    fun suggest(real: LatLon, random: Random = Random.Default): LatLon =
        Geo.destination(real, 60 + random.nextDouble() * (MAX_METERS - 60), random.nextDouble() * 360)
}

// ---------- Cuerpos de agua (autocompletar RF-1.2) ----------

@kotlinx.serialization.Serializable
data class WaterBody(
    val id: String,
    val name: String,
    val type: WaterType,
    val regionCode: String,
    val commune: String? = null,
)

@kotlinx.serialization.Serializable
data class WaterBodyFile(val status: String, val label: String? = null, val items: List<WaterBody>)

data class WaterBodySuggestion(val body: WaterBody, val label: String)

object TextNorm {
    private val marks = "\\p{M}+".toRegex()
    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase().trim()
}

object WaterBodies {
    /**
     * Sugerencias por nombre, filtradas por región. Si un nombre se repite en la región, se muestra
     * la comuna al lado. Los que empiezan con el texto van primero.
     */
    fun suggest(query: String, type: WaterType, regionCode: String?, items: List<WaterBody>, limit: Int = 8): List<WaterBodySuggestion> {
        val q = TextNorm.norm(query)
        val pool = items.filter { it.type == type && (regionCode == null || it.regionCode == regionCode) }
        val counts = pool.groupingBy { TextNorm.norm(it.name) }.eachCount()
        val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es"))
        return pool.filter { q.isEmpty() || TextNorm.norm(it.name).contains(q) }
            .sortedWith(compareBy<WaterBody> { if (TextNorm.norm(it.name).startsWith(q)) 0 else 1 }.thenComparator { a, b -> collator.compare(a.name, b.name) })
            .take(limit)
            .map { b ->
                val repeated = (counts[TextNorm.norm(b.name)] ?: 0) > 1
                WaterBodySuggestion(b, if (repeated && b.commune != null) "${b.name} (${b.commune})" else b.name)
            }
    }
}
