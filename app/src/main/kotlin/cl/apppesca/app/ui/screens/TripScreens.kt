package cl.apppesca.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.TripsViewModel
import cl.apppesca.core.model.Relation
import cl.apppesca.core.model.Shift
import cl.apppesca.core.model.Trip
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

@Composable
fun shiftLabel(s: Shift) = stringResource(when (s) { Shift.DIA -> R.string.turno_dia; Shift.TARDE -> R.string.turno_tarde; Shift.NOCHE -> R.string.turno_noche })

@Composable
fun TripsScreen(nav: NavController) {
    val vm = appViewModel { TripsViewModel(it) }
    val trips by vm.trips.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tab_viajes), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { nav.navigate("viaje-nuevo") }, enabled = spots.isNotEmpty()) { Text(stringResource(R.string.viajes_nuevo)) }
        }
        if (spots.isEmpty()) Text(stringResource(R.string.viajes_sin_spots), Modifier.padding(16.dp))
        else if (trips.isEmpty()) Text(stringResource(R.string.viajes_vacio), Modifier.padding(16.dp))
        LazyColumn { items(trips, key = { it.id }) { t -> TripCard(vm, t, spots.firstOrNull { it.id == t.spotId }?.name ?: "–") } }
    }
}

@Composable
private fun TripCard(vm: TripsViewModel, t: Trip, spotName: String) {
    val error by vm.error.collectAsStateWithLifecycle()
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    SectionCard("$spotName · ${vm.time.formatDateTime(t.departure)}") {
        t.shift?.let { LabelValue(stringResource(R.string.viajes_turno), shiftLabel(it)) }
        if (t.companions.isNotEmpty()) LabelValue(stringResource(R.string.viajes_acompanantes), t.companions.joinToString { it.nickname })
        t.expenses.forEach { e -> LabelValue(e.note.ifBlank { "–" }, "$${e.amountClp}") }
        LabelValue(stringResource(R.string.viajes_total), "$${vm.total(t)}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(amount, { amount = it }, label = { Text(stringResource(R.string.viajes_monto)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.viajes_nota)) }, modifier = Modifier.weight(1f))
        }
        error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        Row {
            TextButton(onClick = { vm.addExpense(t, amount.replace(".", "").toDoubleOrNull() ?: Double.NaN, note); amount = ""; note = "" }) { Text(stringResource(R.string.viajes_agregar_gasto)) }
            TextButton(onClick = { vm.delete(t) }) { Text(stringResource(R.string.borrar)) }
        }
    }
}

@Composable
fun TripEditScreen(nav: NavController) {
    val vm = appViewModel { TripsViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var spotId by remember { mutableStateOf<String?>(null) }
    var date by remember { mutableStateOf(LocalDate.now(vm.time.zone).plusDays(1).toString()) }
    var hour by remember { mutableStateOf("06:00") }
    var shift by remember { mutableStateOf<Shift?>(null) }
    var nick by remember { mutableStateOf("") }
    var minor by remember { mutableStateOf(false) }
    val companions = remember { mutableStateListOf<cl.apppesca.core.model.TripCompanion>() }
    val departure = runCatching { ZonedDateTime.of(LocalDate.parse(date.trim()), LocalTime.parse(hour.trim()), vm.time.zone).toInstant().toEpochMilli() }.getOrNull()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.viajes_nuevo), style = MaterialTheme.typography.headlineSmall)
        Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text(stringResource(R.string.viajes_fecha)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(hour, { hour = it }, label = { Text(stringResource(R.string.viajes_hora)) }, modifier = Modifier.weight(1f))
        }
        if (departure == null) Text(stringResource(R.string.viajes_fecha_invalida), color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.viajes_turno), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Shift.entries.forEach { s -> FilterChip(selected = (shift ?: departure?.let(vm::suggestShift)) == s, onClick = { shift = s }, label = { Text(shiftLabel(s)) }) }
        }
        Text(stringResource(R.string.viajes_acompanantes), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.viajes_acompanantes_aviso), style = MaterialTheme.typography.bodySmall)
        companions.forEach { c -> Text("${c.nickname} · ${stringResource(if (c.relation == Relation.MENOR) R.string.relacion_menor else R.string.relacion_adulto)}") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(nick, { nick = it }, label = { Text(stringResource(R.string.viajes_apodo)) }, modifier = Modifier.weight(1f))
            FilterChip(selected = minor, onClick = { minor = !minor }, label = { Text(stringResource(R.string.relacion_menor)) })
        }
        OutlinedButton(onClick = { vm.companion(nick, if (minor) Relation.MENOR else Relation.ADULTO)?.let { companions += it; nick = "" } }) {
            Text(stringResource(R.string.viajes_agregar_acompanante))
        }
        error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        Text(stringResource(R.string.viajes_recordatorio_aviso), style = MaterialTheme.typography.bodySmall)
        Button(enabled = spotId != null && departure != null, onClick = {
            vm.save(spotId!!, departure!!, shift ?: vm.suggestShift(departure), companions.toList()) { nav.popBackStack() }
        }) { Text(stringResource(R.string.guardar)) }
    }
}
