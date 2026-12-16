package cl.apppesca.core.catches

import cl.apppesca.core.model.CaptureSignals
import cl.apppesca.core.model.CellSample
import cl.apppesca.core.model.PhotoSource
import kotlin.math.round

/** Un satélite GNSS leído del teléfono: si se usó en la posición y su C/N0 (dB-Hz). */
data class SatSample(val usedInFix: Boolean, val cn0DbHz: Double)

/** Lectura de satélites en un momento. */
data class GnssReading(val sats: List<SatSample>, val at: Long)

object CaptureSignalRules {
    private fun r1(x: Double) = round(x * 10) / 10

    /** Resume una lectura: satélites a la vista, usados y C/N0 promedio y máximo de los usados. */
    fun gnss(reading: GnssReading?, accuracyM: Double?): CaptureSignals {
        val acc = accuracyM?.takeIf { it.isFinite() && it >= 0 }?.let(::r1)
        if (reading == null) return CaptureSignals(accuracyM = acc)
        val used = reading.sats.filter { it.usedInFix }.map { it.cn0DbHz }.filter { it.isFinite() && it > 0 }
        return CaptureSignals(
            satellitesVisible = reading.sats.size,
            satellitesUsed = reading.sats.count { it.usedInFix },
            cn0AvgDbHz = used.takeIf { it.isNotEmpty() }?.average()?.let(::r1),
            cn0MaxDbHz = used.maxOrNull()?.let(::r1),
            accuracyM = acc,
            gnssAt = reading.at,
        )
    }

    /** Android usa Int.MAX_VALUE / Long.MAX_VALUE para "desconocido". */
    private const val UNKNOWN_INT = Int.MAX_VALUE
    private const val UNKNOWN_LONG = Long.MAX_VALUE

    /** Limpia una celda leída: valores desconocidos quedan null; sin cell id ni señal no sirve. */
    fun cell(type: String, mcc: String?, mnc: String?, cellId: Long?, areaCode: Int?, dbm: Int?, registered: Boolean): CellSample? {
        val id = cellId?.takeIf { it != UNKNOWN_LONG && it != UNKNOWN_INT.toLong() && it >= 0 }
        val ac = areaCode?.takeIf { it != UNKNOWN_INT && it >= 0 }
        val d = dbm?.takeIf { it != UNKNOWN_INT && it in -160..-20 }
        if (id == null && d == null) return null
        return CellSample(type, mcc?.trim()?.ifEmpty { null }, mnc?.trim()?.ifEmpty { null }, id, ac, d, registered)
    }

    /** Lista de celdas: las registradas primero, sin repetidas, máximo [max]. Vacía = null. */
    fun cells(found: List<CellSample?>, max: Int = 16): List<CellSample>? =
        found.filterNotNull()
            .distinctBy { listOf(it.type, it.mcc, it.mnc, it.cellId, it.areaCode, it.dbm) }
            .sortedByDescending { it.registered }
            .take(max)
            .ifEmpty { null }

    /**
     * Señales finales de la captura. Una foto de galería solo guarda su origen.
     * La ubicación cuenta como simulada si cualquiera de las lecturas lo fue.
     */
    fun combine(source: PhotoSource?, fromCamera: CaptureSignals?, atSave: CaptureSignals?, mock: Boolean?, rooted: Boolean?): CaptureSignals {
        if (source == PhotoSource.GALERIA) return CaptureSignals(photoSource = PhotoSource.GALERIA)
        val g = fromCamera ?: atSave ?: CaptureSignals()
        val m = listOfNotNull(fromCamera?.mockLocation, atSave?.mockLocation, mock)
        return g.copy(
            photoSource = source,
            mockLocation = if (m.isEmpty()) null else m.any { it },
            rooted = rooted,
        )
    }

    /**
     * Si la captura podría entrar a un campeonato: foto de la cámara de la app, ubicación no simulada
     * y teléfono sin root (con root solo sorteos de azar). Los campeonatos aún no existen:
     * esto solo decide qué aviso mostrar.
     */
    fun contestEligible(s: CaptureSignals?): Boolean =
        s?.photoSource == PhotoSource.CAMARA_APP && s.mockLocation != true && s.rooted != true
}
