package cl.apppesca.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.SpotInput
import cl.apppesca.core.spots.SpotRules
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.spots.WaterBodies
import cl.apppesca.core.spots.WaterBodySuggestion
import cl.apppesca.core.tides.TideOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SpotsViewModel(private val c: AppContainer) : ViewModel() {
    val spots: StateFlow<List<Spot>> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Capturas por spot (para el mapa). */
    val catchCounts: StateFlow<Map<String, Int>> = c.repo.catches.map { l -> l.mapNotNull { it.spotId }.groupingBy { it }.eachCount() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val error = MutableStateFlow<String?>(null)
    val waterBodiesLabel: String? = c.bundled.waterBodies.first?.label

    suspend fun load(id: String): Spot? = c.repo.getSpot(id)

    suspend fun currentLocation() = c.location.current()
    fun hasLocationPermission() = c.location.hasPermission()

    fun suggestions(q: String, type: WaterType, region: String?): List<WaterBodySuggestion> =
        WaterBodies.suggest(q, type, region, c.bundled.waterBodies.second)

    /** Guarda y devuelve el id, o null si la validación falló (error queda con la clave de mensaje). */
    fun save(existing: Spot?, input: SpotInput, manualOffset: TideOffset?, done: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val now = c.now()
                val s = if (existing == null) SpotRules.create(input, c.newId(), now) else SpotRules.update(existing, input, now)
                val withOffset = s.copy(tideManualOffset = manualOffset?.takeIf { !it.isIdentity })
                c.repo.saveSpot(withOffset)
                error.value = null
                done(withOffset.id)
            } catch (e: ValidationException) {
                error.value = e.messageKey
            }
        }
    }

    fun delete(id: String, done: () -> Unit) {
        viewModelScope.launch { c.repo.deleteSpot(id); done() }
    }
}
