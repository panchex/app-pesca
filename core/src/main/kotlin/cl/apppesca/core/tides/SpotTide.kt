package cl.apppesca.core.tides

import cl.apppesca.core.geo.Geo
import cl.apppesca.core.model.WaterType
import kotlinx.serialization.Serializable

/** Punto secundario con desfase medido respecto de una estación de referencia (por ejemplo, contra la tabla SHOA). */
@Serializable
data class SecondaryPoint(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val referenceStationId: String,
    val offset: TideOffset,
    val status: DataStatus,
)

sealed interface SpotTideResult {
    /** Lagos y ríos no tienen marea (RF-2.5). */
    data class NoTide(val waterType: WaterType) : SpotTideResult
    data object NoStation : SpotTideResult
    data class Ok(
        val curve: TideCurve,
        val station: TideStation,
        val secondary: SecondaryPoint?,
        val offset: TideOffset,
        val precision: PrecisionLabel,
    ) : SpotTideResult
}

/** Marea para un spot: elige la estación o punto secundario más cercano, aplica desfases y etiqueta la precisión. */
class SpotTideResolver(
    allStations: List<TideStation>,
    private val secondaries: List<SecondaryPoint> = emptyList(),
    private val thresholds: PrecisionThresholds = PrecisionThresholds(),
) {
    /** Si hay estaciones reales, la sintética o de ejemplo no se usa nunca (quedaría más cerca de algún spot). */
    private val stations: List<TideStation> =
        allStations.filter { it.status == DataStatus.REAL }.ifEmpty { allStations }
    private val models = HashMap<String, HarmonicModel>()

    @Synchronized
    private fun model(s: TideStation) = models.getOrPut(s.id) { HarmonicModel(s) }

    fun resolve(lat: Double, lon: Double, waterType: WaterType, manualOffset: TideOffset? = null): SpotTideResult {
        if (waterType != WaterType.MAR) return SpotTideResult.NoTide(waterType)
        if (stations.isEmpty()) return SpotTideResult.NoStation
        data class Cand(val d: Double, val station: TideStation, val secondary: SecondaryPoint?)
        val cands = stations.map { Cand(Geo.distanceKm(lat, lon, it.lat, it.lon), it, null) }.toMutableList()
        for (p in secondaries) {
            val ref = stations.firstOrNull { it.id == p.referenceStationId } ?: continue
            cands += Cand(Geo.distanceKm(lat, lon, p.lat, p.lon), ref, p)
        }
        val best = cands.minBy { it.d }
        val adjusted = manualOffset != null && !manualOffset.isIdentity
        var offset = best.secondary?.offset ?: TideOffset.NONE
        if (adjusted) offset += manualOffset!!
        return SpotTideResult.Ok(
            curve = model(best.station).withOffset(offset),
            station = best.station,
            secondary = best.secondary,
            offset = offset,
            precision = Precision.forDistance(best.d, adjusted, thresholds),
        )
    }
}
