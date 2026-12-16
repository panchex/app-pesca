package cl.apppesca.app.platform

import android.content.Context
import cl.apppesca.app.BuildConfig
import cl.apppesca.core.maps.MapIndex
import cl.apppesca.core.maps.ServerPack
import cl.apppesca.core.update.HttpsBase
import cl.apppesca.core.update.Sha256
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Mapas por provincia desde el servidor propio (primera opción de descarga). Son PMTiles completos del
 * mismo OpenStreetMap, sin el tope de 3.000 teselas de OpenFreeMap. Si el servidor no está configurado
 * o no responde, la pantalla de mapas usa OpenFreeMap como respaldo.
 *
 * Archivos en el almacenamiento privado: mapas/srv-<id>.pmtiles (+ .json con nombre y zoom).
 * Al servidor solo se le pide el índice y el archivo de la provincia elegida; nunca un spot.
 */
class ServerMaps(private val context: Context, private val http: HttpClient) {
    val base: String? = HttpsBase.normalize(BuildConfig.UPDATE_BASE_URL)
    val configured: Boolean get() = base != null

    private val dir get() = File(context.filesDir, "mapas").apply { mkdirs() }
    private val indexCache get() = File(dir, "indice-servidor.json")

    private val _index = MutableStateFlow<MapIndex?>(null)
    val index: StateFlow<MapIndex?> = _index.asStateFlow()

    private val _zones = MutableStateFlow<Map<String, OfflineZone>>(emptyMap())
    /** Claves "region:<id>" y "prov:<id>", igual que en [OfflineMaps], para mostrarlas en la misma lista. */
    val zones: StateFlow<Map<String, OfflineZone>> = _zones.asStateFlow()

    fun file(id: String) = File(dir, "srv-$id.pmtiles")
    private fun meta(id: String) = File(dir, "srv-$id.json")

    /** Archivos completos, para dibujarlos sin conexión. */
    fun completedFiles(): List<File> = _zones.value.values.filter { it.complete }
        .map { file(idOf(it.key)) }.filter { it.exists() && it.length() > 0 }

    /** Lee lo ya bajado y el índice (de la red si se puede; si no, la última copia guardada). */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val found = dir.listFiles().orEmpty().filter { it.name.startsWith("srv-") && it.name.endsWith(".pmtiles") }
        val done = found.associate { f ->
            val id = f.name.removePrefix("srv-").removeSuffix(".pmtiles")
            val m = runCatching { meta(id).readText().split('\n') }.getOrNull()
            val name = m?.getOrNull(0).orEmpty().ifBlank { id }
            val zoom = m?.getOrNull(1)?.toIntOrNull() ?: 14
            val key = m?.getOrNull(3)?.takeIf { it == REGION + id || it == PREFIX + id } ?: (PREFIX + id)
            key to OfflineZone(SERVER_REGION, key, name, zoom, f.length(), 1f, true, null)
        }
        _zones.update { cur -> cur.filterValues { !it.complete } + done }
        loadIndex()
    }

    private suspend fun loadIndex() {
        val b = base ?: return
        val fresh = runCatching {
            val r = http.get(MapIndex.indexUrl(b)) { header("User-Agent", OnlineMap.userAgent) }
            if (!r.status.isSuccess()) null else r.bodyAsText().also { MapIndex.parse(it) }
        }.getOrNull()
        if (fresh != null) runCatching { indexCache.writeText(fresh) }
        val text = fresh ?: runCatching { indexCache.readText() }.getOrNull() ?: return
        _index.value = runCatching { MapIndex.parse(text) }.getOrNull()
    }

    fun pack(id: String): ServerPack? = _index.value?.byId?.get(id)

    /**
     * Baja una región o una provincia completa, verifica tamaño y sha256, y recién ahí la deja disponible.
     * Devuelve true si quedó lista.
     */
    suspend fun download(p: ServerPack, name: String): Boolean = withContext(Dispatchers.IO) {
        val b = base ?: return@withContext false
        val provinceId = p.id
        val key = keyFor(p)
        if (_zones.value[key]?.complete == true) return@withContext true
        if (_zones.value[key]?.let { it.error == null } == true) return@withContext false // ya se está bajando
        fun put(bytes: Long, progress: Float?, complete: Boolean, error: String?) = _zones.update {
            it + (key to OfflineZone(SERVER_REGION, key, name, p.maxZoom, bytes, progress, complete, error))
        }
        put(0, 0f, false, null)
        val tmp = File(dir, "srv-$provinceId.part")
        val error = try {
            http.prepareGet(MapIndex.fileUrl(b, p)) { header("User-Agent", OnlineMap.userAgent) }.execute { resp ->
                if (!resp.status.isSuccess()) throw IOException("HTTP ${resp.status.value}")
                resp.bodyAsChannel().toInputStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastShown = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done > p.sizeBytes) throw IllegalStateException(ERR_CHECK)
                            if (done - lastShown > 512 * 1024) {
                                lastShown = done
                                put(done, (done.toFloat() / p.sizeBytes).coerceIn(0f, 1f), false, null)
                            }
                        }
                    }
                }
            }
            val ok = tmp.length() == p.sizeBytes && tmp.inputStream().use { Sha256.matches(it, p.sha256) }
            if (!ok) ERR_CHECK
            else {
                file(provinceId).delete()
                if (!tmp.renameTo(file(provinceId))) ERR_CHECK
                else {
                    runCatching { meta(provinceId).writeText("$name\n${p.maxZoom}\n${p.builtAt}\n$key") }
                    null
                }
            }
        } catch (e: IOException) {
            OfflineMaps.ERR_NET
        } catch (e: Exception) {
            e.message ?: ERR_CHECK
        }
        tmp.delete()
        if (error == null) put(p.sizeBytes, 1f, true, null) else put(0, null, false, error)
        error == null
    }

    fun delete(key: String) {
        if (!key.startsWith(PREFIX) && !key.startsWith(REGION)) return
        val id = idOf(key)
        file(id).delete(); meta(id).delete(); File(dir, "srv-$id.part").delete()
        _zones.update { it - key }
    }

    companion object {
        const val PREFIX = "prov:"
        const val REGION = "region:"
        fun keyFor(p: ServerPack) = (if (p.isRegion) REGION else PREFIX) + p.id
        fun idOf(key: String) = key.removePrefix(PREFIX).removePrefix(REGION)
        const val SERVER_REGION = -2L
        const val ERR_CHECK = "verificacion"
    }
}
