package cl.apppesca.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * Base local Room (SQLite). Cada tabla guarda columnas para buscar y ordenar, más el objeto completo
 * del modelo de `core` en JSON (columna `json`). Así el formato de respaldo y el de la base son el mismo
 * y no hay mapeos a mano que se desincronicen.
 */

@Entity(tableName = "spots")
data class SpotRow(@PrimaryKey val id: String, val name: String, val updatedAt: Long, val json: String)

@Entity(tableName = "catches", indices = [Index("spotId"), Index("lureId"), Index("time")])
data class CatchRow(
    @PrimaryKey val id: String,
    val spotId: String?,
    val lureId: String?,
    val time: Long,
    val weatherPending: Boolean,
    val json: String,
)

@Entity(tableName = "photos", indices = [Index("ownerId")])
data class PhotoRow(@PrimaryKey val id: String, val ownerId: String, val fileName: String, val json: String)

@Entity(tableName = "lures")
data class LureRow(@PrimaryKey val id: String, val name: String, val json: String)

@Entity(tableName = "trips", indices = [Index("departure")])
data class TripRow(@PrimaryKey val id: String, val spotId: String, val departure: Long, val json: String)

@Entity(tableName = "alerts", indices = [Index("spotId")])
data class AlertRow(@PrimaryKey val id: String, val spotId: String, val enabled: Boolean, val json: String)

/** Caché de clima (pronóstico 1 h, histórico para siempre). */
@Entity(tableName = "weather_cache")
data class WeatherCacheRow(@PrimaryKey val key: String, val fetchedAt: Long, val json: String)

/** Valores sueltos: perfil, etc. */
@Entity(tableName = "kv")
data class KvRow(@PrimaryKey val key: String, val json: String)

@Dao
interface SpotDao {
    @Query("SELECT * FROM spots ORDER BY name COLLATE NOCASE") fun all(): Flow<List<SpotRow>>
    @Query("SELECT * FROM spots") suspend fun list(): List<SpotRow>
    @Query("SELECT * FROM spots WHERE id = :id") suspend fun get(id: String): SpotRow?
    @Query("SELECT * FROM spots WHERE id = :id") fun observe(id: String): Flow<SpotRow?>
    @Upsert suspend fun upsert(row: SpotRow)
    @Upsert suspend fun upsertAll(rows: List<SpotRow>)
    @Query("DELETE FROM spots WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM spots") suspend fun clear()
}

@Dao
interface CatchDao {
    @Query("SELECT * FROM catches ORDER BY time DESC") fun all(): Flow<List<CatchRow>>
    @Query("SELECT * FROM catches") suspend fun list(): List<CatchRow>
    @Query("SELECT * FROM catches WHERE spotId = :spotId ORDER BY time DESC") fun bySpot(spotId: String): Flow<List<CatchRow>>
    @Query("SELECT * FROM catches WHERE id = :id") suspend fun get(id: String): CatchRow?
    @Query("SELECT * FROM catches WHERE id = :id") fun observe(id: String): Flow<CatchRow?>
    @Query("SELECT * FROM catches WHERE weatherPending = 1") suspend fun pendingWeather(): List<CatchRow>
    @Upsert suspend fun upsert(row: CatchRow)
    @Upsert suspend fun upsertAll(rows: List<CatchRow>)
    @Query("DELETE FROM catches WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM catches") suspend fun clear()
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos") suspend fun list(): List<PhotoRow>
    @Query("SELECT * FROM photos WHERE id = :id") suspend fun get(id: String): PhotoRow?
    @Upsert suspend fun upsert(row: PhotoRow)
    @Upsert suspend fun upsertAll(rows: List<PhotoRow>)
    @Query("DELETE FROM photos WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM photos") suspend fun clear()
}

@Dao
interface LureDao {
    @Query("SELECT * FROM lures ORDER BY name COLLATE NOCASE") fun all(): Flow<List<LureRow>>
    @Query("SELECT * FROM lures") suspend fun list(): List<LureRow>
    @Upsert suspend fun upsert(row: LureRow)
    @Upsert suspend fun upsertAll(rows: List<LureRow>)
    @Query("DELETE FROM lures WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM lures") suspend fun clear()
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY departure DESC") fun all(): Flow<List<TripRow>>
    @Query("SELECT * FROM trips") suspend fun list(): List<TripRow>
    @Query("SELECT * FROM trips WHERE id = :id") suspend fun get(id: String): TripRow?
    @Upsert suspend fun upsert(row: TripRow)
    @Upsert suspend fun upsertAll(rows: List<TripRow>)
    @Query("DELETE FROM trips WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM trips") suspend fun clear()
}

@Dao
interface AlertDao {
    @Query("SELECT * FROM alerts") fun all(): Flow<List<AlertRow>>
    @Query("SELECT * FROM alerts") suspend fun list(): List<AlertRow>
    @Upsert suspend fun upsert(row: AlertRow)
    @Upsert suspend fun upsertAll(rows: List<AlertRow>)
    @Query("DELETE FROM alerts WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM alerts") suspend fun clear()
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM weather_cache WHERE `key` = :key") suspend fun weather(key: String): WeatherCacheRow?
    @Upsert suspend fun putWeather(row: WeatherCacheRow)
    @Query("SELECT * FROM kv WHERE `key` = :key") suspend fun kv(key: String): KvRow?
    @Query("SELECT * FROM kv WHERE `key` = :key") fun observeKv(key: String): Flow<KvRow?>
    @Upsert suspend fun putKv(row: KvRow)
}

@Database(
    entities = [SpotRow::class, CatchRow::class, PhotoRow::class, LureRow::class, TripRow::class, AlertRow::class, WeatherCacheRow::class, KvRow::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun spots(): SpotDao
    abstract fun catches(): CatchDao
    abstract fun photos(): PhotoDao
    abstract fun lures(): LureDao
    abstract fun trips(): TripDao
    abstract fun alerts(): AlertDao
    abstract fun cache(): CacheDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "app-pesca.db").build()
    }
}
