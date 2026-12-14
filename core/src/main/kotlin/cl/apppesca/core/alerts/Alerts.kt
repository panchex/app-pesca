package cl.apppesca.core.alerts

import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.TidePhaseFilter
import cl.apppesca.core.tides.ExtremeType
import cl.apppesca.core.tides.TideAnalysis
import cl.apppesca.core.tides.TideCurve
import cl.apppesca.core.time.ChileTime
import cl.apppesca.core.weather.HourlyWeather
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AlertWindow(val start: Long, val end: Long)

data class PlannedNotice(val key: String, val at: Long, val window: AlertWindow)

/** Condiciones de hoy para el recordatorio por capturas pasadas. */
data class Conditions(val moonPhase: Double? = null, val tideTrend: String? = null, val windKmh: Double? = null)

/** Alertas por spot (RF-3.1) y recordatorio por capturas pasadas (RF-3.2). Se evalúan en el teléfono. */
class AlertEngine(private val time: ChileTime = ChileTime()) {
    private val hour = 3_600_000L

    /** Fases de marea en un instante. "cerca" = a menos de una hora del extremo. */
    fun tidePhasesAt(curve: TideCurve, at: Long): Set<TidePhaseFilter> {
        val out = mutableSetOf(if (curve.rateAt(at) >= 0) TidePhaseFilter.SUBIENDO else TidePhaseFilter.BAJANDO)
        for (e in TideAnalysis.findExtremes(curve, at - 2 * hour, at + 2 * hour)) {
            if (abs(e.timeMs - at) <= hour) out += if (e.type == ExtremeType.HIGH) TidePhaseFilter.CERCA_PLEAMAR else TidePhaseFilter.CERCA_BAJAMAR
        }
        return out
    }

    fun hourInWindow(h: Int, from: Int, to: Int) = if (from <= to) h in from until to else h >= from || h < to

    /**
     * Horas que cumplen los umbrales de la alerta, agrupadas en ventanas continuas.
     * Sin dato de viento en una hora con umbral de viento, esa hora no cumple.
     * Ráfagas sobre 1,5 veces el máximo también descartan la hora (supuesto, ajustable).
     */
    fun evaluate(alert: Alert, hourly: List<HourlyWeather>, curve: TideCurve?): List<AlertWindow> {
        val ok = hourly.filter { h ->
            if (!hourInWindow(time.localHour(h.timeMs), alert.hourFrom, alert.hourTo)) return@filter false
            alert.maxWindKmh?.let { max ->
                val w = h.windKmh ?: return@filter false
                if (w > max) return@filter false
                if (h.gustKmh != null && h.gustKmh > max * 1.5) return@filter false
            }
            if (alert.tidePhases.isNotEmpty()) {
                if (curve == null) return@filter false
                val ph = tidePhasesAt(curve, h.timeMs)
                if (alert.tidePhases.none { it in ph }) return@filter false
            }
            true
        }
        val windows = ArrayList<AlertWindow>()
        for (h in ok) {
            val last = windows.lastOrNull()
            val end = h.timeMs + hour
            if (last != null && h.timeMs <= last.end) windows[windows.size - 1] = last.copy(end = end)
            else windows += AlertWindow(h.timeMs, end)
        }
        return windows
    }

    /** Avisos a programar: 2 horas antes de cada ventana (máximo 3), nunca en el pasado. */
    fun planNotices(alertId: String, windows: List<AlertWindow>, now: Long): List<PlannedNotice> =
        windows.filter { it.end > now }.take(3).mapIndexed { i, w ->
            PlannedNotice("alert:$alertId:$i", max(w.start - 2 * hour, now + 60_000), w)
        }

    private fun moonDiff(a: Double, b: Double): Double {
        val d = abs(a - b) % 1.0
        return min(d, 1 - d)
    }

    /**
     * "Hace un mes pescaste esto con estas condiciones, hoy se repiten" (RF-3.2). Es un recordatorio,
     * no una estadística: capturas de hace 25 a 35 días con luna parecida (±2 días), misma tendencia
     * de marea y viento parecido (±10 km/h).
     */
    fun similarPastCatches(today: Conditions, catches: List<Catch>, now: Long): List<Catch> {
        val day = 86_400_000.0
        return catches.filter { c ->
            val age = (now - c.time) / day
            if (age < 25 || age > 35) return@filter false
            val env = c.environment ?: return@filter false
            val cm = env.moon?.phase
            if (today.moonPhase != null && cm != null && moonDiff(today.moonPhase, cm) > 2 / 29.53) return@filter false
            if (today.tideTrend != null && env.tide != null && env.tide.trend != today.tideTrend) return@filter false
            if (today.windKmh != null && env.wind != null && abs(env.wind.speedKmh - today.windKmh) > 10) return@filter false
            true
        }
    }
}
