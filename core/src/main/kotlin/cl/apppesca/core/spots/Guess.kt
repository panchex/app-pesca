package cl.apppesca.core.spots

import cl.apppesca.core.geo.Geo
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.Trip
import cl.apppesca.core.model.WaterType

/** Por qué se propuso un spot en la captura. */
enum class SpotReason { FOTO, GPS, VIAJE }

data class SpotSuggestion(val spotId: String, val reason: SpotReason, val distanceM: Double? = null)

/**
 * Spot que se propone al registrar una captura. Todo se calcula en el teléfono.
 * Orden: el lugar donde se tomó la foto, después tu ubicación actual (el spot guardado más cercano
 * a [maxKm] o menos) y, si no hay ubicación, el spot de un viaje en curso.
 */
object SpotGuesser {
    /** Un viaje está "en curso" desde 2 h antes de la salida hasta 16 h después. */
    const val TRIP_BEFORE_MS = 2 * 3_600_000L
    const val TRIP_AFTER_MS = 16 * 3_600_000L

    fun suggest(
        spots: List<Spot>,
        trips: List<Trip>,
        now: Long,
        here: Pair<Double, Double>? = null,
        photo: Pair<Double, Double>? = null,
        maxKm: Double = 3.0,
    ): SpotSuggestion? {
        nearest(spots, photo, maxKm)?.let { return SpotSuggestion(it.first.id, SpotReason.FOTO, it.second) }
        nearest(spots, here, maxKm)?.let { return SpotSuggestion(it.first.id, SpotReason.GPS, it.second) }
        val ids = spots.map { it.id }.toSet()
        return trips.filter { it.spotId in ids && now in (it.departure - TRIP_BEFORE_MS)..(it.departure + TRIP_AFTER_MS) }
            .minByOrNull { kotlin.math.abs(it.departure - now) }
            ?.let { SpotSuggestion(it.spotId, SpotReason.VIAJE) }
    }

    private fun nearest(spots: List<Spot>, p: Pair<Double, Double>?, maxKm: Double): Pair<Spot, Double>? {
        p ?: return null
        return spots.map { it to Geo.distanceKm(p.first, p.second, it.lat, it.lon) }
            .filter { it.second <= maxKm }
            .minByOrNull { it.second }
            ?.let { it.first to it.second * 1000 }
    }
}

/**
 * Un elemento de agua del mapa base, como lo entrega el motor de mapas. [label] = es una etiqueta de
 * texto (punto): sirve para el nombre, no para decidir el tipo.
 */
data class MapWater(val kind: String, val name: String? = null, val label: Boolean = false)

/** Tipo de agua sugerido desde el mapa, con el nombre del lago o río si el mapa lo trae. */
data class WaterSuggestion(val type: WaterType, val name: String? = null)

/**
 * Deduce mar, lago o río de lo que el mapa dibuja en el punto. Usa las clases de los dos esquemas de
 * mapa de la app: OpenMapTiles (OpenFreeMap, propiedad "class") y Protomaps (mapas sin conexión,
 * propiedad "kind"). [rings] va del punto exacto hacia afuera: gana el primer anillo con agua.
 */
object WaterGuesser {
    private val SEA = setOf("ocean", "sea", "bay", "strait", "fjord", "sound")
    private val LAKE = setOf("lake", "reservoir", "pond", "lagoon", "basin", "water")
    private val RIVER = setOf("river", "riverbank", "stream", "canal", "brook")

    fun typeOf(kind: String): WaterType? = when (kind.trim().lowercase()) {
        in SEA -> WaterType.MAR
        in LAKE -> WaterType.LAGO
        in RIVER -> WaterType.RIO
        else -> null
    }

    fun suggest(rings: List<List<MapWater>>): WaterSuggestion? {
        for (ring in rings) {
            val all = ring.mapNotNull { w -> typeOf(w.kind)?.let { it to w } }
            val typed = all.filter { !it.second.label }
            if (typed.isEmpty()) continue
            // En el mismo anillo: el mar manda (costa); después el agua con más elementos.
            val type = if (typed.any { it.first == WaterType.MAR }) WaterType.MAR
            else typed.groupingBy { it.first }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<WaterType, Int>> { it.value }.thenBy { it.key.ordinal }).first().key
            val name = all.filter { it.first == type }.mapNotNull { it.second.name?.trim()?.ifEmpty { null } }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            return WaterSuggestion(type, name)
        }
        return null
    }
}
