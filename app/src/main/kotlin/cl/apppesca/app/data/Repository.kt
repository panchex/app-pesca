package cl.apppesca.app.data

import androidx.room.withTransaction
import cl.apppesca.core.backup.BackupData
import cl.apppesca.core.backup.BackupCodec
import cl.apppesca.core.backup.ImportMode
import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.PhotoMeta
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.Trip
import cl.apppesca.core.weather.WeatherCache
import cl.apppesca.core.weather.WeatherResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/** Acceso a los datos locales. Todo vive en el teléfono (Fase 1 sin servidor). */
class LocalRepository(private val db: AppDatabase) {
    private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun Spot.row() = SpotRow(id, name, updatedAt, codec.encodeToString(Spot.serializer(), this))
    private fun SpotRow.model() = codec.decodeFromString(Spot.serializer(), json)
    private fun Catch.row() = CatchRow(id, spotId, lureId, time, environment?.weatherPending == true, codec.encodeToString(Catch.serializer(), this))
    private fun CatchRow.model() = codec.decodeFromString(Catch.serializer(), json)
    private fun PhotoMeta.row() = PhotoRow(id, ownerId, fileName, codec.encodeToString(PhotoMeta.serializer(), this))
    private fun PhotoRow.model() = codec.decodeFromString(PhotoMeta.serializer(), json)
    private fun Lure.row() = LureRow(id, name, codec.encodeToString(Lure.serializer(), this))
    private fun LureRow.model() = codec.decodeFromString(Lure.serializer(), json)
    private fun Trip.row() = TripRow(id, spotId, departure, codec.encodeToString(Trip.serializer(), this))
    private fun TripRow.model() = codec.decodeFromString(Trip.serializer(), json)
    private fun Alert.row() = AlertRow(id, spotId, enabled, codec.encodeToString(Alert.serializer(), this))
    private fun AlertRow.model() = codec.decodeFromString(Alert.serializer(), json)

    // Spots
    val spots: Flow<List<Spot>> = db.spots().all().map { l -> l.map { it.model() } }
    fun spot(id: String): Flow<Spot?> = db.spots().observe(id).map { it?.model() }
    suspend fun getSpot(id: String) = db.spots().get(id)?.model()
    suspend fun saveSpot(s: Spot) = db.spots().upsert(s.row())
    suspend fun deleteSpot(id: String) = db.spots().delete(id)

    // Capturas
    val catches: Flow<List<Catch>> = db.catches().all().map { l -> l.map { it.model() } }
    fun catchesBySpot(spotId: String): Flow<List<Catch>> = db.catches().bySpot(spotId).map { l -> l.map { it.model() } }
    fun catch(id: String): Flow<Catch?> = db.catches().observe(id).map { it?.model() }
    suspend fun getCatch(id: String) = db.catches().get(id)?.model()
    suspend fun saveCatch(c: Catch) = db.catches().upsert(c.row())
    suspend fun deleteCatch(id: String) = db.catches().delete(id)
    suspend fun catchesPendingWeather() = db.catches().pendingWeather().map { it.model() }
    suspend fun allCatches() = db.catches().list().map { it.model() }

    // Fotos
    suspend fun photo(id: String) = db.photos().get(id)?.model()
    suspend fun savePhoto(p: PhotoMeta) = db.photos().upsert(p.row())
    suspend fun deletePhoto(id: String) = db.photos().delete(id)

    // Equipo
    val lures: Flow<List<Lure>> = db.lures().all().map { l -> l.map { it.model() } }
    suspend fun saveLure(l: Lure) = db.lures().upsert(l.row())
    suspend fun deleteLure(id: String) = db.lures().delete(id)

    // Viajes
    val trips: Flow<List<Trip>> = db.trips().all().map { l -> l.map { it.model() } }
    suspend fun getTrip(id: String) = db.trips().get(id)?.model()
    suspend fun saveTrip(t: Trip) = db.trips().upsert(t.row())
    suspend fun deleteTrip(id: String) = db.trips().delete(id)

    // Alertas
    val alerts: Flow<List<Alert>> = db.alerts().all().map { l -> l.map { it.model() } }
    suspend fun allAlerts() = db.alerts().list().map { it.model() }
    suspend fun saveAlert(a: Alert) = db.alerts().upsert(a.row())
    suspend fun deleteAlert(id: String) = db.alerts().delete(id)

    // Perfil
    val profile: Flow<Profile> = db.cache().observeKv(PROFILE).map { r -> r?.let { codec.decodeFromString(Profile.serializer(), it.json) } ?: Profile() }
    suspend fun getProfile(): Profile = db.cache().kv(PROFILE)?.let { codec.decodeFromString(Profile.serializer(), it.json) } ?: Profile()
    suspend fun saveProfile(p: Profile) = db.cache().putKv(KvRow(PROFILE, codec.encodeToString(Profile.serializer(), p)))

    /** Caché de clima persistente para el WeatherService de core. */
    val weatherCache = object : WeatherCache {
        override suspend fun get(key: String) = db.cache().weather(key)?.let { codec.decodeFromString(WeatherResult.serializer(), it.json) }
        override suspend fun put(key: String, value: WeatherResult) =
            db.cache().putWeather(WeatherCacheRow(key, value.fetchedAt, codec.encodeToString(WeatherResult.serializer(), value)))
    }

    // Respaldo (RF-11.1)
    suspend fun snapshot(now: Long) = BackupData(
        exportedAt = now,
        spots = db.spots().list().map { it.model() },
        catches = db.catches().list().map { it.model() },
        photos = db.photos().list().map { it.model() },
        lures = db.lures().list().map { it.model() },
        trips = db.trips().list().map { it.model() },
        alerts = db.alerts().list().map { it.model() },
        profile = getProfile(),
    )

    suspend fun restore(incoming: BackupData, mode: ImportMode, now: Long) {
        val merged = BackupCodec.merge(snapshot(now), incoming, mode)
        db.withTransaction {
            if (mode == ImportMode.REPLACE) {
                db.spots().clear(); db.catches().clear(); db.photos().clear(); db.lures().clear(); db.trips().clear(); db.alerts().clear()
            }
            db.spots().upsertAll(merged.spots.map { it.row() })
            db.catches().upsertAll(merged.catches.map { it.row() })
            db.photos().upsertAll(merged.photos.map { it.row() })
            db.lures().upsertAll(merged.lures.map { it.row() })
            db.trips().upsertAll(merged.trips.map { it.row() })
            db.alerts().upsertAll(merged.alerts.map { it.row() })
            merged.profile?.let { saveProfile(it) }
        }
    }

    companion object { private const val PROFILE = "profile" }
}
