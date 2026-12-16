package cl.apppesca.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.ConfirmDeleteDialog
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.FormColumn
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.SaveBar
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.TripsViewModel
import cl.apppesca.core.model.Relation
import cl.apppesca.core.model.Shift
import cl.apppesca.core.model.Trip
import cl.apppesca.core.model.TripCompanion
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
    var expenseFor by remember { mutableStateOf<Trip?>(null) }
    var toDelete by remember { mutableStateOf<Trip?>(null) }

    AppScaffold(
        title = stringResource(R.string.tab_viajes),
        onBack = { nav.navigateUp() },
        fab = {
            if (spots.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { nav.navigate("viaje-nuevo") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.viajes_nuevo)) },
            )
        },
    ) { pad ->
        when {
            spots.isEmpty() -> EmptyState(Icons.Filled.DirectionsBoat, stringResource(R.string.viajes_sin_spots), Modifier.padding(pad)) {
                Button(onClick = { nav.navigate("spot-editar") }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.spots_nuevo)) }
            }
            trips.isEmpty() -> EmptyState(Icons.Filled.DirectionsBoat, stringResource(R.string.viajes_vacio), Modifier.padding(pad))
            else -> LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                items(trips, key = { it.id }) { t ->
                    TripCard(vm, t, spots.firstOrNull { it.id == t.spotId }?.name ?: "–", onExpense = { expenseFor = t }, onDelete = { toDelete = t })
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }
    expenseFor?.let { t -> ExpenseDialog(vm, t) { expenseFor = null } }
    toDelete?.let { t ->
        ConfirmDeleteDialog(
            stringResource(R.string.viajes_borrar_titulo), vm.time.formatDateTime(t.departure),
            onConfirm = { vm.delete(t); toDelete = null },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun TripCard(vm: TripsViewModel, t: Trip, spotName: String, onExpense: () -> Unit, onDelete: () -> Unit) {
    SectionCard(spotName) {
        LabelValue(stringResource(R.string.viajes_salida), vm.time.formatDateTime(t.departure))
        t.meetTime?.let { m ->
            LabelValue(stringResource(R.string.viajes_encuentro), listOfNotNull(vm.time.formatTime(m), t.meetPlace).joinToString(" · "))
        } ?: t.meetPlace?.let { LabelValue(stringResource(R.string.viajes_encuentro), it) }
        if (t.targetSpeciesIds.isNotEmpty()) LabelValue(
            stringResource(R.string.viajes_objetivo),
            t.targetSpeciesIds.joinToString { id -> vm.species?.get(id)?.commonName ?: id },
        )
        t.shift?.let { LabelValue(stringResource(R.string.viajes_turno), shiftLabel(it)) }
        if (t.companions.isNotEmpty()) LabelValue(stringResource(R.string.viajes_acompanantes), t.companions.joinToString { it.nickname })
        t.expenses.forEach { e -> LabelValue(e.note.ifBlank { "–" }, "$${e.amountClp}") }
        if (t.expenses.isNotEmpty()) LabelValue(stringResource(R.string.viajes_total), "$${vm.total(t)}")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onExpense, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null); Text(" " + stringResource(R.string.viajes_agregar_gasto))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar)) }
        }
    }
}

@Composable
private fun ExpenseDialog(vm: TripsViewModel, t: Trip, close: () -> Unit) {
    val error by vm.error.collectAsStateWithLifecycle()
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.viajes_agregar_gasto)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(amount, { amount = it }, stringResource(R.string.viajes_monto), keyboard = KeyboardType.Number)
                TextInput(note, { note = it }, stringResource(R.string.viajes_nota))
                error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = { vm.addExpense(t, amount.replace(".", "").toDoubleOrNull() ?: Double.NaN, note, close) }) { Text(stringResource(R.string.guardar)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancelar)) } },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TripEditScreen(nav: NavController) {
    val vm = appViewModel { TripsViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.viajes_guardado)
    var spotId by remember { mutableStateOf<String?>(null) }
    var date by remember { mutableStateOf(LocalDate.now(vm.time.zone).plusDays(1)) }
    var hour by remember { mutableStateOf(LocalTime.of(6, 0)) }
    var shift by remember { mutableStateOf<Shift?>(null) }
    val targets = remember { mutableStateListOf<String>() }
    var meetOn by remember { mutableStateOf(false) }
    var meetHour by remember { mutableStateOf(LocalTime.of(5, 30)) }
    var meetPlace by remember { mutableStateOf("") }
    var nick by remember { mutableStateOf("") }
    var minor by remember { mutableStateOf(false) }
    val companions = remember { mutableStateListOf<TripCompanion>() }
    val departure = ZonedDateTime.of(date, hour, vm.time.zone).toInstant().toEpochMilli()
    LaunchedEffect(spots) { if (spotId == null) spotId = spots.firstOrNull()?.id }

    fun save() {
        val sid = spotId ?: return
        // El encuentro es antes de la salida: si la hora de encuentro es mayor, es del día anterior.
        val meet = if (meetOn) ZonedDateTime.of(date, meetHour, vm.time.zone).let { if (meetHour > hour) it.minusDays(1) else it }.toInstant().toEpochMilli() else null
        vm.save(sid, departure, shift ?: vm.suggestShift(departure), companions.toList(), targets.toList(), meet, meetPlace) {
            message(savedText); nav.popBackStack()
        }
    }

    AppScaffold(
        title = stringResource(R.string.viajes_nuevo),
        onBack = { nav.navigateUp() },
        bottomBar = { SaveBar(stringResource(R.string.viajes_guardar), enabled = spotId != null, onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId, allowNone = false) { spotId = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DateField(date, stringResource(R.string.viajes_fecha), Modifier.weight(1.4f)) { date = it }
                TimeField(hour, stringResource(R.string.viajes_salida), Modifier.weight(1f)) { hour = it }
            }

            // Pez objetivo: las especies probables para la latitud del spot, más las ya elegidas.
            Text(stringResource(R.string.viajes_objetivo), style = MaterialTheme.typography.titleSmall)
            val spot = spots.firstOrNull { it.id == spotId }
            val catalog = vm.species
            val options = (targets.toList() + catalog?.forLatitude(spot?.lat, spot?.waterType)?.first.orEmpty().take(10).map { it.id }).distinct()
            if (options.isEmpty()) InfoNote(stringResource(R.string.viajes_objetivo_vacio))
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { id ->
                    FilterChip(
                        selected = id in targets,
                        onClick = { if (id in targets) targets -= id else targets += id },
                        label = { Text(catalog?.get(id)?.commonName ?: id) },
                    )
                }
            }

            // Punto de encuentro: va en el aviso del viaje.
            Text(stringResource(R.string.viajes_encuentro), style = MaterialTheme.typography.titleSmall)
            FilterChip(selected = meetOn, onClick = { meetOn = !meetOn }, label = { Text(stringResource(R.string.viajes_encuentro_hora_activar)) })
            if (meetOn) TimeField(meetHour, stringResource(R.string.viajes_encuentro_hora)) { meetHour = it }
            TextInput(meetPlace, { meetPlace = it }, stringResource(R.string.viajes_encuentro_lugar))
            Text(stringResource(R.string.viajes_turno), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Shift.entries.forEach { s -> FilterChip(selected = (shift ?: vm.suggestShift(departure)) == s, onClick = { shift = s }, label = { Text(shiftLabel(s)) }) }
            }
            Text(stringResource(R.string.viajes_acompanantes), style = MaterialTheme.typography.titleSmall)
            InfoNote(stringResource(R.string.viajes_acompanantes_aviso))
            if (companions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                companions.toList().forEach { c ->
                    InputChip(
                        selected = false,
                        onClick = { companions -= c },
                        label = { Text("${c.nickname} · ${stringResource(if (c.relation == Relation.MENOR) R.string.relacion_menor else R.string.relacion_adulto)}") },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.borrar)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextInput(nick, { nick = it }, stringResource(R.string.viajes_apodo), Modifier.weight(1f))
                FilterChip(selected = minor, onClick = { minor = !minor }, label = { Text(stringResource(R.string.relacion_menor)) })
                IconButton(onClick = { vm.companion(nick, if (minor) Relation.MENOR else Relation.ADULTO)?.let { companions += it; nick = ""; minor = false } }) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = stringResource(R.string.viajes_agregar_acompanante))
                }
            }
            error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
            InfoNote(stringResource(R.string.viajes_recordatorio_aviso))
        }
    }
}
