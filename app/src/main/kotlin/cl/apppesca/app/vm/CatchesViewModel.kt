package cl.apppesca.app.vm

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.app.platform.ShareRenderer
import cl.apppesca.core.catches.CatchInput
import cl.apppesca.core.catches.CatchRules
import cl.apppesca.core.catches.LureInput
import cl.apppesca.core.catches.LureStats
import cl.apppesca.core.catches.CaptureSignalRules
import cl.apppesca.core.model.CaptureSignals
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.PhotoSource
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.PhotoMeta
import cl.apppesca.core.model.PhotoOwner
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.share.ShareCards
import cl.apppesca.core.spots.ValidationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [lat]/[lon]: GPS de la foto original, solo para proponer el spot (no se guarda).
 * [source]: cámara de la app o galería. [signals]: lectura de satélites en el disparo (solo cámara de la app).
 */
data class PendingPhoto(
    val fileName: String,
    val takenAt: Long?,
    val lat: Double? = null,
    val lon: Double? = null,
    val source: PhotoSource = PhotoSource.GALERIA,
    val signals: CaptureSignals? = null,
)

class CatchesViewModel(private val c: AppContainer) : ViewModel() {
    val catches: StateFlow<List<Catch>> = c.repo.catches.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val spots: StateFlow<List<Spot>> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val lures: StateFlow<List<Lure>> = c.repo.lures.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val species get() = c.species.current
    val time = c.time
    val photo = MutableStateFlow<PendingPhoto?>(null)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    /** La ubicación de la captura recién guardada vino simulada: la pantalla muestra el aviso. */
    val savedWithMock = MutableStateFlow(false)
    val mockNow = c.captureSensors.mockNow

    fun startSensors() = c.captureSensors.acquire()
    fun stopSensors() = c.captureSensors.release()

    suspend fun lastUsed() = c.repo.getProfile().lastUsed

    /** Spot guardado más cercano (a 2 km o menos) de donde estás, solo si ya diste permiso de ubicación. */
    suspend fun nearestSpot(): String? {
        if (!c.location.hasPermission()) return null
        val f = c.location.current() ?: return null
        return c.repo.spots.first()
            .map { it to cl.apppesca.core.geo.Geo.distanceKm(f.lat, f.lon, it.lat, it.lon) }
            .filter { it.second <= 2.0 }
            .minByOrNull { it.second }?.first?.id
    }

    fun hasLocationPermission() = c.location.hasPermission()

    /** Spot propuesto: lugar de la foto, tu ubicación o un viaje en curso. Todo en el teléfono. */
    suspend fun suggestSpot(photo: PendingPhoto?): cl.apppesca.core.spots.SpotSuggestion? {
        val here = if (c.location.hasPermission()) c.location.current()?.let { it.lat to it.lon } else null
        val fromPhoto = photo?.let { p -> p.lat?.let { la -> p.lon?.let { lo -> la to lo } } }
        return cl.apppesca.core.spots.SpotGuesser.suggest(c.repo.spots.first(), c.repo.trips.first(), c.now(), here, fromPhoto)
    }

    fun photoFile(fileName: String) = c.photos.file(fileName)

    fun importPhoto(uri: Uri) = viewModelScope.launch {
        val p = withContext(Dispatchers.IO) { runCatching { c.photos.importUri(uri) }.getOrNull() }
        photo.value = p?.let { PendingPhoto(it.fileName, it.takenAt, it.lat, it.lon, PhotoSource.GALERIA) }
    }

    fun importCameraFile(path: String) = viewModelScope.launch {
        val signals = c.captureSensors.takeCapture(path)
        val p = withContext(Dispatchers.IO) { runCatching { c.photos.importFile(File(path)) }.getOrNull() }
        photo.value = p?.let { PendingPhoto(it.fileName, it.takenAt ?: c.now(), it.lat, it.lon, PhotoSource.CAMARA_APP, signals) }
    }

    /**
     * Guarda la captura: hora de la foto (EXIF) o la elegida, GPS del momento si hay permiso,
     * entorno automático (marea, luna, viento). Sin red el viento queda pendiente.
     */
    fun save(input: CatchInput, done: (String) -> Unit) = viewModelScope.launch {
        busy.value = true
        try {
            val id = c.newId()
            val now = c.now()
            val spot = input.spotId?.let { c.repo.getSpot(it) }
            val fix = if (input.lat == null) c.location.current() else null
            val lat = input.lat ?: fix?.lat ?: spot?.lat
            val lon = input.lon ?: fix?.lon ?: spot?.lon
            val env = if (lat != null && lon != null) {
                withContext(Dispatchers.Default) {
                    c.environment.build(lat, lon, input.time, spot?.waterType ?: WaterType.MAR, spot?.tideManualOffset)
                }
            } else null
            var photoId: String? = null
            photo.value?.let { p ->
                photoId = c.newId()
                c.repo.savePhoto(PhotoMeta(photoId!!, PhotoOwner.CATCH, id, p.fileName, takenAt = p.takenAt, createdAt = now))
            }
            val p = photo.value
            val signals = CaptureSignalRules.combine(
                source = p?.source,
                fromCamera = p?.signals,
                atSave = if (p?.source == PhotoSource.GALERIA) null else c.captureSensors.snapshot(),
                mock = fix?.mock,
                rooted = if (p?.source == PhotoSource.GALERIA) null else c.captureSensors.rooted(),
            )
            val k = CatchRules.create(input.copy(lat = fix?.lat ?: input.lat, lon = fix?.lon ?: input.lon, environment = env, photoId = photoId, signals = signals), id, now)
            savedWithMock.value = signals.mockLocation == true
            c.repo.saveCatch(k)
            val prof = c.repo.getProfile()
            c.repo.saveProfile(prof.copy(lastUsed = CatchRules.lastUsedAfter(prof.lastUsed, k)))
            photo.value = null
            done(id)
        } catch (e: ValidationException) {
            error.value = e.messageKey
        } finally {
            busy.value = false
        }
    }

    fun delete(k: Catch, done: () -> Unit) = viewModelScope.launch {
        k.photoId?.let { pid -> c.repo.photo(pid)?.let { c.photos.delete(it.fileName) }; c.repo.deletePhoto(pid) }
        c.repo.deleteCatch(k.id)
        done()
    }

    suspend fun photoOf(k: Catch): File? = k.photoId?.let { c.repo.photo(it) }?.let { c.photos.file(it.fileName) }

    /** Tarjeta para compartir: imagen nueva sin EXIF, sin lugar ni hora. */
    suspend fun shareFile(k: Catch): File = withContext(Dispatchers.IO) {
        val card = ShareCards.build(k, species, c.time, c.config.share.watermark)
        check(!ShareCards.containsCoordinates(card))
        ShareRenderer.render(c.app, card, photoOf(k))
    }

    // Equipo (RF-5)
    fun saveLure(input: LureInput, existing: Lure?, onDone: () -> Unit = {}) = viewModelScope.launch {
        try {
            c.repo.saveLure(CatchRules.lure(input, existing?.id ?: c.newId(), c.now(), existing)); error.value = null; onDone()
        } catch (e: ValidationException) { error.value = e.messageKey }
    }
    fun deleteLure(id: String) = viewModelScope.launch {
        // Los conjuntos que usaban la pieza: sin la línea, o se borran si era su caña o su carrete.
        val (update, remove) = cl.apppesca.core.gear.GearRules.afterDelete(lures.value.ifEmpty { c.repo.lures.first() }, id)
        update.forEach { c.repo.saveLure(it) }
        remove.forEach { c.repo.deleteLure(it) }
        c.repo.deleteLure(id)
    }

    fun saveGear(input: cl.apppesca.core.gear.GearInput, existing: Lure?, onDone: () -> Unit = {}) = viewModelScope.launch {
        try {
            val all = c.repo.lures.first()
            c.repo.saveLure(cl.apppesca.core.gear.GearRules.create(input, existing?.id ?: c.newId(), c.now(), all, existing))
            error.value = null; onDone()
        } catch (e: ValidationException) { error.value = e.messageKey }
    }

    suspend fun gearStats(l: Lure) = cl.apppesca.core.gear.GearStatsCalc.of(l, catches.first())
    suspend fun lureStats(l: Lure): LureStats = CatchRules.lureStats(l, catches.first())
}
