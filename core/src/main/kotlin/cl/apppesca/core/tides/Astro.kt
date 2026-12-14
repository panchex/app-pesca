package cl.apppesca.core.tides

/**
 * Variables astronómicas (tau, s, h, p, N', p') en ciclos y sus derivadas en ciclos/día.
 * Port directo de ut_astron (UTide, MIT), que viene de t_astron.m de t_tide
 * (Pawlowicz et al. 2002), con fórmulas del Explanatory Supplement (1961).
 */
object UtAstron {
    private val COEFS = arrayOf(
        doubleArrayOf(270.434164, 13.1763965268, -0.000085, 0.000000039), // s
        doubleArrayOf(279.696678, 0.9856473354, 0.00002267, 0.0), // h
        doubleArrayOf(334.329556, 0.1114040803, -0.0007739, -0.00000026), // p
        doubleArrayOf(-259.183275, 0.0529539222, -0.0001557, -0.00000005), // np
        doubleArrayOf(281.220844, 0.0000470684, 0.0000339, 0.00000007), // pp
    )

    class Result(val astro: DoubleArray, val ader: DoubleArray)

    /** Solo los argumentos (sin derivadas): lo que usa la síntesis. */
    fun astro(jd: Double): DoubleArray {
        val d = jd - 693595.5
        val dd = d / 10000.0
        val a1 = d
        val a2 = dd * dd
        val a3 = dd * dd * dd
        val out = DoubleArray(6)
        for (k in 0 until 5) {
            val c = COEFS[k]
            // fmod de C: conserva el signo del dividendo (rem de Kotlin hace lo mismo)
            out[k + 1] = ((c[0] + c[1] * a1 + c[2] * a2 + c[3] * a3) / 360.0) % 1.0
        }
        out[0] = (((jd % 1.0) + 1.0) % 1.0) + out[2] - out[1]
        return out
    }

    fun astron(jd: Double): Result {
        val astro = astro(jd)
        val dd = (jd - 693595.5) / 10000.0
        val dargs = doubleArrayOf(0.0, 1.0, 2.0e-4 * dd, 3.0e-4 * dd * dd)
        val ader = DoubleArray(6)
        for (k in 0 until 5) {
            val c = COEFS[k]
            ader[k + 1] = (c[0] * dargs[0] + c[1] * dargs[1] + c[2] * dargs[2] + c[3] * dargs[3]) / 360.0
        }
        ader[0] = 1.0 + ader[2] - ader[1]
        return Result(astro, ader)
    }
}
