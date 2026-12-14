package cl.apppesca.core.alerts

import cl.apppesca.core.TestUtil
import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Environment
import cl.apppesca.core.model.TidePhaseFilter
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.tides.HarmonicModel
import cl.apppesca.core.tides.TideStation
import cl.apppesca.core.weather.HourlyWeather
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlertsTest {
    private val e = AlertEngine()
    private val base = ms("2026-12-14T00:00:00Z")
    private val hours = (0 until 24).map { HourlyWeather(base + it * 3_600_000L, if (it < 12) 8.0 else 30.0, null, 180.0) }
    private fun alert(maxWind: Double? = null, phases: List<TidePhaseFilter> = emptyList(), from: Int = 0, to: Int = 24) =
        Alert("a", "s", maxWindKmh = maxWind, tidePhases = phases, hourFrom = from, hourTo = to, createdAt = 0)

    @Test fun `ventana horaria que cruza medianoche`() {
        assertTrue(e.hourInWindow(23, 22, 6)); assertFalse(e.hourInWindow(12, 22, 6))
    }

    @Test fun `viento maximo y horario local agrupados en ventanas`() {
        val w = e.evaluate(alert(15.0, from = 5, to = 9), hours, null)
        assertEquals(1, w.size)
        assertEquals(ms("2026-12-14T08:00:00Z"), w[0].start)
        assertEquals(ms("2026-12-14T12:00:00Z"), w[0].end)
    }

    @Test fun `filtro de marea exige curva y la usa`() {
        assertEquals(0, e.evaluate(alert(phases = listOf(TidePhaseFilter.SUBIENDO)), hours, null).size)
        val m = HarmonicModel(TideStation.parse(TestUtil.resource("synthetic_station.json")))
        val w = e.evaluate(alert(phases = listOf(TidePhaseFilter.SUBIENDO)), hours, m)
        assertTrue(w.isNotEmpty())
        for (win in w) assertTrue(TidePhaseFilter.SUBIENDO in e.tidePhasesAt(m, win.start))
    }

    @Test fun `avisos planificados solo a futuro`() {
        val w = e.evaluate(alert(15.0), hours, null)
        val n = e.planNotices("a", w, ms("2026-12-14T10:00:00Z"))
        assertTrue(n.all { it.at >= ms("2026-12-14T10:00:00Z") })
    }

    @Test fun `capturas parecidas por luna y viento`() {
        fun c(id: String, phase: Double, wind: Double) = Catch(id, time = ms("2026-11-14T12:00:00Z"), timeSource = TimeSource.AHORA,
            environment = Environment(moon = cl.apppesca.core.model.MoonSnapshot(phase, "x", 50.0, cl.apppesca.core.model.DataStamp("t", 0)),
                wind = cl.apppesca.core.model.WindSnapshot(wind, wind, 0.0, cl.apppesca.core.model.DataStamp("t", 0))), createdAt = 0)
        val r = e.similarPastCatches(Conditions(moonPhase = 0.5, windKmh = 10.0), listOf(c("a", 0.5, 11.0), c("b", 0.0, 40.0)), ms("2026-12-14T12:00:00Z"))
        assertEquals(listOf("a"), r.map { it.id })
    }
}
