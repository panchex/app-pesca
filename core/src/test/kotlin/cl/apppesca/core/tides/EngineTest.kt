package cl.apppesca.core.tides

import cl.apppesca.core.TestUtil
import cl.apppesca.core.model.WaterType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EngineTest {
    /** Curva coseno de prueba: h = mean + amp·cos(ωt) + wiggle·cos(8ωt). Pleamar en t=0. */
    private class Cosine(val amp: Double, val periodH: Double, override val meanM: Double, val wiggle: Double = 0.0) : TideCurve {
        val w = 2 * PI / (periodH * 3_600_000)
        override fun heightAt(ms: Long) = meanM + amp * cos(w * ms) + wiggle * cos(8 * w * ms)
        override fun rateAt(ms: Long) = (-amp * w * sin(w * ms) - 8 * wiggle * w * sin(8 * w * ms)) * 3_600_000
    }

    private val h = 3_600_000L

    @Test fun `extremos de un coseno alternan y caen en el lugar correcto`() {
        val c = Cosine(1.0, 12.0, 0.0)
        val ext = TideAnalysis.findExtremes(c, h, 26 * h)
        assertEquals(listOf(ExtremeType.LOW, ExtremeType.HIGH, ExtremeType.LOW, ExtremeType.HIGH), ext.map { it.type })
        assertTrue(abs(ext[0].timeMs - 6 * h) <= 2000)
        assertEquals(1.0, ext[1].heightM, 1e-6)
    }

    @Test fun `estado a las 3 horas de un coseno`() {
        val c = Cosine(1.5, 12.0, 3.0)
        val s = TideAnalysis.state(c, 3 * h)
        assertEquals(TideTrend.BAJANDO, s.trend)
        assertEquals(ExtremeType.LOW, s.next.type)
        assertEquals(180, s.minutesToNext)
        assertEquals(3.0, s.cycleRangeM, 1e-6)
        assertEquals(-78.54, s.rateCmPerHour, 0.01)
        assertEquals(50.0, s.meanCycleRateCmPerHour, 0.01)
    }

    @Test fun `filtra ondulaciones menores a 2 cm`() {
        val c = Cosine(1.0, 12.0, 0.0, wiggle = 0.004)
        val ext = TideAnalysis.findExtremes(c, h, 26 * h, TideAnalysis.Options(stepMinutes = 5))
        assertEquals(4, ext.size)
    }

    @Test fun `nextExtremes devuelve 4 alternados`() {
        val m = HarmonicModel(TideStation.parse(TestUtil.resource("synthetic_station.json")))
        val ext = TideAnalysis.nextExtremes(m, TestUtil.ms("2027-03-01T00:00:00Z"))
        assertEquals(4, ext.size)
        ext.zipWithNext().forEach { (a, b) -> assertTrue(a.type != b.type && a.timeMs < b.timeMs) }
    }

    @Test fun `la velocidad analitica coincide con la diferencia finita`() {
        val m = HarmonicModel(TideStation.parse(TestUtil.resource("synthetic_station.json")))
        val t = TestUtil.ms("2028-06-01T05:00:00Z")
        val fd = (m.heightAt(t + 30_000) - m.heightAt(t - 30_000)) / (60_000.0 / 3_600_000)
        assertEquals(fd, m.rateAt(t), 5e-4)
    }

    @Test fun `desfase de 30 min mueve los extremos y escala la altura`() {
        val base = Cosine(1.0, 12.0, 2.0)
        val off = base.withOffset(TideOffset(30.0, 1.2, 0.1))
        val a = TideAnalysis.findExtremes(base, h, 13 * h)
        val b = TideAnalysis.findExtremes(off, h, 13 * h)
        assertTrue(abs((b[0].timeMs - a[0].timeMs) - 30 * 60_000) <= 2000)
        assertEquals(2 + 1.2 + 0.1, off.heightAt(30 * 60_000), 1e-9)
    }

    @Test fun `combinar desfases`() {
        val c = TideOffset(20.0, 1.1, 0.05) + TideOffset(-5.0, 1.0, 0.02)
        assertEquals(15.0, c.timeMinutes, 1e-9); assertEquals(1.1, c.heightFactor, 1e-9); assertEquals(0.07, c.heightOffsetM, 1e-9)
    }

    @Test fun `precision segun distancia`() {
        assertEquals(PrecisionLevel.ALTA, Precision.forDistance(3.0).level)
        assertEquals(PrecisionLevel.MEDIA, Precision.forDistance(20.0).level)
        assertEquals(PrecisionLevel.BAJA, Precision.forDistance(50.0).level)
        assertEquals(PrecisionLevel.MUY_BAJA, Precision.forDistance(300.0).level)
        assertEquals(PrecisionLevel.AJUSTADA, Precision.forDistance(300.0, manuallyAdjusted = true).level)
        assertEquals(111.2, Precision.distanceKm(0.0, 0.0, 1.0, 0.0), 0.1)
    }

    @Test fun `marea de un spot`() {
        val st = TideStation.parse(TestUtil.resource("synthetic_station.json"))
        val p1 = SecondaryPoint("p1", "Punto", -42.01, -73.49, st.id, TideOffset(25.0, 0.9, 0.0), DataStatus.EJEMPLO)
        val r = SpotTideResolver(listOf(st), listOf(p1))
        assertIs<SpotTideResult.NoTide>(r.resolve(-41.0, -72.0, WaterType.LAGO))
        assertIs<SpotTideResult.NoTide>(r.resolve(-41.0, -72.0, WaterType.RIO))
        assertIs<SpotTideResult.NoStation>(SpotTideResolver(emptyList()).resolve(-41.0, -72.0, WaterType.MAR))
        val ok = assertIs<SpotTideResult.Ok>(r.resolve(-42.0, -73.5, WaterType.MAR))
        assertEquals("p1", ok.secondary?.id); assertEquals(PrecisionLevel.ALTA, ok.precision.level)
        val adj = assertIs<SpotTideResult.Ok>(r.resolve(-42.0, -73.5, WaterType.MAR, TideOffset(5.0)))
        assertEquals(PrecisionLevel.AJUSTADA, adj.precision.level)
        assertEquals(30.0, adj.offset.timeMinutes, 1e-9)
    }

    @Test fun `estacion invalida se rechaza`() {
        val good = TestUtil.resource("synthetic_station.json")
        assertFailsWith<StationFormatException> { TideStation.parse(good.replace("\"label\"", "\"labelX\"")) }
        assertFailsWith<StationFormatException> { TideStation.parse(good.replace("app-pesca/tide-station", "otra-cosa")) }
        assertFailsWith<Exception> { TideStation.parse(good.replaceFirst("\"M2\"", "\"ZZ\"")) }
    }

    @Test fun `conversion de dias UTide`() {
        assertEquals(719163.0, TideTime.toUtideDays(0L), 1e-9)
        assertEquals(730120.5, TideTime.toUtideDays(TestUtil.ms("2000-01-01T12:00:00Z")), 1e-9)
    }

    @Test fun `derivadas astronomicas coinciden con diferencias finitas`() {
        val jd = 740000.25
        val a = UtAstron.astro(jd); val b = UtAstron.astro(jd + 1e-4)
        val der = UtAstron.astron(jd).ader
        for (i in 1 until 6) assertEquals(der[i], (b[i] - a[i]) / 1e-4, 5e-5, "ader[$i]")
    }
}
