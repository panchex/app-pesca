package cl.apppesca.app

import android.content.Context
import cl.apppesca.app.data.AppDatabase
import cl.apppesca.app.data.BundledData
import cl.apppesca.app.data.LocalRepository
import cl.apppesca.app.data.SettingsStore
import cl.apppesca.app.platform.LocationProvider
import cl.apppesca.app.platform.MapPackStore
import cl.apppesca.app.platform.Notifier
import cl.apppesca.app.platform.PhotoStore
import cl.apppesca.core.alerts.AlertEngine
import cl.apppesca.core.catches.EnvironmentBuilder
import cl.apppesca.core.regulations.Regulations
import cl.apppesca.core.time.ChileTime
import cl.apppesca.core.tides.PrecisionThresholds
import cl.apppesca.core.tides.SpotTideResolver
import cl.apppesca.core.trips.TripPlanner
import cl.apppesca.core.weather.OpenMeteoProvider
import cl.apppesca.core.weather.WeatherService
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.util.UUID

/** Inyección de dependencias manual: un solo contenedor por proceso. */
class AppContainer(context: Context) {
    val app: Context = context.applicationContext
    val bundled = BundledData(app)
    val config get() = bundled.config
    val time = ChileTime(bundled.config.timeZone)
    val db = AppDatabase.create(app)
    val repo = LocalRepository(db)
    val settings = SettingsStore(app, BuildConfig.MAPS_BASE_URL)

    val http = HttpClient(OkHttp) {
        install(HttpTimeout) { requestTimeoutMillis = 20_000; connectTimeoutMillis = 10_000 }
        expectSuccess = false
    }

    val weather = WeatherService(
        provider = OpenMeteoProvider(http, bundled.config.weather.historicalAfterDays),
        cache = repo.weatherCache,
        ttlMinutes = bundled.config.weather.cacheTtlMinutes,
        gridDeg = bundled.config.weather.gridRoundingDeg,
    )

    val tides by lazy {
        val p = bundled.config.tides.precisionKm
        SpotTideResolver(bundled.stations, bundled.secondaries, PrecisionThresholds(p.high, p.medium, p.low))
    }
    val environment by lazy { EnvironmentBuilder(tides, weather, time) }
    val regulations by lazy { Regulations(time, bundled.config.regulations.staleAfterDays) }
    val tripPlanner by lazy { TripPlanner(bundled.config.trips, time) }
    val alertEngine by lazy { AlertEngine(time) }

    val location = LocationProvider(app)
    val photos = PhotoStore(app, bundled.config.photos.maxDimensionPx, bundled.config.photos.jpegQuality)
    val notifier = Notifier(app)
    val mapPacks = MapPackStore(app, http)
    val baseMap = cl.apppesca.app.platform.BaseMap(app)
    val offlineMaps by lazy { cl.apppesca.app.platform.OfflineMaps(app) }
    /** Mapas por provincia desde el servidor propio (primera opción); OpenFreeMap queda de respaldo. */
    val serverMaps = cl.apppesca.app.platform.ServerMaps(app, http)
    /** Catálogo de especies: el embebido hasta que el servidor tenga una versión vigente. */
    val species = cl.apppesca.app.platform.ServerSpecies(app, http) { bundled.species }
    /** Cuenta en el servidor propio (Google), roles, solicitudes de ficha y capturas subidas. */
    val cuentas = cl.apppesca.app.platform.Cuentas(app, http)
    val whatsNew = cl.apppesca.app.platform.WhatsNew(app)
    val updater = cl.apppesca.app.platform.AppUpdater(app, http, bundled.config.updates, settings)

    fun newId(): String = UUID.randomUUID().toString()
    fun now(): Long = System.currentTimeMillis()
}
