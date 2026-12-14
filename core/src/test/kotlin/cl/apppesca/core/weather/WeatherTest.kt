package cl.apppesca.core.weather

import cl.apppesca.core.TestUtil.ms
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Respuestas simuladas con el formato documentado de Open-Meteo (la API real no se pudo consultar desde acá). */
class WeatherTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val windBody = """{"hourly":{"time":["2026-12-14T12:00","2026-12-14T13:00","2026-12-14T14:00"],
        "wind_speed_10m":[10.0,12.5,null],"wind_gusts_10m":[20.0,25.0,null],"wind_direction_10m":[180,190,null]}}"""
    private val marineBody = """{"hourly":{"time":["2026-12-14T12:00","2026-12-14T13:00"],
        "wave_height":[1.2,1.4],"wave_period":[8.0,8.5],"wave_direction":[250,255]}}"""
    private val q = WeatherQuery(-41.4717, -72.9367, ms("2026-12-14T12:00:00Z"), ms("2026-12-14T14:00:00Z"), marine = true)
    private val now = ms("2026-12-14T10:00:00Z")

    @Test fun `construye la URL con km por hora, UTC y fechas`() {
        val u = OpenMeteoProvider.buildUrl(OpenMeteoProvider.FORECAST, q, OpenMeteoProvider.WIND_VARS)
        assertTrue(u.startsWith("https://api.open-meteo.com/v1/forecast?"))
        for (p in listOf("latitude=-41.4717", "longitude=-72.9367", "timezone=GMT", "start_date=2026-12-14", "end_date=2026-12-14", "wind_speed_unit=kmh")) assertTrue(p in u, p)
        assertTrue("wind_speed_unit" !in OpenMeteoProvider.buildUrl(OpenMeteoProvider.MARINE, q, OpenMeteoProvider.MARINE_VARS))
    }

    @Test fun `une viento y oleaje por hora`() = runTest {
        val urls = mutableListOf<String>()
        val http = HttpClient(MockEngine { req ->
            urls += req.url.toString()
            respond(if (req.url.host.startsWith("marine")) marineBody else windBody, HttpStatusCode.OK, json)
        })
        val r = OpenMeteoProvider(http, now = { now }).getHourly(q)
        assertEquals(WeatherKind.PRONOSTICO, r.kind)
        assertEquals(3, r.hourly.size)
        assertEquals(12.5, r.hourly[1].windKmh); assertEquals(1.4, r.hourly[1].waveM)
        assertEquals(null, r.hourly[2].waveM)
        assertTrue(urls.any { "api.open-meteo.com" in it } && urls.any { "marine-api" in it })
        assertTrue("CC BY 4.0" in r.attribution)
    }

    @Test fun `fechas pasadas usan la API historica`() = runTest {
        val urls = mutableListOf<String>()
        val http = HttpClient(MockEngine { req -> urls += req.url.toString(); respond(windBody, HttpStatusCode.OK, json) })
        val r = OpenMeteoProvider(http, now = { ms("2027-01-30T00:00:00Z") }).getHourly(q.copy(marine = false))
        assertEquals(WeatherKind.HISTORICO, r.kind)
        assertTrue(urls.single().startsWith(OpenMeteoProvider.ARCHIVE))
    }

    @Test fun `si falla el oleaje igual entrega el viento`() = runTest {
        val http = HttpClient(MockEngine { req -> if (req.url.host.startsWith("marine")) respondError(HttpStatusCode.BadRequest) else respond(windBody, HttpStatusCode.OK, json) })
        val r = OpenMeteoProvider(http, now = { now }).getHourly(q)
        assertTrue(r.marineUnavailable); assertEquals(10.0, r.hourly[0].windKmh)
    }

    @Test fun `error de la API se informa`() = runTest {
        val http = HttpClient(MockEngine { respond("""{"error":true,"reason":"bad"}""", HttpStatusCode.BadRequest, json) })
        assertFailsWith<WeatherException> { OpenMeteoProvider(http, now = { now }).getHourly(q) }
    }

    @Test fun `cache con vencimiento y dato viejo sin red`() = runTest {
        var calls = 0; var fail = false; var t = now
        val prov = object : WeatherProvider {
            override val id = "fake"; override val attribution = "x"
            override suspend fun getHourly(q: WeatherQuery): WeatherResult {
                calls++; if (fail) throw WeatherException("sin red")
                return WeatherResult(id, attribution, WeatherKind.PRONOSTICO, t, listOf(HourlyWeather(q.fromMs, 5.0)))
            }
        }
        val svc = WeatherService(prov, InMemoryWeatherCache(), ttlMinutes = 60, now = { t })
        svc.get(q); svc.get(q.copy(lat = q.lat + 0.001))
        assertEquals(1, calls) // misma celda de 0,05°
        t += 61 * 60_000; fail = true
        val r = svc.get(q)
        assertTrue(r.fromCache && r.stale)
    }

    @Test fun `hora mas cercana, tendencia y rumbo`() {
        val h = (0..6).map { HourlyWeather(now + it * 3_600_000L, 10.0 + it * 3) }
        assertEquals(now + 3_600_000L, WeatherMath.nearestHour(h, now + 80 * 60_000)?.timeMs)
        assertEquals(null, WeatherMath.nearestHour(h, now + 10 * 3_600_000L))
        assertEquals(WindTrend.SUBE, WeatherMath.windTrend(h, now, 3))
    }
}
