package cl.apppesca.app.platform

import cl.apppesca.app.AppContainer
import cl.apppesca.app.R
import cl.apppesca.core.license.Licenses
import cl.apppesca.core.license.TripLicenseReminder
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.Trip
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.tides.SpotTideResult
import cl.apppesca.core.weather.WeatherQuery
import kotlinx.coroutines.flow.first

/** Tareas que corren sin la pantalla: avisos programados y clima pendiente. Los textos nunca llevan coordenadas. */
object Background {
    private const val DAY = 86_400_000L

    /** Completa viento y oleaje de capturas guardadas sin red (RF-4.2). */
    suspend fun completePendingWeather(c: AppContainer) {
        for (k in c.repo.catchesPendingWeather()) {
            val env = k.environment ?: continue
            val lat = k.lat ?: k.spotId?.let { c.repo.getSpot(it) }?.lat ?: continue
            val lon = k.lon ?: k.spotId?.let { c.repo.getSpot(it) }?.lon ?: continue
            val water = k.spotId?.let { c.repo.getSpot(it) }?.waterType ?: WaterType.MAR
            val done = c.environment.withWeather(env, lat, lon, k.time, water)
            // Se relee la captura: si la borraste mientras se pedía el clima, no se revive.
            if (!done.weatherPending) {
                val fresh = c.repo.getCatch(k.id) ?: continue
                c.repo.updateCatchIfExists(fresh.copy(environment = done))
            }
        }
    }

    /** Borra fotos sueltas que ninguna captura ni spot usa. */
    suspend fun sweepPhotos(c: AppContainer) {
        val known = c.repo.photoFileNames()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.photos.sweep(known, c.now()) }
    }

    /** Evalúa cada alerta con el pronóstico de 3 días y programa hasta 3 avisos por alerta. */
    suspend fun planAlerts(c: AppContainer) {
        val now = c.now()
        for (a in c.repo.allAlerts()) {
            for (i in 0 until 3) c.notifier.cancel("alert:${a.id}:$i")
            if (!a.enabled) continue
            val spot = c.repo.getSpot(a.spotId) ?: continue
            val w = runCatching { c.weather.get(WeatherQuery(spot.lat, spot.lon, now, now + 3 * DAY, spot.waterType == WaterType.MAR)) }.getOrNull() ?: continue
            val curve = (c.tides.resolve(spot.lat, spot.lon, spot.waterType, spot.tideManualOffset) as? SpotTideResult.Ok)?.curve
            val windows = c.alertEngine.evaluate(a, w.hourly, curve)
            for (n in c.alertEngine.planNotices(a.id, windows, now)) {
                c.notifier.schedule(
                    n.key, n.at,
                    c.app.getString(R.string.notif_alert_title, spot.name),
                    c.app.getString(R.string.notif_alert_body, c.time.formatDateTime(n.window.start), c.time.formatTime(n.window.end)),
                )
            }
        }
    }

    /** Aviso previo del viaje (RF-8.1) con el recordatorio de licencia (RF-7.5). */
    suspend fun scheduleTrip(c: AppContainer, trip: Trip, spot: Spot) {
        val key = "trip:${trip.id}"
        val at = c.tripPlanner.reminderTime(trip.departure, c.now())
        if (at == null) { c.notifier.cancel(key); return }
        val profile = c.repo.profile.first()
        val lic = when (Licenses.tripReminder(profile, spot.waterType, c.time.localDate(trip.departure))) {
            TripLicenseReminder.NINGUNO -> ""
            TripLicenseReminder.NO_CUBRE -> " " + c.app.getString(R.string.lic_trip_no_cubre)
            TripLicenseReminder.VENCIDA_ESE_DIA -> " " + c.app.getString(R.string.lic_trip_vencida)
            TripLicenseReminder.SIN_LICENCIA -> " " + c.app.getString(R.string.lic_trip_sin)
        }
        c.notifier.schedule(
            key, at,
            c.app.getString(R.string.notif_trip_title, spot.name),
            tripBody(c, trip) + lic,
        )
    }

    /** Texto del aviso: salida, encuentro (hora y lugar) y especies que se buscan. */
    private fun tripBody(c: AppContainer, trip: Trip): String {
        val parts = mutableListOf(c.app.getString(R.string.notif_trip_body, c.time.formatDateTime(trip.departure)))
        val place = trip.meetPlace
        val meet = trip.meetTime
        when {
            meet != null && place != null -> parts += c.app.getString(R.string.notif_trip_encuentro, c.time.formatTime(meet), place)
            meet != null -> parts += c.app.getString(R.string.notif_trip_encuentro_hora, c.time.formatTime(meet))
            place != null -> parts += c.app.getString(R.string.notif_trip_encuentro_lugar, place)
        }
        if (trip.targetSpeciesIds.isNotEmpty()) {
            val names = trip.targetSpeciesIds.map { id -> c.species.current?.get(id)?.commonName ?: id }
            parts += c.app.getString(R.string.notif_trip_objetivo, names.joinToString(", "))
        }
        return parts.joinToString(" ")
    }

    fun cancelTrip(c: AppContainer, tripId: String) = c.notifier.cancel("trip:$tripId")

    /** Aviso de vencimiento de licencia (RF-7.5), a las 10:00 hora de Chile del día de aviso. */
    fun scheduleLicense(c: AppContainer, p: Profile) {
        val key = "licencia"
        val day = Licenses.reminderDate(p)
        if (day == null) { c.notifier.cancel(key); return }
        val at = c.time.startOfDay(day) + 10 * 3_600_000L
        if (at < c.now()) { c.notifier.cancel(key); return }
        c.notifier.schedule(key, at, c.app.getString(R.string.notif_lic_title), c.app.getString(R.string.notif_lic_body, p.expiresOn.orEmpty()))
    }
}
