package cl.apppesca.core.weather

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** Interfaz común de clima. Toda fuente (Open-Meteo u otra) la implementa. */
data class WeatherQuery(
    val lat: Double,
    val lon: Double,
    val fromMs: Long,
    val toMs: Long,
    /** pedir oleaje (spots de mar) */
    val marine: Boolean,
)

@Serializable
data class HourlyWeather(
    val timeMs: Long,
    val windKmh: Double? = null,
    val gustKmh: Double? = null,
    val windDirDeg: Double? = null,
    val waveM: Double? = null,
    val wavePeriodS: Double? = null,
    val waveDirDeg: Double? = null,
)

@Serializable
enum class WeatherKind { PRONOSTICO, HISTORICO }

@Serializable
data class WeatherResult(
    val providerId: String,
    val attribution: String,
    val kind: WeatherKind,
    val fetchedAt: Long,
    val hourly: List<HourlyWeather>,
    /** viene de la caché porque no hubo red */
    val fromCache: Boolean = false,
    val stale: Boolean = false,
    /** el oleaje no estuvo disponible para estas fechas */
    val marineUnavailable: Boolean = false,
)

interface WeatherProvider {
    val id: String
    val attribution: String
    suspend fun getHourly(q: WeatherQuery): WeatherResult
}

/** Caché persistente (en la app, una tabla Room). */
interface WeatherCache {
    suspend fun get(key: String): WeatherResult?
    suspend fun put(key: String, value: WeatherResult)
}

class InMemoryWeatherCache : WeatherCache {
    private val map = HashMap<String, WeatherResult>()
    override suspend fun get(key: String) = map[key]
    override suspend fun put(key: String, value: WeatherResult) { map[key] = value }
}

enum class WindTrend { SUBE, BAJA, ESTABLE, SIN_DATOS }

object WeatherMath {
    /** Hora más cercana de la serie (máximo 90 minutos de distancia). */
    fun nearestHour(hourly: List<HourlyWeather>, t: Long): HourlyWeather? {
        val best = hourly.minByOrNull { abs(it.timeMs - t) } ?: return null
        return if (abs(best.timeMs - t) <= 90 * 60_000) best else null
    }

    /** Tendencia del viento: media de las próximas N horas frente a la hora actual. */
    fun windTrend(hourly: List<HourlyWeather>, at: Long, hours: Int, thresholdKmh: Double = 5.0): WindTrend {
        val now = nearestHour(hourly, at)?.windKmh ?: return WindTrend.SIN_DATOS
        val window = hourly.filter { it.timeMs > at && it.timeMs <= at + hours * 3_600_000L && it.windKmh != null }
        if (window.isEmpty()) return WindTrend.SIN_DATOS
        val d = window.map { it.windKmh!! }.average() - now
        return when {
            d > thresholdKmh -> WindTrend.SUBE
            d < -thresholdKmh -> WindTrend.BAJA
            else -> WindTrend.ESTABLE
        }
    }

    private val points = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO")

    /** Punto cardinal en español (O = oeste). */
    fun compassPoint(deg: Double?): String {
        if (deg == null || !deg.isFinite()) return "–"
        val d = ((deg % 360) + 360) % 360
        return points[(d / 22.5).roundToInt() % 16]
    }
}
