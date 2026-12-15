package cl.apppesca.app.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cl.apppesca.app.BuildConfig
import cl.apppesca.app.data.SettingsStore
import cl.apppesca.core.config.AppConfig
import cl.apppesca.core.update.GithubReleaseSource
import cl.apppesca.core.update.UpdateChannel
import cl.apppesca.core.update.GithubRepo
import cl.apppesca.core.update.Sha256
import cl.apppesca.core.update.UpdateDecision
import cl.apppesca.core.update.UpdateManifest
import cl.apppesca.core.update.UpdatePolicy
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val manifest: UpdateManifest, val apkUrl: String) : UpdateState
    data class Downloading(val manifest: UpdateManifest, val progress: Float?) : UpdateState
    /** Falta el permiso "Instalar apps desconocidas" para esta app: se abrió Ajustes. */
    data class NeedsPermission(val apk: File) : UpdateState
    data class ReadyToInstall(val apk: File) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/**
 * Autoactualización desde GitHub Releases (ver core/update). Solo en builds release: el APK debug
 * usa otro applicationId y otra llave, así que no puede instalarse encima del release.
 * Android siempre pide confirmar la instalación; no hay instalación silenciosa.
 */
class AppUpdater(
    private val context: Context,
    private val http: HttpClient,
    private val config: AppConfig.Updates,
    private val settings: SettingsStore,
) {
    val repo: GithubRepo? = GithubRepo.parse(config.repo.ifBlank { BuildConfig.UPDATE_REPO })
    val enabled: Boolean get() = config.enabled && BuildConfig.UPDATES_ENABLED && repo != null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val dir get() = File(context.cacheDir, "updates").apply { mkdirs() }

    /** Al abrir la app: revisa solo si pasó el intervalo desde la última revisión. */
    suspend fun checkIfDue() {
        if (!enabled) return
        val last = settings.lastUpdateCheck.first()
        // La versión de prueba revisa cada vez que se abre: así llegan las correcciones al tiro.
        val hours = if (BuildConfig.UPDATE_CHANNEL == UpdateChannel.DEBUG) 0 else config.checkIntervalHours
        if (UpdatePolicy.isCheckDue(last, System.currentTimeMillis(), hours)) check()
    }

    suspend fun check() {
        val r = repo
        if (!enabled || r == null) { _state.value = UpdateState.Failed("off"); return }
        _state.value = UpdateState.Checking
        val manifest = GithubReleaseSource(http, r, BuildConfig.UPDATE_CHANNEL).latest()
        settings.setLastUpdateCheck(System.currentTimeMillis())
        if (manifest == null) { _state.value = UpdateState.Failed("network"); return }
        _state.value = when (val d = UpdatePolicy.decide(r, BuildConfig.APPLICATION_ID, BuildConfig.VERSION_CODE.toLong(), manifest)) {
            is UpdateDecision.Available -> UpdateState.Available(d.manifest, d.apkUrl)
            is UpdateDecision.UpToDate -> UpdateState.UpToDate
            is UpdateDecision.Rejected -> UpdateState.Failed("rejected")
        }
    }

    fun dismiss() { _state.value = UpdateState.Idle }

    suspend fun download(available: UpdateState.Available) {
        val r = repo ?: return
        val m = available.manifest
        if (!UpdatePolicy.isAllowedApkUrl(r, available.apkUrl)) { _state.value = UpdateState.Failed("rejected"); return }
        _state.value = UpdateState.Downloading(m, 0f)
        val target = File(dir, "app-pesca-${m.versionCode}.apk")
        val ok = withContext(Dispatchers.IO) {
            dir.listFiles()?.forEach { it.delete() }
            runCatching {
                http.prepareGet(available.apkUrl).execute { resp ->
                    if (!resp.status.isSuccess()) return@execute false
                    val total = m.sizeBytes.takeIf { it > 0 }
                    resp.bodyAsChannel().toInputStream().use { input ->
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (done > MAX_BYTES) return@execute false
                                _state.value = UpdateState.Downloading(m, total?.let { (done.toFloat() / it).coerceIn(0f, 1f) })
                            }
                        }
                    }
                    (m.sizeBytes <= 0 || target.length() == m.sizeBytes) && target.inputStream().use { Sha256.matches(it, m.sha256) }
                }
            }.getOrDefault(false)
        }
        if (!ok) { target.delete(); _state.value = UpdateState.Failed("download"); return }
        _state.value = UpdateState.ReadyToInstall(target)
    }

    /** Abre el instalador de Android. Si falta el permiso, abre Ajustes y queda esperando. */
    fun install(apk: File) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(apk)
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        _state.value = UpdateState.ReadyToInstall(apk)
    }

    private companion object { const val MAX_BYTES = 300L * 1024 * 1024 }
}
