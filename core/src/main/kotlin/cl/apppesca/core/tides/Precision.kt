package cl.apppesca.core.tides

import cl.apppesca.core.geo.Geo

/** Etiqueta de precisión estimada según la distancia a la estación calibrada (RF-2.6). */
enum class PrecisionLevel { ALTA, MEDIA, BAJA, MUY_BAJA, AJUSTADA }

/**
 * Umbrales en km. Valores por defecto del desarrollador, por validar en terreno: en canales y
 * fiordos el desfase cambia rápido con la geometría, por eso los radios son cortos.
 */
data class PrecisionThresholds(val highKm: Double = 10.0, val mediumKm: Double = 30.0, val lowKm: Double = 80.0)

data class PrecisionLabel(val level: PrecisionLevel, val distanceKm: Double)

object Precision {
    fun forDistance(distanceKm: Double, manuallyAdjusted: Boolean = false, th: PrecisionThresholds = PrecisionThresholds()): PrecisionLabel {
        if (manuallyAdjusted) return PrecisionLabel(PrecisionLevel.AJUSTADA, distanceKm)
        val level = when {
            distanceKm <= th.highKm -> PrecisionLevel.ALTA
            distanceKm <= th.mediumKm -> PrecisionLevel.MEDIA
            distanceKm <= th.lowKm -> PrecisionLevel.BAJA
            else -> PrecisionLevel.MUY_BAJA
        }
        return PrecisionLabel(level, distanceKm)
    }

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double) = Geo.distanceKm(lat1, lon1, lat2, lon2)
}
