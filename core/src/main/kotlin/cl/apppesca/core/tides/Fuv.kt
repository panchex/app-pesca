package cl.apppesca.core.tides

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Corrección nodal/satélite (F, U) y argumento astronómico (V) por constituyente.
 * Port de FUV() de UTide (harmonics.py, MIT) para fase de Greenwich con tiempos exactos,
 * que es la configuración por defecto de utide.solve y utide.reconstruct.
 */
class Fuv(val f: DoubleArray, val u: DoubleArray, val v: DoubleArray) {
    companion object {
        fun compute(jd: Double, latDeg: Double): Fuv {
            val t = Constituents.tables
            val n = Constituents.count
            val astro = UtAstron.astro(jd)
            var lat = latDeg
            if (abs(lat) < 5) lat = (if (lat == 0.0) 1.0 else sign(lat)) * 5.0
            val slat = sin(lat * PI / 180.0)

            val re = DoubleArray(n) { 1.0 }
            val im = DoubleArray(n)
            val sat = t.sat
            for (k in sat.iconst.indices) {
                var rr = sat.amprat[k]
                when (sat.ilatfac[k]) {
                    1 -> rr *= 0.36309 * (1.0 - 5.0 * slat * slat) / slat
                    2 -> rr *= 2.59808 * slat
                }
                val dd = sat.deldood[k]
                val uu = (dd[0] * astro[3] + dd[1] * astro[4] + dd[2] * astro[5] + sat.phcorr[k]) % 1.0
                val ang = 2 * PI * uu
                val i = sat.iconst[k] - 1
                re[i] += rr * cos(ang)
                im[i] += rr * sin(ang)
            }
            val f = DoubleArray(n)
            val u = DoubleArray(n)
            for (i in 0 until n) {
                f[i] = hypot(re[i], im[i])
                u[i] = atan2(im[i], re[i]) / (2 * PI)
            }
            val v = computeV(astro)
            applyShallow(f, u, v)
            return Fuv(f, u, v)
        }

        /** Solo V (argumento astronómico), sin corrección de aguas someras para F y U. */
        internal fun computeV(astro: DoubleArray): DoubleArray {
            val rows = Constituents.rows
            val v = DoubleArray(rows.size)
            for (i in rows.indices) {
                val c = rows[i]
                if (c.ishallow != null || c.semi == null) {
                    v[i] = Double.NaN
                    continue
                }
                var x = c.semi
                for (j in 0 until 6) x += (c.doodson[j] ?: 0.0) * astro[j]
                v[i] = x % 1.0
            }
            val sh = Constituents.tables.shallow
            for (k in Constituents.shallowIndices) {
                val c = rows[k]
                val i0 = c.ishallow!! - 1
                var x = 0.0
                for (m in 0 until c.nshallow!!) x += v[sh.iname[i0 + m] - 1] * sh.coef[i0 + m]
                v[k] = x
            }
            return v
        }

        private fun applyShallow(f: DoubleArray, u: DoubleArray, v: DoubleArray) {
            val rows = Constituents.rows
            val sh = Constituents.tables.shallow
            for (k in Constituents.shallowIndices) {
                val c = rows[k]
                val i0 = c.ishallow!! - 1
                var ff = 1.0
                var uu = 0.0
                for (m in 0 until c.nshallow!!) {
                    val j = sh.iname[i0 + m] - 1
                    val coef = sh.coef[i0 + m]
                    ff *= f[j].pow(abs(coef))
                    uu += u[j] * coef
                }
                f[k] = ff
                u[k] = uu
            }
        }
    }
}
