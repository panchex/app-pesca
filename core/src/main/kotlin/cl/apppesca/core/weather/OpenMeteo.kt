package cl.apppesca.core.weather

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * Adaptador Open-Meteo (Forecast, Marine y Archive). Gratis para uso no comercial, sin clave,
 * atribución CC BY 4.0. NO PROBADO contra la API real desde el entorno de desarrollo (el host
 * estaba bloqueado): las pruebas usan respuestas simuladas con el formato documentado.
 */
class OpenMeteoProvider(
    private val http: HttpClient,
    /** días hacia atrás desde los que se usa la API histórica */
    private val historicalAfterDays: Int = 5,
    private val now: () -> Long = System::currentTimeMillis,
) : WeatherProvider {
    override val id = "open-meteo"
    override val attribution = ATTRIBUTION

    companion object {
        const val ATTRIBUTION = "Datos del tiempo: Open-Meteo.com (CC BY 4.0)"
        const val FORECAST = "https://api.open-meteo.com/v1/forecast"
        const val ARCHIVE = "https://archive-api.open-meteo.com/v1/archive"
        const val MARINE = "https://marine-api.open-meteo.com/v1/marine"
        const val WIND_VARS = "wind_speed_10m,wind_gusts_10m,wind_direction_10m"
        const val MARINE_VARS = "wave_height,wave_period,wave_direction"
        private val json = Json { ignoreUnknownKeys = true }

        private fun ymd(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

        fun buildUrl(base: String, q: WeatherQuery, hourly: String): String = URLBuilder(base).apply {
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", q.lat))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", q.lon))
            parameters.append("hourly", hourly)
            parameters.append("timezone", "GMT")
            parameters.append("start_date", ymd(q.fromMs))
            parameters.append("end_date", ymd(q.toMs))
            if (hourly.contains("wind_")) parameters.append("wind_speed_unit", "kmh")
        }.buildString()

        /** Con timezone=GMT las horas vienen como "2026-12-14T05:00" sin zona: son UTC. */
        fun parseTime(s: String): Long = when {
            s.endsWith("Z") -> Instant.parse(s).toEpochMilli()
            else -> LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    }

    private suspend fun getJson(url: String): JsonObject {
        val r = http.get(url)
        val body = r.bodyAsText()
        val j = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val isError = j?.get("error")?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
        if (!r.status.isSuccess() || j == null || isError) {
            val reason = (j?.get("reason") as? JsonPrimitive)?.content ?: "error"
            throw WeatherException("Open-Meteo ${r.status.value}: $reason")
        }
        return j
    }

    private fun JsonObject.series(name: String): List<Double?> =
        ((this["hourly"] as? JsonObject)?.get(name) as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull } ?: emptyList()

    private fun JsonObject.times(): List<Long> =
        ((this["hourly"] as? JsonObject)?.get("time") as? JsonArray)?.map { parseTime((it as JsonPrimitive).content) } ?: emptyList()

    override suspend fun getHourly(q: WeatherQuery): WeatherResult {
        val historical = q.toMs < now() - historicalAfterDays * 86_400_000L
        val wind = getJson(buildUrl(if (historical) ARCHIVE else FORECAST, q, WIND_VARS))
        val times = wind.times()
        val ws = wind.series("wind_speed_10m")
        val wg = wind.series("wind_gusts_10m")
        val wd = wind.series("wind_direction_10m")
        var hourly = times.mapIndexed { i, t -> HourlyWeather(t, ws.getOrNull(i), wg.getOrNull(i), wd.getOrNull(i)) }

        var marineUnavailable = false
        if (q.marine) {
            try {
                val m = getJson(buildUrl(MARINE, q, MARINE_VARS))
                val idx = m.times().withIndex().associate { (i, t) -> t to i }
                val wh = m.series("wave_height")
                val wp = m.series("wave_period")
                val wdir = m.series("wave_direction")
                hourly = hourly.map { h ->
                    val i = idx[h.timeMs]
                    if (i == null) h else h.copy(waveM = wh.getOrNull(i), wavePeriodS = wp.getOrNull(i), waveDirDeg = wdir.getOrNull(i))
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                marineUnavailable = true
            }
        }
        val inRange = hourly.filter { it.timeMs >= q.fromMs - 3_600_000 && it.timeMs <= q.toMs + 3_600_000 }
        return WeatherResult(
            providerId = id,
            attribution = attribution,
            kind = if (historical) WeatherKind.HISTORICO else WeatherKind.PRONOSTICO,
            fetchedAt = now(),
            hourly = inRange,
            marineUnavailable = q.marine && marineUnavailable,
        )
    }
}

class WeatherException(message: String) : Exception(message)
