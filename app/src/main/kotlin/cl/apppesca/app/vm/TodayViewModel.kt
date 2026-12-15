package cl.apppesca.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.core.geo.Geo
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Spot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Pantalla Hoy: qué spot mostrar y las últimas capturas. Todo local. */
class TodayViewModel(private val c: AppContainer) : ViewModel() {
    val spots: StateFlow<List<Spot>?> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val recent: StateFlow<List<Catch>> = c.repo.catches.map { l -> l.sortedByDescending { it.time }.take(3) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val time = c.time

    /** El spot más cercano si hay permiso de ubicación; si no, el de la última captura; si no, el primero. */
    suspend fun defaultSpot(): String? {
        val all = c.repo.spots.first()
        if (all.isEmpty()) return null
        if (c.location.hasPermission()) {
            c.location.current()?.let { f ->
                all.minByOrNull { Geo.distanceKm(f.lat, f.lon, it.lat, it.lon) }?.let { return it.id }
            }
        }
        val last = c.repo.catches.first().filter { it.spotId != null }.maxByOrNull { it.time }?.spotId
        return all.firstOrNull { it.id == last }?.id ?: all.first().id
    }
}
