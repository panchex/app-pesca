package cl.apppesca.core.update

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

/**
 * Actualización de la app desde las GitHub Releases del repositorio.
 *
 * El job de release (.github/workflows/android.yml, al subir un tag vX.Y.Z) publica el APK firmado y
 * un `update.json` con este formato. La app lee
 * `https://github.com/<owner>/<repo>/releases/latest/download/update.json`, compara el versionCode con
 * el instalado y, si hay uno mayor, ofrece descargarlo. Android siempre pide al usuario confirmar la
 * instalación (no hay instalación silenciosa) y solo instala encima si el APK está firmado con la
 * misma llave.
 */
@Serializable
data class UpdateManifest(
    val schema: String = "",
    val applicationId: String,
    val versionCode: Long,
    val versionName: String,
    val tag: String,
    val apk: String,
    val sha256: String,
    val sizeBytes: Long = 0,
    val notes: String = "",
    val publishedAt: String = "",
    /** Commit del que salió este APK (para armar las novedades del siguiente). */
    val commit: String = "",
    /** Novedades de esta versión y de las anteriores, la más nueva primero. */
    val history: List<ReleaseEntry> = emptyList(),
) {
    /** Lo nuevo desde la versión instalada. Si el manifiesto no trae historial, usa [notes]. */
    fun changesSince(installedCode: Long): List<ReleaseEntry> {
        val h = ReleaseNotes.since(history, installedCode)
        if (h.isNotEmpty()) return h
        val lines = notes.lines().map { it.trim().removePrefix("- ").trim() }.filter { it.isNotEmpty() }
        return if (lines.isEmpty()) emptyList() else listOf(ReleaseEntry(versionCode, versionName, changes = lines))
    }

    companion object {
        const val SCHEMA = "app-pesca/update-v1"
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): UpdateManifest = json.decodeFromString(serializer(), text)
    }
}

/** Canales de actualización: la app de prueba (.debug) sigue la pre-release debug-latest. */
object UpdateChannel {
    const val STABLE = "stable"
    const val DEBUG = "debug"
    const val DEBUG_TAG = "debug-latest"
}

/** Repositorio `owner/repo`. Solo letras, números, punto, guion y guion bajo (reglas de GitHub). */
data class GithubRepo(val owner: String, val name: String) {
    /** Canal estable: la última Release vX.Y.Z. */
    val manifestUrl get() = "https://github.com/$owner/$name/releases/latest/download/update.json"

    /** Manifiesto según el canal: "debug" lee la pre-release debug-latest; cualquier otro, la estable. */
    fun manifestUrl(channel: String): String =
        if (channel == UpdateChannel.DEBUG) assetUrl(UpdateChannel.DEBUG_TAG, "update.json") else manifestUrl
    fun assetUrl(tag: String, file: String) = "https://github.com/$owner/$name/releases/download/$tag/$file"

    companion object {
        private val part = Regex("^[A-Za-z0-9._-]{1,100}$")

        /** "owner/repo" → GithubRepo, o null si está vacío o mal formado (actualizaciones apagadas). */
        fun parse(text: String?): GithubRepo? {
            val t = text?.trim()?.removeSuffix(".git")?.removePrefix("https://github.com/") ?: return null
            val p = t.split('/')
            if (p.size != 2 || !p.all { part.matches(it) } || p.any { it == "." || it == ".." }) return null
            return GithubRepo(p[0], p[1])
        }
    }
}

/** Código de versión derivado del tag semántico: vMAYOR.MENOR.PARCHE → MAYOR*1_000_000 + MENOR*1_000 + PARCHE. */
object VersionCode {
    private val semver = Regex("^v?(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun fromTag(tag: String): Long? {
        val m = semver.matchEntire(tag.trim()) ?: return null
        val (a, b, c) = m.destructured
        return a.toLong() * 1_000_000 + b.toLong() * 1_000 + c.toLong()
    }
}

sealed interface UpdateDecision {
    /** No hay nada que hacer (misma versión, más antigua o actualizaciones apagadas). */
    data class UpToDate(val reason: String) : UpdateDecision
    /** El update.json no es confiable o no corresponde a esta app: se ignora. */
    data class Rejected(val reason: String) : UpdateDecision
    data class Available(val manifest: UpdateManifest, val apkUrl: String) : UpdateDecision
}

object UpdatePolicy {
    private val sha = Regex("^[0-9a-f]{64}$")
    private val file = Regex("^[A-Za-z0-9._-]{1,120}\\.apk$")

    fun decide(
        repo: GithubRepo?,
        installedApplicationId: String,
        installedVersionCode: Long,
        manifest: UpdateManifest,
    ): UpdateDecision {
        if (repo == null) return UpdateDecision.UpToDate("sin repositorio configurado")
        if (manifest.schema != UpdateManifest.SCHEMA) return UpdateDecision.Rejected("formato desconocido")
        if (manifest.applicationId != installedApplicationId) return UpdateDecision.Rejected("es para otra app")
        if (!sha.matches(manifest.sha256)) return UpdateDecision.Rejected("sha256 inválido")
        if (!file.matches(manifest.apk)) return UpdateDecision.Rejected("nombre de APK inválido")
        val fromTag = VersionCode.fromTag(manifest.tag) ?: return UpdateDecision.Rejected("tag sin formato vX.Y.Z")
        if (fromTag != manifest.versionCode) return UpdateDecision.Rejected("versionCode no coincide con el tag")
        if (manifest.versionCode <= installedVersionCode) return UpdateDecision.UpToDate("ya está la última versión")
        return UpdateDecision.Available(manifest, repo.assetUrl(manifest.tag, manifest.apk))
    }

    /**
     * Igual que [decide], pero para cualquier origen (servidor propio o GitHub).
     * La pre-release de prueba (tag debug-latest) no tiene vX.Y.Z: ahí solo cuenta el versionCode.
     */
    fun decide(
        origin: UpdateOrigin?,
        installedApplicationId: String,
        installedVersionCode: Long,
        manifest: UpdateManifest,
    ): UpdateDecision {
        if (origin == null) return UpdateDecision.UpToDate("sin origen configurado")
        if (manifest.schema != UpdateManifest.SCHEMA) return UpdateDecision.Rejected("formato desconocido")
        if (manifest.applicationId != installedApplicationId) return UpdateDecision.Rejected("es para otra app")
        if (!sha.matches(manifest.sha256)) return UpdateDecision.Rejected("sha256 inválido")
        if (!file.matches(manifest.apk)) return UpdateDecision.Rejected("nombre de APK inválido")
        if (manifest.versionCode <= 0) return UpdateDecision.Rejected("versionCode inválido")
        if (manifest.tag != UpdateChannel.DEBUG_TAG) {
            val fromTag = VersionCode.fromTag(manifest.tag) ?: return UpdateDecision.Rejected("tag sin formato vX.Y.Z")
            if (fromTag != manifest.versionCode) return UpdateDecision.Rejected("versionCode no coincide con el tag")
        }
        if (manifest.versionCode <= installedVersionCode) return UpdateDecision.UpToDate("ya está la última versión")
        val url = origin.apkUrl(manifest)
        if (!origin.isAllowedApkUrl(url)) return UpdateDecision.Rejected("URL del APK no permitida")
        return UpdateDecision.Available(manifest, url)
    }

    /** Solo se descargan APK desde la página de releases del mismo repositorio, por https. */
    fun isAllowedApkUrl(repo: GithubRepo, url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.host == "github.com" && u.port == -1 && u.rawQuery == null && u.userInfo == null &&
            u.rawPath.startsWith("/${repo.owner}/${repo.name}/releases/download/") && !u.rawPath.contains("..")
    }.getOrDefault(false)

    /** ¿Toca revisar? Se revisa al abrir la app, como máximo una vez cada [intervalHours]. */
    fun isCheckDue(lastCheckMillis: Long?, nowMillis: Long, intervalHours: Int): Boolean =
        lastCheckMillis == null || nowMillis < lastCheckMillis || nowMillis - lastCheckMillis >= intervalHours * 3_600_000L
}

object Sha256 {
    fun hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(input: InputStream, expected: String): Boolean = hex(input).equals(expected.trim(), ignoreCase = true)
}

/** Adaptador de la fuente de actualizaciones (hoy GitHub Releases). */
interface UpdateSource {
    suspend fun latest(): UpdateManifest?
}

class GithubReleaseSource(
    private val http: HttpClient,
    private val repo: GithubRepo,
    private val channel: String = UpdateChannel.STABLE,
) : UpdateSource {
    /** null si no hay release publicada, no hay red o el archivo no se puede leer. */
    override suspend fun latest(): UpdateManifest? = runCatching {
        val r = http.get(repo.manifestUrl(channel))
        if (!r.status.isSuccess()) null else UpdateManifest.parse(r.bodyAsText())
    }.getOrNull()
}

/** Dónde está el update.json y desde dónde se acepta bajar el APK. */
interface UpdateOrigin {
    val manifestUrl: String
    fun apkUrl(manifest: UpdateManifest): String
    fun isAllowedApkUrl(url: String): Boolean
}

/** GitHub Releases del repositorio (solo funciona mientras el repo sea público). */
class GithubOrigin(val repo: GithubRepo, val channel: String = UpdateChannel.STABLE) : UpdateOrigin {
    override val manifestUrl: String get() = repo.manifestUrl(channel)
    override fun apkUrl(manifest: UpdateManifest) = repo.assetUrl(manifest.tag, manifest.apk)
    override fun isAllowedApkUrl(url: String) = UpdatePolicy.isAllowedApkUrl(repo, url)
}

/**
 * Servidor propio del dueño: `<base>/updates/<canal>/update.json`, con el APK en la misma carpeta.
 * La base es solo `https://dominio` (sin ruta, sin puerto, sin query); viene de la compilación, no del repo.
 */
class ServerOrigin private constructor(val base: String, private val host: String, val channel: String) : UpdateOrigin {
    private val dir get() = "/updates/$channel/"
    override val manifestUrl: String get() = "$base${dir}update.json"
    override fun apkUrl(manifest: UpdateManifest) = "$base$dir${manifest.apk}"
    override fun isAllowedApkUrl(url: String): Boolean = runCatching {
        val u = URI(url)
        val rest = u.rawPath.removePrefix(dir)
        u.scheme == "https" && u.host.equals(host, ignoreCase = true) && u.port == -1 && u.rawQuery == null &&
            u.rawFragment == null && u.userInfo == null && u.rawPath.startsWith(dir) && rest.isNotEmpty() &&
            !rest.contains('/') && !rest.contains("..")
    }.getOrDefault(false)

    companion object {
        private val channelRx = Regex("^[a-z0-9-]{1,20}$")

        /** `https://dominio` → origen, o null si está vacío o no es una base https limpia. */
        fun parse(baseUrl: String?, channel: String): ServerOrigin? {
            val host = HttpsBase.host(baseUrl) ?: return null
            if (!channelRx.matches(channel)) return null
            return ServerOrigin("https://$host", host, channel)
        }
    }
}

/** Valida una base `https://dominio` (sin ruta, puerto, query ni usuario). */
object HttpsBase {
    private val hostRx = Regex("^[A-Za-z0-9.-]{1,253}$")

    fun host(baseUrl: String?): String? = runCatching {
        val t = baseUrl?.trim()?.trimEnd('/') ?: return null
        if (t.isEmpty()) return null
        val u = URI(t)
        val h = u.host ?: return null
        if (u.scheme != "https" || u.port != -1 || u.userInfo != null || u.rawQuery != null || u.rawFragment != null) return null
        if (!u.rawPath.isNullOrEmpty() || !hostRx.matches(h) || !h.contains('.') || h.contains("..")) return null
        h.lowercase()
    }.getOrNull()

    fun normalize(baseUrl: String?): String? = host(baseUrl)?.let { "https://$it" }
}

/** Orígenes en orden: primero el servidor propio, después GitHub como respaldo. */
object UpdateOrigins {
    /** true si la lista incluye el servidor propio (lo que hay que confirmar antes de volver privado el repo). */
    fun hasServer(origins: List<UpdateOrigin>): Boolean = origins.any { it is ServerOrigin }

    fun of(serverBase: String?, repo: GithubRepo?, channel: String): List<UpdateOrigin> =
        listOfNotNull(ServerOrigin.parse(serverBase, channel), repo?.let { GithubOrigin(it, channel) })
}

/**
 * Revisa todos los orígenes y se queda con la versión disponible más alta (en empate, el primero de la
 * lista, o sea el servidor). Si ningún origen responde, devuelve null: la app sigue igual y reintenta
 * en la próxima apertura.
 */
class UpdateChecker(private val http: HttpClient, private val userAgent: String? = null) {
    suspend fun fetch(origin: UpdateOrigin): UpdateManifest? = runCatching {
        // El User-Agent lleva la versión instalada: el servidor lo registra para saber quién preguntó.
        val r = http.get(origin.manifestUrl) { userAgent?.let { header("User-Agent", it) } }
        if (!r.status.isSuccess()) null else UpdateManifest.parse(r.bodyAsText())
    }.getOrNull()

    suspend fun check(origins: List<UpdateOrigin>, applicationId: String, installedVersionCode: Long): UpdateDecision? {
        val decisions = origins.mapNotNull { o -> fetch(o)?.let { UpdatePolicy.decide(o, applicationId, installedVersionCode, it) } }
        if (decisions.isEmpty()) return null
        return decisions.filterIsInstance<UpdateDecision.Available>().maxByOrNull { it.manifest.versionCode }
            ?: decisions.firstOrNull { it is UpdateDecision.UpToDate }
            ?: decisions.first()
    }
}
