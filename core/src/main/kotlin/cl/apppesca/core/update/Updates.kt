package cl.apppesca.core.update

import io.ktor.client.HttpClient
import io.ktor.client.request.get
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
) {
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
