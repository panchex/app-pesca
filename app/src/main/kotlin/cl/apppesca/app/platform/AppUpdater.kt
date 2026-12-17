package cl.apppesca.app.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cl.apppesca.app.BuildConfig
import cl.apppesca.app.data.SettingsStore
import cl.apppesca.core.config.AppConfig
import cl.apppesca.core.update.UpdateChannel
import cl.apppesca.core.update.GithubRepo
import cl.apppesca.core.update.HttpsBase
import cl.apppesca.core.update.Sha256
import cl.apppesca.core.update.UpdateDecision
import cl.apppesca.core.update.UpdateManifest
import cl.apppesca.core.update.UpdateChecker
import cl.apppesca.core.update.UpdateOrigin
import cl.apppesca.core.update.UpdateOrigins
import cl.apppesca.core.update.UpdatePolicy
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    /** [launched]: ya se abrió el instalador de Android una vez para este archivo. */
    data class ReadyToInstall(val apk: File, val launched: Boolean) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/**
 * Autoactualización desde el servidor propio, con GitHub Releases de respaldo (ver core/update). Solo en builds release: el APK debug
 * usa otro applicationId y otra llave, así que no puede instalarse encima del release.
 * Al encontrar una versión nueva la descarga sola y abre el instalador de Android apenas termina.
 * Android siempre pide confirmar la instalación (un toque en Instalar); no hay instalación silenciosa.
 */
class AppUpdater(
    private val context: Context,
    private val http: HttpClient,
    private val config: AppConfig.Updates,
    private val settings: SettingsStore,
) {
    val repo: GithubRepo? = GithubRepo.parse(config.repo.ifBlank { BuildConfig.UPDATE_REPO })

    /** Primero el servidor propio (UPDATE_BASE_URL de la compilación), después GitHub Releases de respaldo. */
    val origins: List<UpdateOrigin> = UpdateOrigins.of(BuildConfig.UPDATE_BASE_URL, repo, BuildConfig.UPDATE_CHANNEL)
    /** ¿Esta compilación busca versiones en el servidor propio? (sin eso, volver privado el repo la deja sin actualizar) */
    val usesServer: Boolean get() = UpdateOrigins.hasServer(origins)
    /** Dominio del servidor de actualizaciones (para mostrarlo en Ajustes), o null si no hay. */
    val serverHost: String? get() = if (usesServer) HttpsBase.host(BuildConfig.UPDATE_BASE_URL) else null
    val enabled: Boolean get() = config.enabled && BuildConfig.UPDATES_ENABLED && origins.isNotEmpty()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val dir get() = File(context.cacheDir, "updates").apply { mkdirs() }

    /** La descarga corre aquí y no en la pantalla: sigue aunque se gire el teléfono o se cierre el diálogo. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Hay una descarga o instalación en curso: no se vuelve a revisar encima. */
    private val busy: Boolean get() = _state.value.let {
        it is UpdateState.Checking || it is UpdateState.Downloading || it is UpdateState.ReadyToInstall || it is UpdateState.NeedsPermission
    }

    /** Al abrir la app: revisa solo si pasó el intervalo desde la última revisión. */
    suspend fun checkIfDue() {
        if (!enabled || busy) return
        val last = settings.lastUpdateCheck.first()
        // La versión de prueba revisa cada vez que se abre: así llegan las correcciones al tiro.
        val hours = if (BuildConfig.UPDATE_CHANNEL == UpdateChannel.DEBUG) 0 else config.checkIntervalHours
        if (UpdatePolicy.isCheckDue(last, System.currentTimeMillis(), hours)) check()
    }

    suspend fun check() {
        if (!enabled) { _state.value = UpdateState.Failed("off"); return }
        if (busy) return
        _state.value = UpdateState.Checking
        val decision = UpdateChecker(http, OnlineMap.userAgent).check(origins, BuildConfig.APPLICATION_ID, BuildConfig.VERSION_CODE.toLong())
        settings.setLastUpdateCheck(System.currentTimeMillis())
        // Ningún origen respondió: la app sigue igual y se reintenta en la próxima apertura.
        if (decision == null) { _state.value = UpdateState.Failed("network"); return }
        _state.value = when (val d: UpdateDecision = decision) {
            is UpdateDecision.Available -> UpdateState.Available(d.manifest, d.apkUrl)
            is UpdateDecision.UpToDate -> UpdateState.UpToDate
            is UpdateDecision.Rejected -> UpdateState.Failed("rejected")
        }
        // Versión nueva: se baja sola, sin preguntar. Al terminar se abre el instalador.
        (_state.value as? UpdateState.Available)?.let { startDownload(it) }
    }

    fun startDownload(available: UpdateState.Available) {
        _state.value = UpdateState.Downloading(available.manifest, 0f)
        scope.launch { download(available) }
    }

    fun dismiss() { _state.value = UpdateState.Idle }

    suspend fun download(available: UpdateState.Available) {
        val m = available.manifest
        if (origins.none { it.isAllowedApkUrl(available.apkUrl) }) { _state.value = UpdateState.Failed("rejected"); return }
        _state.value = UpdateState.Downloading(m, 0f)
        val target = File(dir, "app-pesca-${m.versionCode}.apk")
        // Ya se había bajado (por ejemplo, se canceló el instalador): no se baja de nuevo.
        val cached = withContext(Dispatchers.IO) {
            target.exists() && (m.sizeBytes <= 0 || target.length() == m.sizeBytes) &&
                runCatching { target.inputStream().use { Sha256.matches(it, m.sha256) } }.getOrDefault(false)
        }
        if (cached) { _state.value = UpdateState.ReadyToInstall(target, launched = false); return }
        val ok = withContext(Dispatchers.IO) {
            dir.listFiles()?.forEach { it.delete() }
            runCatching {
                http.prepareGet(available.apkUrl) { header("User-Agent", OnlineMap.userAgent) }.execute { resp ->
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
        _state.value = UpdateState.ReadyToInstall(target, launched = false)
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
        _state.value = UpdateState.ReadyToInstall(apk, launched = true)
    }

    /** Al volver a la app desde Ajustes con el permiso ya dado, abre el instalador sin otro toque. */
    fun onResume() {
        val s = _state.value
        if (s is UpdateState.NeedsPermission && context.packageManager.canRequestPackageInstalls()) install(s.apk)
    }

    private companion object { const val MAX_BYTES = 300L * 1024 * 1024 }
}
