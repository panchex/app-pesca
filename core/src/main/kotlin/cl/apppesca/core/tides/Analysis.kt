package cl.apppesca.core.tides

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sign

enum class ExtremeType { HIGH, LOW }

data class TideExtreme(val timeMs: Long, val heightM: Double, val type: ExtremeType)

enum class TideTrend { SUBIENDO, BAJANDO }

/**
 * Estado de la marea en un instante.
 * "Fuerza" (decisión del dueño, RF-2.2): rango del ciclo en curso (m, entre el extremo anterior y el
 * siguiente) y velocidad de cambio (cm/h). No hay datos de corrientes.
 */
data class TideState(
    val timeMs: Long,
    val heightM: Double,
    val trend: TideTrend,
    /** velocidad de cambio actual en cm/h, con signo */
    val rateCmPerHour: Double,
    val previous: TideExtreme,
    val next: TideExtreme,
    val minutesToNext: Long,
    val cycleRangeM: Double,
    /** velocidad media del ciclo en curso, cm/h */
    val meanCycleRateCmPerHour: Double,
)

data class SeriesPoint(val timeMs: Long, val heightM: Double)

object TideAnalysis {
    /** Paso de búsqueda (min) y umbral para descartar oscilaciones de aguas someras (m). */
    data class Options(val stepMinutes: Int = 10, val minRangeM: Double = 0.02)

    private fun refine(curve: TideCurve, a: Long, b: Long): Long {
        // bisección sobre la derivada hasta ~1 segundo
        var ra = curve.rateAt(a)
        var lo = a
        var hi = b
        var i = 0
        while (i < 40 && hi - lo > 1000) {
            val mid = (lo + hi) / 2
            val rm = curve.rateAt(mid)
            if (sign(rm) == sign(ra)) {
                lo = mid
                ra = rm
            } else hi = mid
            i++
        }
        return (lo + hi) / 2
    }

    /** Pleamares y bajamares en [from, to], ordenadas en el tiempo. */
    fun findExtremes(curve: TideCurve, from: Long, to: Long, opts: Options = Options()): List<TideExtreme> {
        val step = opts.stepMinutes * TideTime.MS_PER_MINUTE
        val raw = ArrayList<TideExtreme>()
        var tPrev = from
        var rPrev = curve.rateAt(from)
        var t = from + step
        while (t <= to + step) {
            val tt = min(t, to)
            val r = curve.rateAt(tt)
            if (r == 0.0) {
                // derivada exactamente nula en la muestra: es el extremo
                if (rPrev != 0.0) raw += TideExtreme(tt, curve.heightAt(tt), if (rPrev > 0) ExtremeType.HIGH else ExtremeType.LOW)
            } else if (rPrev != 0.0 && sign(r) != sign(rPrev)) {
                val te = refine(curve, tPrev, tt)
                raw += TideExtreme(te, curve.heightAt(te), if (rPrev > 0) ExtremeType.HIGH else ExtremeType.LOW)
            }
            tPrev = tt
            rPrev = if (r != 0.0) r else -rPrev // tras un cero, el signo esperado es el opuesto
            if (tt == to) break
            t += step
        }
        // filtra oscilaciones pequeñas que no son un cambio de marea útil
        val out = ArrayList<TideExtreme>()
        for (e in raw) {
            val last = out.lastOrNull()
            if (last != null && abs(last.heightM - e.heightM) < opts.minRangeM) {
                out.removeAt(out.size - 1)
                continue
            }
            if (last != null && last.type == e.type) {
                val moreExtreme = (e.type == ExtremeType.HIGH && e.heightM > last.heightM) ||
                    (e.type == ExtremeType.LOW && e.heightM < last.heightM)
                if (moreExtreme) out[out.size - 1] = e
                continue
            }
            out += e
        }
        return out
    }

    /** Estado de la marea en un instante. Lanza si la curva no tiene extremos (sin marea). */
    fun state(curve: TideCurve, at: Long, opts: Options = Options()): TideState {
        val h14 = 14 * TideTime.MS_PER_HOUR
        val ext = findExtremes(curve, at - h14, at + h14, opts)
        val prev = ext.lastOrNull { it.timeMs <= at }
        val next = ext.firstOrNull { it.timeMs > at }
        check(prev != null && next != null) { "No se encontraron extremos alrededor del instante (curva sin marea)" }
        val durH = (next.timeMs - prev.timeMs).toDouble() / TideTime.MS_PER_HOUR
        val range = abs(next.heightM - prev.heightM)
        return TideState(
            timeMs = at,
            heightM = curve.heightAt(at),
            trend = if (next.type == ExtremeType.HIGH) TideTrend.SUBIENDO else TideTrend.BAJANDO,
            rateCmPerHour = curve.rateAt(at) * 100,
            previous = prev,
            next = next,
            minutesToNext = ((next.timeMs - at).toDouble() / TideTime.MS_PER_MINUTE).roundToLong(),
            cycleRangeM = range,
            meanCycleRateCmPerHour = if (durH > 0) range / durH * 100 else 0.0,
        )
    }

    fun series(curve: TideCurve, from: Long, to: Long, stepMinutes: Int = 15): List<SeriesPoint> {
        val out = ArrayList<SeriesPoint>()
        val step = stepMinutes * TideTime.MS_PER_MINUTE
        var t = from
        while (t <= to) {
            out += SeriesPoint(t, curve.heightAt(t))
            t += step
        }
        return out
    }

    /** Próximos n extremos desde un instante. */
    fun nextExtremes(curve: TideCurve, from: Long, n: Int = 4, opts: Options = Options()): List<TideExtreme> {
        var span = 30 * TideTime.MS_PER_HOUR
        repeat(6) {
            val ext = findExtremes(curve, from, from + span, opts).filter { it.timeMs > from }
            if (ext.size >= n) return ext.take(n)
            span *= 2
        }
        return findExtremes(curve, from, from + span, opts).filter { it.timeMs > from }.take(n)
    }
}
