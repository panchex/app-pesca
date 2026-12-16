package cl.apppesca.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.app.platform.Background
import cl.apppesca.core.model.Relation
import cl.apppesca.core.model.Shift
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.Trip
import cl.apppesca.core.model.TripCompanion
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.trips.TripRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TripsViewModel(private val c: AppContainer) : ViewModel() {
    val trips: StateFlow<List<Trip>> = c.repo.trips.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val spots: StateFlow<List<Spot>> = c.repo.spots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val time = c.time
    val error = MutableStateFlow<String?>(null)

    fun suggestShift(departure: Long): Shift = c.tripPlanner.suggestShift(departure)

    fun companion(nickname: String, relation: Relation): TripCompanion? = try {
        TripRules.companion(c.newId(), nickname, relation).also { error.value = null }
    } catch (e: ValidationException) { error.value = e.messageKey; null }

    val species get() = c.species.current

    fun save(
        spotId: String, departure: Long, shift: Shift?, companions: List<TripCompanion>,
        targets: List<String>, meetTime: Long?, meetPlace: String?, done: () -> Unit,
    ) = viewModelScope.launch {
        val spot = c.repo.getSpot(spotId) ?: return@launch
        val meet = try { TripRules.meeting(departure, meetTime, meetPlace).also { error.value = null } }
        catch (e: ValidationException) { error.value = e.messageKey; return@launch }
        val t = Trip(
            c.newId(), spotId, departure, shift, companions, createdAt = c.now(),
            targetSpeciesIds = targets, meetTime = meet.first, meetPlace = meet.second,
        )
        c.repo.saveTrip(t)
        Background.scheduleTrip(c, t, spot)
        done()
    }

    fun addExpense(t: Trip, amount: Double, note: String, onDone: () -> Unit = {}) = viewModelScope.launch {
        try { c.repo.saveTrip(TripRules.addExpense(t, c.newId(), amount, note)); error.value = null; onDone() }
        catch (e: ValidationException) { error.value = e.messageKey }
    }

    fun total(t: Trip) = TripRules.total(t)

    fun delete(t: Trip) = viewModelScope.launch { Background.cancelTrip(c, t.id); c.repo.deleteTrip(t.id) }
}
