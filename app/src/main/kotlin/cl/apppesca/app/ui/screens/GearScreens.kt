package cl.apppesca.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.CatchesViewModel
import cl.apppesca.core.gear.GearInput
import cl.apppesca.core.gear.GearRules
import cl.apppesca.core.gear.GearStats
import cl.apppesca.core.gear.LureTypes
import cl.apppesca.core.model.GearKind
import cl.apppesca.core.model.Lure
import kotlinx.coroutines.launch

@Composable
fun gearKindLabel(k: GearKind, plural: Boolean = false) = stringResource(
    when (k) {
        GearKind.CONJUNTO -> if (plural) R.string.gear_conjuntos else R.string.gear_conjunto
        GearKind.CANA -> if (plural) R.string.gear_canas else R.string.capturas_cana
        GearKind.CARRETE -> if (plural) R.string.gear_carretes else R.string.capturas_carrete
        GearKind.LINEA -> if (plural) R.string.gear_lineas else R.string.gear_linea
        GearKind.SENUELO -> if (plural) R.string.gear_senuelos else R.string.capturas_senuelo
    },
)

/** Una línea con lo que distingue a la pieza. */
@Composable
fun gearSummary(l: Lure, all: List<Lure>): String {
    val byId = all.associateBy { it.id }
    return when (l.kind) {
        GearKind.SENUELO -> listOfNotNull(
            listOfNotNull(l.type, l.subtype).joinToString(" · ").ifEmpty { null },
            l.color, l.weightG?.let { "${fmt(it, 0)} g" }, l.quantity?.let { "x$it" },
        )
        GearKind.CONJUNTO -> {
            val fav = if (l.favorite) stringResource(R.string.gear_favorito_corto) else null
            val types = l.fishingTypes.map { fishingLabel(it) }
            listOfNotNull(
                fav, types.joinToString(", ").ifEmpty { null },
                l.rodId?.let { byId[it]?.name }, l.reelId?.let { byId[it]?.name }, l.lineId?.let { byId[it]?.name }, l.lureId?.let { byId[it]?.name },
            )
        }
        else -> listOfNotNull(l.brand, l.spec)
    }.joinToString(" · ")
}

/** Equipo (RF-5): conjuntos (caña + carrete), cañas, carretes, líneas y señuelos. */
@Composable
fun GearScreen(nav: NavController) {
    val vm = appViewModel { CatchesViewModel(it) }
    val all by vm.lures.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(GearKind.CONJUNTO) }
    var editing by remember { mutableStateOf<Pair<GearKind, Lure?>?>(null) }
    var stats by remember { mutableStateOf<GearStats?>(null) }
    var toDelete by remember { mutableStateOf<Lure?>(null) }
    val items = GearRules.ofKind(all, tab)
    val canSet = GearRules.ofKind(all, GearKind.CANA).isNotEmpty() && GearRules.ofKind(all, GearKind.CARRETE).isNotEmpty()

    AppScaffold(
        title = stringResource(R.string.mas_equipo),
        onBack = { nav.navigateUp() },
        fab = {
            if (tab != GearKind.CONJUNTO || canSet) ExtendedFloatingActionButton(
                onClick = { editing = tab to null },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.gear_agregar_tipo, gearKindLabel(tab).lowercase())) },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(GearKind.CONJUNTO, GearKind.CANA, GearKind.CARRETE, GearKind.LINEA, GearKind.SENUELO).forEach { k ->
                    val n = all.count { it.kind == k }
                    FilterChip(selected = tab == k, onClick = { tab = k }, label = { Text(gearKindLabel(k, plural = true) + if (n > 0) " ($n)" else "") })
                }
            }
            when {
                items.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { l ->
                        ListItem(
                            headlineContent = { Text(l.name) },
                            supportingContent = gearSummary(l, all).takeIf { it.isNotEmpty() }?.let { t -> { Text(t) } },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.clickable { scope.launch { stats = vm.gearStats(l) } },
                        )
                        HorizontalDivider()
                    }
                    item { Spacer(Modifier.height(88.dp)) }
                }
                tab == GearKind.CONJUNTO && !canSet -> EmptyState(Icons.Filled.Backpack, stringResource(R.string.gear_conjunto_falta))
                else -> EmptyState(Icons.Filled.Backpack, stringResource(R.string.gear_vacio_tipo, gearKindLabel(tab, plural = true).lowercase()))
            }
        }
    }

    editing?.let { (kind, existing) -> GearDialog(vm, kind, existing, all) { editing = null } }
    stats?.let { s ->
        AlertDialog(
            onDismissRequest = { stats = null },
            title = { Text(s.item.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    gearSummary(s.item, all).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(stringResource(R.string.gear_stats, s.catches.size, s.spotIds.size))
                    s.catches.take(10).forEach { k -> Text(vm.time.formatDateTime(k.time), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { editing = s.item.kind to s.item; stats = null }) { Text(stringResource(R.string.editar)) }
                    TextButton(onClick = { stats = null }) { Text(stringResource(R.string.aceptar)) }
                }
            },
            // Borrar va en el detalle (con confirmación), no en la fila, para no tocarlo por error.
            dismissButton = {
                TextButton(onClick = { toDelete = s.item; stats = null }) { Text(stringResource(R.string.borrar), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    toDelete?.let { l ->
        ConfirmDeleteDialog(
            stringResource(R.string.gear_borrar_titulo), l.name,
            onConfirm = { vm.deleteLure(l.id); toDelete = null },
            onDismiss = { toDelete = null },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GearDialog(vm: CatchesViewModel, kind: GearKind, existing: Lure?, all: List<Lure>, close: () -> Unit) {
    val error by vm.error.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.gear_guardado)
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type.orEmpty()) }
    var subtype by remember { mutableStateOf(existing?.subtype.orEmpty()) }
    var color by remember { mutableStateOf(existing?.color.orEmpty()) }
    var weight by remember { mutableStateOf(existing?.weightG?.let { fmt(it, 0) }.orEmpty()) }
    var qty by remember { mutableStateOf(existing?.quantity?.toString().orEmpty()) }
    var brand by remember { mutableStateOf(existing?.brand.orEmpty()) }
    var spec by remember { mutableStateOf(existing?.spec.orEmpty()) }
    var rodId by remember { mutableStateOf(existing?.rodId) }
    var reelId by remember { mutableStateOf(existing?.reelId) }
    var lineId by remember { mutableStateOf(existing?.lineId) }
    var lureId by remember { mutableStateOf(existing?.lureId) }
    var favorite by remember { mutableStateOf(existing?.favorite ?: false) }
    var fishingTypes by remember { mutableStateOf(existing?.fishingTypes.orEmpty()) }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(if (existing == null) R.string.gear_agregar_tipo else R.string.gear_editar_tipo, gearKindLabel(kind).lowercase())) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                when (kind) {
                    GearKind.CONJUNTO -> {
                        Picker(stringResource(R.string.capturas_cana), GearRules.ofKind(all, GearKind.CANA).map { it.id to it.name }, rodId, allowNone = false) { rodId = it }
                        Picker(stringResource(R.string.capturas_carrete), GearRules.ofKind(all, GearKind.CARRETE).map { it.id to it.name }, reelId, allowNone = false) { reelId = it }
                        Picker(stringResource(R.string.gear_linea_opcional), GearRules.ofKind(all, GearKind.LINEA).map { it.id to it.name }, lineId) { lineId = it }
                        Picker(stringResource(R.string.gear_senuelo_opcional), GearRules.ofKind(all, GearKind.SENUELO).map { it.id to it.name }, lureId) { lureId = it }
                        TextInput(name, { name = it }, stringResource(R.string.gear_nombre_opcional))
                        // Equipo favorito: se propone solo al registrar una captura en un spot de ese tipo de pesca.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.gear_favorito), Modifier.weight(1f))
                            androidx.compose.material3.Switch(checked = favorite, onCheckedChange = { favorite = it })
                        }
                        if (favorite) {
                            Text(stringResource(R.string.gear_favorito_ayuda), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                cl.apppesca.core.model.FishingType.entries.forEach { f ->
                                    androidx.compose.material3.FilterChip(
                                        selected = f in fishingTypes,
                                        onClick = { fishingTypes = if (f in fishingTypes) fishingTypes - f else fishingTypes + f },
                                        label = { Text(fishingLabel(f)) },
                                    )
                                }
                            }
                        }
                    }
                    GearKind.SENUELO -> {
                        TextInput(name, { name = it }, stringResource(R.string.gear_nombre))
                        ComboInput(type, { type = it; if (subtype !in LureTypes.subtypes(it)) subtype = "" }, stringResource(R.string.gear_tipo), LureTypes.all.map { it.first })
                        ComboInput(subtype, { subtype = it }, stringResource(R.string.gear_subtipo), LureTypes.subtypes(type))
                        TextInput(color, { color = it }, stringResource(R.string.gear_color))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextInput(weight, { weight = it }, stringResource(R.string.gear_peso), Modifier.weight(1f), KeyboardType.Decimal)
                            TextInput(qty, { qty = it }, stringResource(R.string.gear_cantidad), Modifier.weight(1f), KeyboardType.Number)
                        }
                    }
                    else -> {
                        TextInput(name, { name = it }, stringResource(R.string.gear_nombre))
                        TextInput(brand, { brand = it }, stringResource(R.string.gear_marca))
                        TextInput(
                            spec, { spec = it },
                            stringResource(
                                when (kind) {
                                    GearKind.CANA -> R.string.gear_detalle_cana
                                    GearKind.CARRETE -> R.string.gear_detalle_carrete
                                    else -> R.string.gear_detalle_linea
                                },
                            ),
                        )
                    }
                }
                error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.saveGear(
                    GearInput(
                        kind, name, type, subtype, color, weight.replace(',', '.').toDoubleOrNull(), qty.toIntOrNull(),
                        brand, spec, rodId, reelId, lineId,
                        lureId = lureId, favorite = favorite, fishingTypes = fishingTypes,
                    ),
                    existing,
                ) { close(); message(savedText) }
            }) { Text(stringResource(R.string.guardar)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancelar)) } },
    )
}
