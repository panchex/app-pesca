package cl.apppesca.app.vm

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.app.platform.Background
import cl.apppesca.core.backup.BackupCodec
import cl.apppesca.core.backup.ImportMode
import cl.apppesca.core.license.Licenses
import cl.apppesca.core.maps.MapPack
import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.LicenseDuration
import cl.apppesca.core.model.LicenseType
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TidePhaseFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class AlertsViewModel(private val c: AppContainer) : ViewModel() {
    val alerts: StateFlow<List<Alert>> = c.repo.alerts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val spots: StateFlow<List<Spot>> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun add(spotId: String, maxWind: Double?, phases: List<TidePhaseFilter>, from: Int, to: Int) = viewModelScope.launch {
        c.repo.saveAlert(Alert(c.newId(), spotId, true, maxWind, phases, from.coerceIn(0, 23), to.coerceIn(1, 24), c.now()))
        runCatching { Background.planAlerts(c) }
    }
    fun toggle(a: Alert) = viewModelScope.launch { c.repo.saveAlert(a.copy(enabled = !a.enabled)); runCatching { Background.planAlerts(c) } }
    fun delete(a: Alert) = viewModelScope.launch {
        for (i in 0 until 3) c.notifier.cancel("alert:${a.id}:$i")
        c.repo.deleteAlert(a.id)
    }
}

class ProfileViewModel(private val c: AppContainer) : ViewModel() {
    val profile: StateFlow<Profile> = c.repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Profile())
    val time = c.time

    fun status(p: Profile) = Licenses.status(p, c.time.localDate(c.now()))

    fun save(type: LicenseType?, duration: LicenseDuration?, purchase: String?, remindDays: Int, exempt: Boolean) = viewModelScope.launch {
        val pd = purchase?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val exp = if (pd != null && duration != null) Licenses.computeExpiry(pd, duration).toString() else null
        val p = c.repo.getProfile().copy(
            licenseType = type, licenseDuration = duration, purchaseDate = pd?.toString(), expiresOn = exp,
            remindDaysBefore = remindDays.coerceIn(0, 60), exempt = exempt,
        )
        c.repo.saveProfile(p)
        Background.scheduleLicense(c, p)
    }
}

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val message = MutableStateFlow<String?>(null)
    val progress = MutableStateFlow<Map<String, Float?>>(emptyMap())
    val packsFile = c.bundled.mapPacks
    val downloaded = MutableStateFlow(packsFile?.packs?.filter { c.mapPacks.isDownloaded(it) }?.map { it.id }?.toSet().orEmpty())

    fun setTheme(v: String) = viewModelScope.launch { c.settings.setTheme(v) }
    fun setOnlineMap(v: Boolean) = viewModelScope.launch { c.settings.setOnlineMap(v) }
    fun setMapsBaseUrl(v: String) = viewModelScope.launch { c.settings.setMapsBaseUrl(v) }
    fun setActive(id: String?) = viewModelScope.launch { c.settings.setActivePack(id) }

    /** Exportar todo a un .zip elegido por el usuario (RF-11.1). */
    fun export(uri: Uri, ok: String, fail: String) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val data = c.repo.snapshot(c.now())
                c.app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    BackupCodec.writeZip(data, out) { name -> c.photos.file(name).takeIf { it.exists() }?.inputStream() }
                } ?: error("sin acceso")
            }
            ok
        } catch (e: Exception) { "$fail: ${e.message}" }
    }

    fun import(uri: Uri, mode: ImportMode, ok: String, fail: String) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val data = c.app.contentResolver.openInputStream(uri)?.use { input ->
                    BackupCodec.readZip(input) { name, s -> c.photos.file(name).outputStream().use { s.copyTo(it) } }
                } ?: error("sin acceso")
                c.repo.restore(data, mode, c.now())
            }
            ok
        } catch (e: Exception) { "$fail: ${e.message}" }
    }

    fun download(pack: MapPack, baseUrl: String, noUrl: String) = viewModelScope.launch {
        val url = packsFile?.downloadUrl(pack, baseUrl.ifBlank { null })
        if (url == null) { message.value = noUrl; return@launch }
        progress.value = progress.value + (pack.id to 0f)
        try {
            withContext(Dispatchers.IO) { c.mapPacks.download(pack, url) { p -> progress.value = progress.value + (pack.id to p) } }
            downloaded.value = downloaded.value + pack.id
        } catch (e: Exception) {
            message.value = e.message
        } finally {
            progress.value = progress.value - pack.id
        }
    }

    fun deletePack(pack: MapPack) {
        c.mapPacks.delete(pack); downloaded.value = downloaded.value - pack.id
    }
}
