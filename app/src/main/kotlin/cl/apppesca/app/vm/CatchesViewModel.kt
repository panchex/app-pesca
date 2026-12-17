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
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.PhotoMeta
import cl.apppesca.core.model.PhotoOwner
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.share.ShareCards
import cl.apppesca.core.spots.ValidationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** [lat]/[lon]: GPS de la foto original, solo para proponer el spot (no se guarda). */
data class PendingPhoto(val fileName: String, val takenAt: Long?, val lat: Double? = null, val lon: Double? = null)

class CatchesViewModel(private val c: AppContainer) : ViewModel() {
    val catches: StateFlow<List<Catch>> = c.repo.catches.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val spots: StateFlow<List<Spot>> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val lures: StateFlow<List<Lure>> = c.repo.lures.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val species get() = c.species.current
    val time = c.time
    val photo = MutableStateFlow<PendingPhoto?>(null)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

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
        setPhoto(p?.let { PendingPhoto(it.fileName, it.takenAt, it.lat, it.lon) })
    }

    fun importCameraFile(path: String) = viewModelScope.launch {
        val p = withContext(Dispatchers.IO) { runCatching { c.photos.importFile(File(path)) }.getOrNull() }
        setPhoto(p?.let { PendingPhoto(it.fileName, it.takenAt ?: c.now(), it.lat, it.lon) })
    }

    /** Cambia la foto pendiente y borra el archivo de la anterior, que ya no se usará. */
    private fun setPhoto(p: PendingPhoto?) {
        val old = photo.value
        if (p == null) return
        photo.value = p
        if (old != null && old.fileName != p.fileName) c.photos.delete(old.fileName)
    }

    /** Descarta la foto pendiente (la captura no se guardó) y borra su archivo. */
    fun discardPhoto() {
        photo.value?.let { c.photos.delete(it.fileName) }
        photo.value = null
    }

    override fun onCleared() {
        // Foto tomada pero nunca guardada: su archivo no queda suelto.
        photo.value?.let { c.photos.delete(it.fileName) }
        photo.value = null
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
            // Primero se arma todo; después se escribe de una vez (foto, captura y perfil) en una
            // transacción que no se corta aunque cierres la pantalla.
            val pending = photo.value
            val meta = pending?.let { PhotoMeta(c.newId(), PhotoOwner.CATCH, id, it.fileName, takenAt = it.takenAt, createdAt = now) }
            val k = CatchRules.create(input.copy(lat = fix?.lat ?: input.lat, lon = fix?.lon ?: input.lon, environment = env, photoId = meta?.id), id, now)
            withContext(NonCancellable) {
                val prof = c.repo.getProfile()
                c.repo.saveCatchTogether(meta, k, prof.copy(lastUsed = CatchRules.lastUsedAfter(prof.lastUsed, k)))
            }
            photo.value = null
            done(id)
        } catch (e: ValidationException) {
            error.value = e.messageKey
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AppPesca", "No se pudo guardar la captura", e)
            error.value = "capturas_error_guardar"
        } finally {
            busy.value = false
        }
    }

    /** Borra la captura y su foto juntas; el archivo se borra solo después de que la base confirmó. */
    fun delete(k: Catch, done: () -> Unit) = viewModelScope.launch {
        withContext(NonCancellable) {
            val file = k.photoId?.let { c.repo.photo(it) }?.fileName
            c.repo.deleteCatchTogether(k.id, k.photoId)
            file?.let { withContext(Dispatchers.IO) { c.photos.delete(it) } }
        }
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
        withContext(NonCancellable) { c.repo.gearBatch(update, remove + id) }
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
