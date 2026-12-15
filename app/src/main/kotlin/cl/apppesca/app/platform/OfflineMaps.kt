package cl.apppesca.app.platform

import android.content.Context
import cl.apppesca.app.BuildConfig
import cl.apppesca.core.maps.Bbox
import cl.apppesca.core.maps.OfflineLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * Mapa en línea de OpenFreeMap (vectorial, datos de OpenStreetMap, sin claves) y sus descargas
 * sin conexión por región o provincia.
 *
 * Reglas de OpenFreeMap (https://openfreemap.org/tos/): cada descarga la inicia el usuario, tiene a lo
 * más 3.000 teselas y 50 MB, usa a lo más 4 pedidos en paralelo y un User-Agent propio de la app.
 * Los pedidos de teselas dicen qué zona se está mirando (como cualquier mapa en línea); los spots
 * nunca se envían: se dibujan en el teléfono.
 */
object OnlineMap {
    const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val ATTRIBUTION = "OpenFreeMap · © OpenMapTiles · Datos de OpenStreetMap"
    val userAgent = "AppPesca/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})"

    @Volatile private var installed = false

    /** Inicia MapLibre con un cliente HTTP propio: User-Agent de la app y máximo 4 pedidos en paralelo. */
    @Synchronized
    fun init(context: Context) {
        MapLibre.getInstance(context.applicationContext)
        if (installed) return
        val dispatcher = Dispatcher().apply {
            maxRequests = OfflineLimits.MAX_PARALLEL
            maxRequestsPerHost = OfflineLimits.MAX_PARALLEL
        }
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build()) }
            .build()
        HttpRequestUtil.setOkHttpClient(client)
        OfflineManager.getInstance(context.applicationContext).setOfflineMapboxTileCountLimit(OfflineLimits.MAX_TILES)
        installed = true
    }

    /** true: MapLibre puede usar la red. false: solo lo descargado en el teléfono. */
    fun allowNetwork(allow: Boolean) {
        MapLibre.setConnected(if (allow) null else false)
    }
}

/** Estado de una zona descargada (o descargándose). */
data class OfflineZone(
    val regionId: Long,
    val key: String,
    val name: String,
    val maxZoom: Int,
    val bytes: Long,
    val progress: Float?,
    val complete: Boolean,
    val error: String?,
)

class OfflineMaps(private val context: Context) {
    @Serializable private data class Meta(val key: String, val name: String, val maxZoom: Int)

    private val json = Json { ignoreUnknownKeys = true }
    private val regions = mutableMapOf<Long, OfflineRegion>()
    private val _zones = MutableStateFlow<Map<String, OfflineZone>>(emptyMap())
    val zones: StateFlow<Map<String, OfflineZone>> = _zones.asStateFlow()

    private val manager by lazy {
        OnlineMap.init(context)
        OfflineManager.getInstance(context.applicationContext)
    }

    /** Lee lo que ya está descargado (llamar desde el hilo principal). */
    fun refresh() {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                offlineRegions.orEmpty().forEach { r -> track(r, resume = false) }
            }
            override fun onError(error: String) = Unit
        })
    }

    /** Descarga una zona. Devuelve false si el área no cabe en el límite de 3.000 teselas. */
    fun download(key: String, name: String, area: Bbox): Boolean {
        val existing = _zones.value[key]
        if (existing != null && existing.error == null) return true
        if (existing != null) delete(key)
        val plan = OfflineLimits.plan(area) ?: return false
        OnlineMap.init(context)
        OnlineMap.allowNetwork(true) // la descarga la pidió el usuario
        val b = plan.bbox
        val def = OfflineTilePyramidRegionDefinition(
            OnlineMap.STYLE_URL,
            LatLngBounds.from(b.north, b.east, b.south, b.west),
            plan.minZoom.toDouble(),
            plan.maxZoom.toDouble(),
            context.resources.displayMetrics.density.coerceIn(1f, 2f),
            false,
        )
        val meta = json.encodeToString(Meta.serializer(), Meta(key, name, plan.maxZoom)).toByteArray()
        _zones.update { it + (key to OfflineZone(-1, key, name, plan.maxZoom, 0, null, false, null)) }
        manager.createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) = track(offlineRegion, resume = true)
            override fun onError(error: String) {
                _zones.update { it + (key to OfflineZone(-1, key, name, plan.maxZoom, 0, null, false, error)) }
            }
        })
        return true
    }

    fun delete(key: String) {
        val z = _zones.value[key] ?: return
        val r = regions.remove(z.regionId)
        _zones.update { it - key }
        r?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        r?.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = Unit
            override fun onError(error: String) = Unit
        })
    }

    private fun track(r: OfflineRegion, resume: Boolean) {
        val meta = runCatching { json.decodeFromString(Meta.serializer(), String(r.metadata)) }.getOrNull() ?: return
        regions[r.id] = r
        fun put(status: OfflineRegionStatus?, error: String?) {
            val progress = status?.let { s ->
                if (s.requiredResourceCount > 0) (s.completedResourceCount.toFloat() / s.requiredResourceCount).coerceIn(0f, 1f) else null
            }
            _zones.update {
                val old = it[meta.key]
                it + (meta.key to OfflineZone(
                    r.id, meta.key, meta.name, meta.maxZoom,
                    status?.completedResourceSize ?: old?.bytes ?: 0,
                    progress ?: old?.progress,
                    status?.isComplete ?: old?.complete ?: false,
                    error,
                ))
            }
        }
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (status.completedResourceSize > OfflineLimits.MAX_BYTES) {
                    r.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    put(status, ERR_SIZE)
                    return
                }
                put(status, null)
                if (status.isComplete) r.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            override fun onError(error: OfflineRegionError) {
                // Errores de red pasajeros: MapLibre reintenta solo; se muestra el aviso igual.
                put(null, if (error.reason == OfflineRegionError.REASON_CONNECTION) ERR_NET else error.message)
            }
            override fun mapboxTileCountLimitExceeded(limit: Long) {
                r.setDownloadState(OfflineRegion.STATE_INACTIVE)
                put(null, ERR_SIZE)
            }
        })
        r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                put(status, null)
                if (resume || (status != null && !status.isComplete && status.downloadState == OfflineRegion.STATE_ACTIVE)) {
                    r.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }
            }
            override fun onError(error: String?) = put(null, error)
        })
    }

    companion object {
        const val ERR_SIZE = "limite"
        const val ERR_NET = "red"
    }
}
