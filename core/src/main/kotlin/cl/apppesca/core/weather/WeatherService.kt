package cl.apppesca.core.weather

import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToLong

/** Servicio de clima con caché sin conexión. La interfaz llama a esto, nunca al proveedor directo. */
class WeatherService(
    private val provider: WeatherProvider,
    private val cache: WeatherCache,
    private val ttlMinutes: Int = 60,
    private val gridDeg: Double = 0.05,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun cacheKey(q: WeatherQuery): String {
        fun r(x: Double) = String.format(Locale.ROOT, "%.2f", (x / gridDeg).roundToLong() * gridDeg)
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
        return "w:${provider.id}:${r(q.lat)}:${r(q.lon)}:${day(q.fromMs)}:${day(q.toMs)}:${if (q.marine) "m" else "n"}"
    }

    suspend fun get(q: WeatherQuery): WeatherResult {
        val key = cacheKey(q)
        val cached = cache.get(key)
        if (cached != null) {
            val ageMin = (now() - cached.fetchedAt) / 60_000.0
            // lo histórico no cambia: siempre sirve la caché
            if (cached.kind == WeatherKind.HISTORICO || ageMin < ttlMinutes) return cached.copy(fromCache = true)
        }
        return try {
            provider.getHourly(q).also { cache.put(key, it) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            cached?.copy(fromCache = true, stale = true) ?: throw e
        }
    }
}
