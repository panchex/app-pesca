package cl.apppesca.app.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import cl.apppesca.app.BuildConfig
import cl.apppesca.core.datos.DataClient
import cl.apppesca.core.datos.DataFetch
import cl.apppesca.core.species.Species
import cl.apppesca.core.species.SpeciesCatalog
import cl.apppesca.core.update.HttpsBase
import cl.apppesca.core.update.Sha256
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Catálogo de especies: el embebido en el APK hasta que el servidor tenga una versión VIGENTE
 * (`/datos/especies/index.json`, status "real"). Un borrador nunca reemplaza al embebido.
 * Si el servidor no responde (sin red, o 404 mientras /datos no esté enrutado) se sigue con lo que hay.
 * Al servidor solo se le pide el índice, el catálogo y las fotos: nada del usuario.
 */
class ServerSpecies(private val context: Context, private val http: HttpClient, private val bundled: () -> SpeciesCatalog?) {
    val base: String? = HttpsBase.normalize(BuildConfig.UPDATE_BASE_URL)

    private val dir get() = File(context.filesDir, "especies").apply { mkdirs() }
    private val cacheFile get() = File(dir, "catalogo-vigente.json")
    private val versionFile get() = File(dir, "catalogo-vigente.version")
    private val photoDir get() = File(dir, "fotos").apply { mkdirs() }
    private val client = DataClient(http, OnlineMap.userAgent)
    private val mutex = Mutex()

    private val _catalog = MutableStateFlow(loadLocal())
    val catalog: StateFlow<SpeciesCatalog?> = _catalog.asStateFlow()
    val current: SpeciesCatalog? get() = _catalog.value

    /** Versión del servidor en uso (null = catálogo embebido). */
    var serverVersion: String? = runCatching { versionFile.readText().trim() }.getOrNull()?.takeIf { cacheFile.exists() }
        private set

    private fun loadLocal(): SpeciesCatalog? {
        val cached = runCatching { SpeciesCatalog.parseChecked(cacheFile.readText()) }.getOrNull()
        return cached ?: bundled()
    }

    /** Revisa el servidor una vez por apertura. Nunca lanza. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock {
            when (val r = client.fetchCurrent(base, TIPO, have = serverVersion) { SpeciesCatalog.parseChecked(it) }) {
                is DataFetch.Ok -> if (r.text.isNotEmpty()) runCatching {
                    val tmp = File(dir, "catalogo.tmp").apply { writeText(r.text) }
                    tmp.renameTo(cacheFile)
                    versionFile.writeText(r.version.version)
                    serverVersion = r.version.version
                    _catalog.value = SpeciesCatalog.parseChecked(r.text)
                }
                // El servidor dice que no hay vigente (p. ej. se retiró): volver al embebido.
                DataFetch.NoCurrent -> if (serverVersion != null) {
                    cacheFile.delete(); versionFile.delete(); serverVersion = null
                    _catalog.value = bundled()
                }
                DataFetch.Unavailable -> Unit
            }
        }
    }

    /** Foto de la especie, guardada en el teléfono tras la primera vez. null si no hay o no se pudo bajar. */
    suspend fun photo(s: Species): Bitmap? = withContext(Dispatchers.IO) {
        val p = s.photo ?: return@withContext null
        val url = p.resolve(base) ?: return@withContext null
        // El nombre lleva un resumen de la URL: si el catálogo cambia la foto (y su crédito), se baja la nueva.
        val safeId = s.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val f = File(photoDir, safeId + "-" + Sha256.hex(url.byteInputStream()).take(12) + ".jpg")
        val old = Regex("^" + Regex.escape(safeId) + "(-[0-9a-f]{12})?\\.jpg$")
        photoDir.listFiles()?.filter { it != f && old.matches(it.name) }?.forEach { it.delete() }
        if (!f.exists() || f.length() == 0L) {
            val ok = runCatching {
                val r = http.get(url) { header("User-Agent", OnlineMap.userAgent) }
                val bytes = if (r.status.isSuccess()) r.bodyAsBytes() else null
                if (bytes == null || bytes.size > MAX_PHOTO_BYTES) false else { f.writeBytes(bytes); true }
            }.getOrDefault(false)
            if (!ok) return@withContext null
        }
        runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()
    }

    companion object {
        const val TIPO = "especies"
        private const val MAX_PHOTO_BYTES = 5 * 1024 * 1024
    }
}
