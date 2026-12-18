package cl.apppesca.app.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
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
    private val fileMutex = Mutex()

    private val _catalog = MutableStateFlow(loadLocal())
    private val _problem = MutableStateFlow<String?>(null)
    /** Por qué no se pudo usar el catálogo del servidor en esta apertura (null = sin problema o aún no revisa). */
    val problem: StateFlow<String?> = _problem.asStateFlow()
    /** Especies del servidor que se omitieron por venir mal escritas (id: motivo). */
    var skipped: List<String> = emptyList()
        private set
    val catalog: StateFlow<SpeciesCatalog?> = _catalog.asStateFlow()
    val current: SpeciesCatalog? get() = _catalog.value

    /** Versión del servidor en uso (null = catálogo embebido). */
    var serverVersion: String? = runCatching { versionFile.readText().trim() }.getOrNull()?.takeIf { cacheFile.exists() }
        private set

    private fun loadLocal(): SpeciesCatalog? {
        val cached = if (!cacheFile.exists()) null else runCatching { SpeciesCatalog.parseChecked(cacheFile.readText()) }.getOrNull()
        return cached ?: bundled()
    }

    /** Revisa el servidor una vez por apertura. Nunca lanza. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock {
            var parsed: SpeciesCatalog.Lenient? = null
            val r = client.fetchCurrent(base, TIPO, have = serverVersion) { parsed = SpeciesCatalog.parseLenient(it) }
            when (r) {
                is DataFetch.Ok -> if (r.text.isNotEmpty()) runCatching {
                    val p = parsed ?: SpeciesCatalog.parseLenient(r.text)
                    val tmp = File(dir, "catalogo.tmp").apply { writeText(r.text) }
                    if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); check(tmp.renameTo(cacheFile)) { "no se pudo guardar" } }
                    versionFile.writeText(r.version.version)
                    serverVersion = r.version.version
                    skipped = p.skipped
                    _catalog.value = p.catalog
                    _problem.value = null
                }.onFailure { _problem.value = "guardar: ${it.message}" } else _problem.value = null
                // El servidor dice que no hay vigente (p. ej. se retiró): volver al embebido.
                DataFetch.NoCurrent -> {
                    if (serverVersion != null) {
                        cacheFile.delete(); versionFile.delete(); serverVersion = null
                        _catalog.value = bundled()
                    }
                    _problem.value = client.lastProblem
                }
                DataFetch.Unavailable -> _problem.value = client.lastProblem
            }
            if (_problem.value != null) Log.w(TAG, "catálogo del servidor: ${_problem.value}")
            if (skipped.isNotEmpty()) Log.w(TAG, "especies omitidas: ${skipped.joinToString(" | ")}")
        }
    }

    /**
     * Foto de la especie: la que viene dentro del APK si existe (assets data/species/fotos/<archivo>), si no la
     * guardada en el teléfono, y si no se baja del servidor. [maxSide] reduce la imagen al decodificarla
     * (miniaturas de la lista). null si no hay o no se pudo bajar.
     */
    suspend fun photo(s: Species, maxSide: Int = 0): Bitmap? = withContext(Dispatchers.IO) {
        val p = s.photo ?: return@withContext null
        bundledPhoto(p.url)?.let { bytes -> return@withContext decode(maxSide) { o -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) } }
        val url = p.resolve(base) ?: return@withContext null
        // El nombre lleva un resumen de la URL: si el catálogo cambia la foto (y su crédito), se baja la nueva.
        val safeId = s.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val f = File(photoDir, safeId + "-" + Sha256.hex(url.byteInputStream()).take(12) + ".jpg")
        if (!f.exists() || f.length() == 0L) {
            fileMutex.withLock {
                if (f.exists() && f.length() > 0L) return@withLock
                val old = Regex("^" + Regex.escape(safeId) + "(-[0-9a-f]{12})?\\.jpg$")
                photoDir.listFiles()?.filter { it != f && old.matches(it.name) }?.forEach { it.delete() }
                runCatching {
                    val r = http.get(url) { header("User-Agent", OnlineMap.userAgent) }
                    val bytes = if (r.status.isSuccess()) r.bodyAsBytes() else null
                    if (bytes != null && bytes.size <= MAX_PHOTO_BYTES) {
                        val tmp = File(photoDir, f.name + ".tmp").apply { writeBytes(bytes) }
                        if (!tmp.renameTo(f)) tmp.delete()
                    } else Log.w(TAG, "foto ${s.id}: HTTP ${r.status.value}")
                }.onFailure { Log.w(TAG, "foto ${s.id}: ${it.message}") }
            }
            if (!f.exists() || f.length() == 0L) return@withContext null
        }
        decode(maxSide) { o -> BitmapFactory.decodeFile(f.path, o) }
    }

    /** Bytes de la foto embebida en el APK para una URL del servidor (/datos/especies/fotos/<archivo>.jpg). */
    private fun bundledPhoto(url: String): ByteArray? {
        val name = url.trim().removePrefix(BUNDLED_PREFIX).takeIf { url.trim().startsWith(BUNDLED_PREFIX) } ?: return null
        if (!Regex("^[A-Za-z0-9._-]{1,120}\\.jpg$").matches(name) || name.contains("..")) return null
        return runCatching { context.assets.open("data/species/fotos/$name").use { it.readBytes() } }.getOrNull()
    }

    private inline fun decode(maxSide: Int, read: (BitmapFactory.Options?) -> Bitmap?): Bitmap? = runCatching {
        if (maxSide <= 0) return@runCatching read(null)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        read(BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    companion object {
        const val TIPO = "especies"
        private const val TAG = "AppPescaEspecies"
        private const val BUNDLED_PREFIX = "/datos/especies/fotos/"
        private const val MAX_PHOTO_BYTES = 5 * 1024 * 1024
    }
}
