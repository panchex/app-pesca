package cl.apppesca.core.astro

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Luna y sol calculados en el dispositivo, sin red (H4, RF-2.3).
 * Port a Kotlin de SunCalc de Vladimir Agafonkin (BSD-2-Clause), fórmulas de
 * https://aa.quae.nl/en/reken/hemelpositie.html. Precisión del orden de minutos: sirve para pesca,
 * no para navegación.
 */
enum class MoonPhaseName { NUEVA, CRECIENTE, CUARTO_CRECIENTE, GIBOSA_CRECIENTE, LLENA, GIBOSA_MENGUANTE, CUARTO_MENGUANTE, MENGUANTE }

data class MoonIllumination(
    /** fracción iluminada 0..1 */
    val fraction: Double,
    /** 0 nueva, 0,25 cuarto creciente, 0,5 llena, 0,75 cuarto menguante */
    val phase: Double,
) {
    val phaseName: MoonPhaseName get() = SunMoon.phaseName(phase)
    val illuminationPct: Double get() = Math.round(fraction * 1000) / 10.0
}

data class SunTimes(val sunrise: Long?, val sunset: Long?, val dawn: Long?, val dusk: Long?, val solarNoon: Long)

data class MoonTimes(val rise: Long?, val set: Long?, val alwaysUp: Boolean, val alwaysDown: Boolean)

object SunMoon {
    private const val RAD = PI / 180
    private const val DAY_MS = 86_400_000.0
    private const val J1970 = 2440588.0
    private const val J2000 = 2451545.0
    private const val E = RAD * 23.4397
    private const val J0 = 0.0009

    private fun toJulian(ms: Long) = ms / DAY_MS - 0.5 + J1970
    private fun fromJulian(j: Double): Long = ((j + 0.5 - J1970) * DAY_MS).roundToLong()
    private fun toDays(ms: Long) = toJulian(ms) - J2000

    private fun rightAscension(l: Double, b: Double) = atan2(sin(l) * cos(E) - tan(b) * sin(E), cos(l))
    private fun declination(l: Double, b: Double) = asin(sin(b) * cos(E) + cos(b) * sin(E) * sin(l))
    private fun altitude(h: Double, phi: Double, dec: Double) = asin(sin(phi) * sin(dec) + cos(phi) * cos(dec) * cos(h))
    private fun siderealTime(d: Double, lw: Double) = RAD * (280.16 + 360.9856235 * d) - lw
    private fun astroRefraction(h0: Double): Double {
        val h = if (h0 < 0) 0.0 else h0
        return 0.0002967 / tan(h + 0.00312536 / (h + 0.08901179))
    }

    private fun solarMeanAnomaly(d: Double) = RAD * (357.5291 + 0.98560028 * d)
    private fun eclipticLongitude(m: Double): Double {
        val c = RAD * (1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m))
        return m + c + RAD * 102.9372 + PI
    }

    private class Coords(val ra: Double, val dec: Double, val dist: Double = 0.0)

    private fun sunCoords(d: Double): Coords {
        val l = eclipticLongitude(solarMeanAnomaly(d))
        return Coords(rightAscension(l, 0.0), declination(l, 0.0))
    }

    private fun moonCoords(d: Double): Coords {
        val l0 = RAD * (218.316 + 13.176396 * d)
        val m = RAD * (134.963 + 13.064993 * d)
        val f = RAD * (93.272 + 13.229350 * d)
        val l = l0 + RAD * 6.289 * sin(m)
        val b = RAD * 5.128 * sin(f)
        return Coords(rightAscension(l, b), declination(l, b), 385001 - 20905 * cos(m))
    }

    private fun julianCycle(d: Double, lw: Double) = Math.round(d - J0 - lw / (2 * PI)).toDouble()
    private fun approxTransit(ht: Double, lw: Double, n: Double) = J0 + (ht + lw) / (2 * PI) + n
    private fun solarTransitJ(ds: Double, m: Double, l: Double) = J2000 + ds + 0.0053 * sin(m) - 0.0069 * sin(2 * l)
    private fun hourAngle(h: Double, phi: Double, d: Double) = acos((sin(h) - sin(phi) * sin(d)) / (cos(phi) * cos(d)))

    /** Salida, puesta, alba y ocaso civil del día que contiene el instante [ms]. Null si no ocurre (latitudes extremas). */
    fun sunTimes(ms: Long, lat: Double, lon: Double): SunTimes {
        val lw = RAD * -lon
        val phi = RAD * lat
        val d = toDays(ms)
        val n = julianCycle(d, lw)
        val ds = approxTransit(0.0, lw, n)
        val m = solarMeanAnomaly(ds)
        val l = eclipticLongitude(m)
        val dec = declination(l, 0.0)
        val jNoon = solarTransitJ(ds, m, l)
        fun pair(angleDeg: Double): Pair<Long?, Long?> {
            val w = hourAngle(angleDeg * RAD, phi, dec)
            if (w.isNaN()) return null to null
            val jSet = solarTransitJ(approxTransit(w, lw, n), m, l)
            val jRise = jNoon - (jSet - jNoon)
            return fromJulian(jRise) to fromJulian(jSet)
        }
        val (rise, set) = pair(-0.833)
        val (dawn, dusk) = pair(-6.0)
        return SunTimes(rise, set, dawn, dusk, fromJulian(jNoon))
    }

    /** Salida y puesta del sol para una fecha local (se evalúa al mediodía local). */
    fun sunTimes(date: LocalDate, zone: ZoneId, lat: Double, lon: Double): SunTimes =
        sunTimes(date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), lat, lon)

    fun moonIllumination(ms: Long): MoonIllumination {
        val d = toDays(ms)
        val s = sunCoords(d)
        val m = moonCoords(d)
        val sdist = 149598000.0
        val phi = acos(sin(s.dec) * sin(m.dec) + cos(s.dec) * cos(m.dec) * cos(s.ra - m.ra))
        val inc = atan2(sdist * sin(phi), m.dist - sdist * cos(phi))
        val angle = atan2(cos(s.dec) * sin(s.ra - m.ra), sin(s.dec) * cos(m.dec) - cos(s.dec) * sin(m.dec) * cos(s.ra - m.ra))
        return MoonIllumination((1 + cos(inc)) / 2, 0.5 + 0.5 * inc * (if (angle < 0) -1 else 1) / PI)
    }

    private fun moonAltitude(ms: Long, lat: Double, lon: Double): Double {
        val lw = RAD * -lon
        val phi = RAD * lat
        val d = toDays(ms)
        val c = moonCoords(d)
        val h = siderealTime(d, lw) - c.ra
        val alt = altitude(h, phi, c.dec)
        return alt + astroRefraction(alt)
    }

    /** Salida y puesta de la luna en el día local [date] (hora local de [zone]). */
    fun moonTimes(date: LocalDate, zone: ZoneId, lat: Double, lon: Double): MoonTimes {
        val t0 = date.atStartOfDay(zone).toInstant().toEpochMilli()
        fun later(h: Double) = t0 + (h * 3_600_000).roundToLong()
        val hc = 0.133 * RAD
        var h0 = moonAltitude(t0, lat, lon) - hc
        var rise: Double? = null
        var set: Double? = null
        var ye = 0.0
        var i = 1
        while (i <= 24) {
            val h1 = moonAltitude(later(i.toDouble()), lat, lon) - hc
            val h2 = moonAltitude(later(i + 1.0), lat, lon) - hc
            val a = (h0 + h2) / 2 - h1
            val b = (h2 - h0) / 2
            val xe = -b / (2 * a)
            ye = (a * xe + b) * xe + h1
            val disc = b * b - 4 * a * h1
            var roots = 0
            var x1 = 0.0
            var x2 = 0.0
            if (disc >= 0) {
                val dx = sqrt(disc) / (abs(a) * 2)
                x1 = xe - dx
                x2 = xe + dx
                if (abs(x1) <= 1) roots++
                if (abs(x2) <= 1) roots++
                if (x1 < -1) x1 = x2
            }
            if (roots == 1) {
                if (h0 < 0) rise = i + x1 else set = i + x1
            } else if (roots == 2) {
                rise = i + if (ye < 0) x2 else x1
                set = i + if (ye < 0) x1 else x2
            }
            if (rise != null && set != null) break
            h0 = h2
            i += 2
        }
        return MoonTimes(
            rise = rise?.let { later(it) },
            set = set?.let { later(it) },
            alwaysUp = rise == null && set == null && ye > 0,
            alwaysDown = rise == null && set == null && ye <= 0,
        )
    }

    fun phaseName(phase: Double): MoonPhaseName {
        val p = ((phase % 1) + 1) % 1
        return MoonPhaseName.entries[(Math.round(p * 8) % 8).toInt()]
    }
}
