package cl.apppesca.core.tides

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Curva de marea con tiempo en milisegundos UTC y alturas en metros. */
interface TideCurve {
    fun heightAt(ms: Long): Double
    /** derivada en metros por hora */
    fun rateAt(ms: Long): Double
    /** nivel medio de la curva (m) */
    val meanM: Double
}

/**
 * Síntesis armónica: h(t) = media + Σ F·A·cos(2π(U+V) − g).
 * Misma convención que utide.reconstruct (fase de Greenwich, corrección nodal exacta, sin tendencia).
 * No es seguro entre hilos (usa una caché interna): crea un modelo por hilo o sincroniza.
 */
class HarmonicModel(station: TideStation) : TideCurve {
    override val meanM: Double = station.datum.meanM
    private val lat = station.lat
    private val idx: IntArray
    private val amp: DoubleArray
    private val phase: DoubleArray
    private val omega: DoubleArray

    // F y U varían con el ciclo nodal (18,6 años): se recalculan cada 6 horas
    private var cacheKey = Long.MIN_VALUE
    private var cacheF: DoubleArray = DoubleArray(0)
    private var cacheU: DoubleArray = DoubleArray(0)

    init {
        val n = station.constituents.size
        idx = IntArray(n)
        amp = DoubleArray(n)
        phase = DoubleArray(n)
        omega = DoubleArray(n)
        station.constituents.forEachIndexed { k, c ->
            val i = Constituents.indexOf(c.name)
            idx[k] = i
            amp[k] = c.amplitude
            phase[k] = c.phaseDeg * PI / 180.0
            omega[k] = 2 * PI * Constituents.rows[i].freq
        }
    }

    /** Altura exacta (F, U y V evaluados en el instante). Es la referencia de las pruebas. */
    fun heightExact(ms: Long): Double {
        val fuv = Fuv.compute(TideTime.toUtideDays(ms), lat)
        var h = meanM
        for (k in idx.indices) {
            val i = idx[k]
            h += fuv.f[i] * amp[k] * cos(2 * PI * (fuv.u[i] + fuv.v[i]) - phase[k])
        }
        return h
    }

    private fun ensureFu(ms: Long) {
        val sixH = 6 * TideTime.MS_PER_HOUR
        val key = floor(ms.toDouble() / sixH).toLong()
        if (key != cacheKey) {
            val mid = key * sixH + sixH / 2
            val fuv = Fuv.compute(TideTime.toUtideDays(mid), lat)
            cacheF = fuv.f
            cacheU = fuv.u
            cacheKey = key
        }
    }

    private fun v(ms: Long): DoubleArray = Fuv.computeV(UtAstron.astro(TideTime.toUtideDays(ms)))

    /** Altura con F y U en caché (diferencia < 2 mm frente a [heightExact]). V siempre exacto. */
    @Synchronized
    override fun heightAt(ms: Long): Double {
        ensureFu(ms)
        val v = v(ms)
        var h = meanM
        for (k in idx.indices) {
            val i = idx[k]
            h += cacheF[i] * amp[k] * cos(2 * PI * (cacheU[i] + v[i]) - phase[k])
        }
        return h
    }

    /** dh/dt en m/h, derivada analítica con la frecuencia de cada constituyente. */
    @Synchronized
    override fun rateAt(ms: Long): Double {
        ensureFu(ms)
        val v = v(ms)
        var r = 0.0
        for (k in idx.indices) {
            val i = idx[k]
            r -= cacheF[i] * amp[k] * omega[k] * sin(2 * PI * (cacheU[i] + v[i]) - phase[k])
        }
        return r
    }
}
