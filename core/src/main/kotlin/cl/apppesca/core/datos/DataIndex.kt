package cl.apppesca.core.datos

import cl.apppesca.core.update.HttpsBase
import cl.apppesca.core.update.Sha256
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Índice de datos versionados del servidor: `/datos/<tipo>/index.json` (ver docs/server-datos.md).
 * Solo cuenta la versión "vigente" con status "real". Un borrador nunca se trata como definitivo.
 */
@Serializable
data class DataVersion(
    val version: String,
    val file: String,
    val sha256: String,
    val sizeBytes: Long? = null,
    val publishedAt: String? = null,
    val sourceDate: String? = null,
    val status: String? = null,
    val notes: String? = null,
)

@Serializable
data class DataIndex(
    val schema: String? = null,
    val tipo: String? = null,
    val vigente: String? = null,
    val versiones: List<DataVersion> = emptyList(),
) {
    /** La versión vigente, solo si existe, está aprobada (status "real") y su archivo es un nombre simple. */
    fun current(): DataVersion? {
        val v = vigente ?: return null
        return versiones.firstOrNull { it.version == v && it.status == STATUS_REAL && isSafeFile(it.file) && it.sha256.isNotBlank() }
    }

    companion object {
        const val SCHEMA = "app-pesca/data-index"
        const val STATUS_REAL = "real"
        private val json = Json { ignoreUnknownKeys = true }
        private val fileRx = Regex("^[A-Za-z0-9._-]{1,120}$")
        private val tipoRx = Regex("^[a-z-]{1,40}$")

        fun parse(text: String): DataIndex = json.decodeFromString(serializer(), text)
        fun isSafeFile(f: String) = fileRx.matches(f) && !f.contains("..")
        fun indexUrl(base: String, tipo: String): String {
            require(tipoRx.matches(tipo))
            return "${base.trimEnd('/')}/datos/$tipo/index.json"
        }
        fun fileUrl(base: String, tipo: String, v: DataVersion): String {
            require(tipoRx.matches(tipo) && isSafeFile(v.file))
            return "${base.trimEnd('/')}/datos/$tipo/${v.file}"
        }
    }
}

/** Resultado de buscar la versión vigente de un tipo de datos. */
sealed interface DataFetch {
    /** Hay versión vigente y el archivo bajó con su sha256 correcto. */
    data class Ok(val version: DataVersion, val text: String) : DataFetch
    /** El servidor responde, pero no hay versión vigente (solo borradores). */
    data object NoCurrent : DataFetch
    /** Sin servidor configurado, sin red, 404 o archivo inválido: usar lo que ya se tiene. */
    data object Unavailable : DataFetch
}

/** Baja la versión vigente de un tipo. Nunca lanza: cualquier falla es [DataFetch.Unavailable] y queda en [lastProblem]. */
class DataClient(private val http: HttpClient, private val userAgent: String = "app-pesca") {
    /** Por qué falló la última consulta (null = salió bien). Para mostrarlo en la app, no para el servidor. */
    @Volatile var lastProblem: String? = null
        private set

    suspend fun fetchIndex(base: String?, tipo: String): DataIndex? {
        val b = HttpsBase.normalize(base) ?: run { lastProblem = "sin servidor configurado"; return null }
        return runCatching {
            val r = http.get(DataIndex.indexUrl(b, tipo)) { header("User-Agent", userAgent) }
            if (!r.status.isSuccess()) { lastProblem = "índice: HTTP ${r.status.value}"; null } else DataIndex.parse(r.bodyAsText())
        }.getOrElse { lastProblem = "índice: ${it.javaClass.simpleName} ${it.message.orEmpty().take(80)}"; null }
    }

    /**
     * @param have versión que ya está guardada en el teléfono; si es la misma vigente no se vuelve a bajar.
     * @param validate se llama con el texto bajado; si lanza, el archivo se descarta.
     */
    suspend fun fetchCurrent(base: String?, tipo: String, have: String? = null, validate: (String) -> Unit = {}): DataFetch {
        lastProblem = null
        val b = HttpsBase.normalize(base) ?: run { lastProblem = "sin servidor configurado"; return DataFetch.Unavailable }
        val idx = fetchIndex(b, tipo) ?: return DataFetch.Unavailable
        val v = idx.current() ?: run { lastProblem = "sin versión vigente aprobada"; return DataFetch.NoCurrent }
        if (v.version == have) return DataFetch.Ok(v, "")
        return runCatching {
            val r = http.get(DataIndex.fileUrl(b, tipo, v)) { header("User-Agent", userAgent) }
            if (!r.status.isSuccess()) { lastProblem = "${v.file}: HTTP ${r.status.value}"; return DataFetch.Unavailable }
            val bytes = r.bodyAsBytes()
            if (!Sha256.matches(bytes.inputStream(), v.sha256)) { lastProblem = "${v.file}: sha256 no coincide"; return DataFetch.Unavailable }
            val text = bytes.toString(Charsets.UTF_8)
            validate(text)
            DataFetch.Ok(v, text) as DataFetch
        }.getOrElse { lastProblem = "${v.file}: ${it.message?.lineSequence()?.firstOrNull()?.take(120) ?: it.javaClass.simpleName}"; DataFetch.Unavailable }
    }
}
