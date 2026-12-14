package cl.apppesca.core.catches

import cl.apppesca.core.TestUtil
import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.LastUsed
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.tides.SpotTideResolver
import cl.apppesca.core.tides.TideStation
import cl.apppesca.core.weather.HourlyWeather
import cl.apppesca.core.weather.InMemoryWeatherCache
import cl.apppesca.core.weather.WeatherException
import cl.apppesca.core.weather.WeatherKind
import cl.apppesca.core.weather.WeatherProvider
import cl.apppesca.core.weather.WeatherQuery
import cl.apppesca.core.weather.WeatherResult
import cl.apppesca.core.weather.WeatherService
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatchesTest {
    @Test fun `normaliza la captura`() {
        val c = CatchRules.create(CatchInput(time = 5, timeSource = TimeSource.MANUAL, speciesId = "robalo", speciesOtherText = "x", lengthCm = -3.0, weightKg = 1.2, rod = "  ", notes = " ok "), "c", 9)
        assertNull(c.speciesOtherText); assertNull(c.lengthCm); assertEquals(1.2, c.weightKg); assertNull(c.rod); assertEquals("ok", c.notes)
        val o = CatchRules.create(CatchInput(time = 5, timeSource = TimeSource.MANUAL, speciesId = "otro", speciesOtherText = " pez raro "), "c", 9)
        assertEquals("pez raro", o.speciesOtherText)
    }

    @Test fun `recuerda lo ultimo usado`() {
        val c = CatchRules.create(CatchInput(time = 5, timeSource = TimeSource.AHORA, lureId = "l2"), "c", 9)
        assertEquals(LastUsed(lureId = "l2", rod = "Caña A"), CatchRules.lastUsedAfter(LastUsed(lureId = "l1", rod = "Caña A"), c))
    }

    @Test fun `senuelos y estadisticas`() {
        assertFailsWith<ValidationException> { CatchRules.lure(LureInput(" "), "l", 1) }
        val l = CatchRules.lure(LureInput(" Cuchara ", weightG = 7.0, quantity = -1), "l", 1)
        assertEquals("Cuchara", l.name); assertNull(l.quantity)
        val cs = listOf(
            Catch("a", "s1", 10, TimeSource.AHORA, lureId = "l", createdAt = 0),
            Catch("b", "s2", 20, TimeSource.AHORA, lureId = "l", createdAt = 0),
            Catch("c", "s1", 30, TimeSource.AHORA, lureId = "otro", createdAt = 0),
        )
        val st = CatchRules.lureStats(l, cs)
        assertEquals(listOf("b", "a"), st.catches.map { it.id }); assertEquals(listOf("s2", "s1"), st.spotIds)
    }

    private val station = TideStation.parse(TestUtil.resource("synthetic_station.json"))

    @Test fun `entorno automatico con marea, luna y viento`() = runTest {
        val at = ms("2026-12-14T15:10:00Z")
        val prov = object : WeatherProvider {
            override val id = "f"; override val attribution = "Open-Meteo (CC BY 4.0)"
            override suspend fun getHourly(q: WeatherQuery) = WeatherResult(id, attribution, WeatherKind.PRONOSTICO, at,
                listOf(HourlyWeather(ms("2026-12-14T15:00:00Z"), 12.0, 20.0, 200.0, 1.1, 9.0, 260.0)))
        }
        val b = EnvironmentBuilder(SpotTideResolver(listOf(station)), WeatherService(prov, InMemoryWeatherCache(), now = { at }))
        val env = b.build(station.lat, station.lon, at, WaterType.MAR)
        val tide = assertNotNull(env.tide)
        assertEquals("sintetico", tide.stamp.status)
        assertEquals("alta", tide.precision)
        assertEquals(12.0, env.wind?.speedKmh); assertEquals(1.1, env.wave?.heightM)
        assertFalse(env.weatherPending)
        assertNotNull(env.moon); assertNotNull(env.sun?.sunrise)
    }

    @Test fun `sin red el clima queda pendiente y en lago no hay marea`() = runTest {
        val prov = object : WeatherProvider {
            override val id = "f"; override val attribution = "x"
            override suspend fun getHourly(q: WeatherQuery): WeatherResult = throw WeatherException("sin red")
        }
        val b = EnvironmentBuilder(SpotTideResolver(listOf(station)), WeatherService(prov, InMemoryWeatherCache()))
        val env = b.build(-41.1, -72.5, ms("2026-12-14T15:10:00Z"), WaterType.LAGO)
        assertNull(env.tide); assertTrue(env.weatherPending)
        assertEquals(1, CatchRules.pendingWeather(listOf(Catch("x", time = 0, timeSource = TimeSource.AHORA, environment = env, createdAt = 0))).size)
    }
}
