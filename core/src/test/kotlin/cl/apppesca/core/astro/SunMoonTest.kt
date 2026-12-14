package cl.apppesca.core.astro

import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.time.ChileTime
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SunMoonTest {
    private val lat = -41.48; private val lon = -72.95

    @Test fun `luna llena y luna nueva de enero 2024`() {
        val full = SunMoon.moonIllumination(ms("2024-01-25T17:54:00Z"))
        assertEquals(0.5, full.phase, 0.02); assertTrue(full.fraction > 0.99)
        assertEquals(MoonPhaseName.LLENA, full.phaseName)
        val nw = SunMoon.moonIllumination(ms("2024-01-11T11:57:00Z"))
        assertTrue(nw.fraction < 0.01); assertEquals(MoonPhaseName.NUEVA, nw.phaseName)
    }

    @Test fun `nombres de fase`() {
        assertEquals(MoonPhaseName.CUARTO_CRECIENTE, SunMoon.phaseName(0.25))
        assertEquals(MoonPhaseName.NUEVA, SunMoon.phaseName(0.99))
    }

    @Test fun `mediodia solar en Puerto Montt cerca de las 16 52 UTC`() {
        val s = SunMoon.sunTimes(ms("2026-12-21T16:00:00Z"), lat, -72.94)
        val noon = ms("2026-12-21T16:52:00Z")
        assertTrue(abs(s.solarNoon - noon) < 16 * 60_000, "mediodía ${java.time.Instant.ofEpochMilli(s.solarNoon)}")
    }

    @Test fun `amanecer de verano en Puerto Montt entre 5 y 7 hora local y antes del ocaso`() {
        val s = SunMoon.sunTimes(LocalDate.parse("2026-12-21"), ChileTime().zone, lat, lon)
        val rise = assertNotNull(s.sunrise); val set = assertNotNull(s.sunset)
        assertTrue(ChileTime().localHour(rise) in 5..7)
        assertTrue(rise < set)
    }

    @Test fun `en el ecuador el dia dura cerca de 12 horas en el equinoccio`() {
        val s = SunMoon.sunTimes(LocalDate.parse("2026-03-20"), ZoneOffset.UTC, 0.0, 0.0)
        val h = (s.sunset!! - s.sunrise!!) / 3_600_000.0
        assertEquals(12.1, h, 0.2)
    }

    @Test fun `la luna sale o se pone en un dia normal`() {
        val m = SunMoon.moonTimes(LocalDate.parse("2026-12-14"), ChileTime().zone, lat, lon)
        assertTrue(m.rise != null || m.set != null || m.alwaysUp || m.alwaysDown)
    }
}
