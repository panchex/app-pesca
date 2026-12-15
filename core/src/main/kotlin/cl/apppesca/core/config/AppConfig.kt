package cl.apppesca.core.config

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Valores configurables (config/app-config.json, copiado como recurso). Nada de esto va escrito a
 * mano en la lógica. Precios y límites son PROPUESTAS del documento (sección 12), no decisiones.
 */
@Serializable
data class AppConfig(
    val regulations: Regulations = Regulations(),
    val plans: Plans = Plans(),
    val tides: Tides = Tides(),
    val weather: Weather = Weather(),
    val photos: Photos = Photos(),
    val trips: Trips = Trips(),
    val license: License = License(),
    val timeZone: String = "America/Santiago",
    val ui: Ui = Ui(),
    val share: Share = Share(),
    val updates: Updates = Updates(),
) {
    @Serializable data class Regulations(val staleAfterDays: Int = 45)

    @Serializable data class Prices(val monthly: Int = 1000, val semesterTotal: Int = 4800, val annualTotal: Int = 7200)

    @Serializable data class Plans(
        val status: String = "propuesta",
        val freeBackedUpCatchesWithPhoto: Int = 10,
        val storageQuotaGB: Int = 5,
        val trialDays: Int = 30,
        val pricesCLP: Prices = Prices(),
        val photoRetentionDaysAfterExpiry: Int? = null,
    )

    @Serializable data class PrecisionKm(val high: Double = 10.0, val medium: Double = 30.0, val low: Double = 80.0)

    @Serializable data class Tides(val precisionKm: PrecisionKm = PrecisionKm(), val nextHoursWindow: Int = 4)

    @Serializable data class Weather(
        val cacheTtlMinutes: Int = 60,
        val gridRoundingDeg: Double = 0.05,
        val trendThresholdKmh: Double = 5.0,
        val historicalAfterDays: Int = 5,
    )

    @Serializable data class Photos(val maxDimensionPx: Int = 1600, val jpegQuality: Double = 0.8)

    @Serializable data class Trips(
        val reminderMinHoursBefore: Int = 24,
        val reminderMaxHoursBefore: Int = 36,
        val quietHoursStart: Int = 22,
        val quietHoursEnd: Int = 8,
    )

    @Serializable data class License(val defaultRemindDaysBefore: Int = 7)

    @Serializable data class Ui(val defaultTheme: String = "dark", val locale: String = "es-CL")

    @Serializable data class Share(val watermark: String = "App de pesca")

    /** Autoactualización desde GitHub Releases. repo vacío = el repo donde compiló CI (BuildConfig). */
    @Serializable data class Updates(val enabled: Boolean = true, val repo: String = "", val checkIntervalHours: Int = 6)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): AppConfig = json.decodeFromString(serializer(), text)

        /** Carga el recurso /app-config.json (copiado desde config/ por Gradle). Sin recurso, valores por defecto. */
        fun load(): AppConfig {
            val text = AppConfig::class.java.getResourceAsStream("/app-config.json")?.bufferedReader()?.use { it.readText() }
            return if (text == null) AppConfig() else parse(text)
        }
    }
}
