package cl.apppesca.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.ui.ThemeMode
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.ConfirmDeleteDialog
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.FormColumn
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.SaveBar
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.SectionHeader
import cl.apppesca.app.ui.WarnColor
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.AlertsViewModel
import cl.apppesca.app.vm.CatchesViewModel
import cl.apppesca.app.vm.ProfileViewModel
import cl.apppesca.app.vm.SettingsViewModel
import cl.apppesca.core.attributions.Attributions
import cl.apppesca.core.backup.ImportMode
import cl.apppesca.core.catches.LureInput
import cl.apppesca.core.catches.LureStats
import cl.apppesca.core.license.LicenseStatus
import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.LicenseDuration
import cl.apppesca.core.model.LicenseType
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.TidePhaseFilter
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private data class MoreItem(val route: String, val label: Int, val icon: ImageVector)

@Composable
fun MoreScreen(nav: NavController) {
    val groups = listOf(
        R.string.mas_grupo_pesca to listOf(
            MoreItem("viajes", R.string.tab_viajes, Icons.Filled.DirectionsBoat),
            MoreItem("equipo", R.string.mas_equipo, Icons.Filled.Backpack),
            MoreItem("especies", R.string.mas_especies, Icons.Filled.Phishing),
            MoreItem("normativa", R.string.mas_normativa, Icons.Filled.Gavel),
            MoreItem("alertas", R.string.mas_alertas, Icons.Filled.NotificationsActive),
            MoreItem("perfil", R.string.mas_perfil, Icons.Filled.Badge),
        ),
        R.string.mas_grupo_app to listOf(
            MoreItem("mapas", R.string.mas_mapas, Icons.Filled.Download),
            MoreItem("ajustes", R.string.mas_ajustes, Icons.Filled.Settings),
            MoreItem("avisos", R.string.mas_avisos, Icons.Filled.Warning),
            MoreItem("atribuciones", R.string.mas_atribuciones, Icons.Filled.Info),
        ),
    )
    AppScaffold(title = stringResource(R.string.tab_mas)) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            groups.forEach { (header, items) ->
                item { SectionHeader(stringResource(header)) }
                items(items) { it ->
                    ListItem(
                        headlineContent = { Text(stringResource(it.label)) },
                        leadingContent = { Icon(it.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        modifier = Modifier.clickable { nav.navigate(it.route) },
                    )
                }
            }
        }
    }
}

/** Equipo (RF-5): señuelos y, al tocar uno, sus capturas y en qué spots. */
@Composable
fun GearScreen(nav: NavController) {
    val vm = appViewModel { CatchesViewModel(it) }
    val lures by vm.lures.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.gear_guardado)
    var adding by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<LureStats?>(null) }
    var toDelete by remember { mutableStateOf<Lure?>(null) }

    AppScaffold(
        title = stringResource(R.string.mas_equipo),
        onBack = { nav.navigateUp() },
        fab = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.gear_agregar)) },
            )
        },
    ) { pad ->
        if (lures.isEmpty()) EmptyState(Icons.Filled.Backpack, stringResource(R.string.gear_vacio), Modifier.padding(pad))
        else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            items(lures, key = { it.id }) { l ->
                ListItem(
                    headlineContent = { Text(l.name) },
                    supportingContent = { Text(listOfNotNull(l.type, l.color, l.weightG?.let { "${fmt(it, 0)} g" }, l.quantity?.let { "x$it" }).joinToString(" · ")) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { scope.launch { stats = vm.lureStats(l) } },
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("") }
        var color by remember { mutableStateOf("") }
        var weight by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.gear_agregar)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TextInput(name, { name = it }, stringResource(R.string.gear_nombre))
                    TextInput(type, { type = it }, stringResource(R.string.gear_tipo))
                    TextInput(color, { color = it }, stringResource(R.string.gear_color))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextInput(weight, { weight = it }, stringResource(R.string.gear_peso), Modifier.weight(1f), KeyboardType.Decimal)
                        TextInput(qty, { qty = it }, stringResource(R.string.gear_cantidad), Modifier.weight(1f), KeyboardType.Number)
                    }
                    error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveLure(LureInput(name, type, color, weight.replace(',', '.').toDoubleOrNull(), qty.toIntOrNull()), null) {
                        adding = false; message(savedText)
                    }
                }) { Text(stringResource(R.string.guardar)) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
    stats?.let { s ->
        AlertDialog(
            onDismissRequest = { stats = null },
            title = { Text(s.lure.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.gear_stats, s.catches.size, s.spotIds.size))
                    s.catches.take(10).forEach { k -> Text(vm.time.formatDateTime(k.time), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { stats = null }) { Text(stringResource(R.string.aceptar)) } },
            // Borrar va en el detalle (con confirmación), no en la fila, para no tocarlo por error.
            dismissButton = {
                TextButton(onClick = { toDelete = s.lure; stats = null }) { Text(stringResource(R.string.borrar), color = MaterialTheme.colorScheme.error) }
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

/** Catálogo de especies (RF-6). Lista inicial POR VALIDAR por el dueño; fotos solo con licencia libre. */
@Composable
fun SpeciesScreen(nav: NavController) {
    val c = LocalContainer.current
    val cat = c.bundled.species
    var q by remember { mutableStateOf("") }
    AppScaffold(title = stringResource(R.string.mas_especies), onBack = { nav.navigateUp() }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cat?.let { WarningBanner(it.label, Modifier) }
                    TextInput(q, { q = it }, stringResource(R.string.capturas_buscar_especie))
                }
            }
            items(cat?.search(q).orEmpty(), key = { it.id }) { s ->
                ListItem(
                    headlineContent = { Text(s.commonName) },
                    supportingContent = {
                        Column {
                            Text(s.scientificName + if (s.aliases.isNotEmpty()) " · " + s.aliases.joinToString() else "")
                            s.photo?.let { p -> Text("Foto: ${p.author}, ${p.license}", style = MaterialTheme.typography.labelSmall) }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }
}

/** Normativa (RF-7): espejo con fecha de la fuente; en gris cuando está vieja. */
@Composable
fun RegulationsScreen(nav: NavController) {
    val c = LocalContainer.current
    val m = c.bundled.regulations
    AppScaffold(title = stringResource(R.string.mas_normativa), onBack = { nav.navigateUp() }) { pad ->
        if (m == null) { EmptyState(Icons.Filled.Gavel, stringResource(R.string.normativa_sin_datos), Modifier.padding(pad)); return@AppScaffold }
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            val days = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(m.source.sourceDate), c.time.localDate(c.now())) }.getOrDefault(0)
            val stale = days > c.config.regulations.staleAfterDays
            if (m.status != "real") WarningBanner(m.label ?: stringResource(R.string.ejemplo_no_real), Modifier.padding(16.dp))
            SectionCard(m.source.name) {
                Text(stringResource(R.string.normativa_fuente_fecha, m.source.sourceDate))
                if (stale) StaleLabel(stringResource(R.string.normativa_vieja, days))
                Text(m.source.url, style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.aviso_normativa), color = WarnColor, style = MaterialTheme.typography.bodyMedium)
            }
            val faded = if (stale) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            m.rules.forEach { r ->
                SectionCard(listOfNotNull(r.bodyName ?: stringResource(R.string.normativa_general_titulo), r.speciesId, r.section).joinToString(" · ")) {
                    Text(r.text, color = faded)
                    Text(r.citation, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Alertas (RF-9): viento máximo, fase de marea y franja horaria por spot. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(nav: NavController) {
    val vm = appViewModel { AlertsViewModel(it) }
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.alertas_guardada)
    var spotId by remember { mutableStateOf<String?>(null) }
    var wind by remember { mutableStateOf("25") }
    var from by remember { mutableStateOf<String?>("6") }
    var to by remember { mutableStateOf<String?>("20") }
    val phases = remember { mutableStateListOf<TidePhaseFilter>() }
    var toDelete by remember { mutableStateOf<Alert?>(null) }
    val hours = (0..24).map { it.toString() to "%02d:00".format(it) }

    var adding by remember { mutableStateOf(false) }
    fun save() {
        val sid = spotId ?: return
        vm.add(sid, wind.replace(',', '.').toDoubleOrNull(), phases.toList(), from?.toIntOrNull() ?: 0, to?.toIntOrNull() ?: 24)
        spotId = null; phases.clear(); adding = false
        message(savedText)
    }

    // La lista es la pantalla; el formulario se abre desde el botón flotante.
    AppScaffold(
        title = stringResource(R.string.mas_alertas),
        onBack = { nav.navigateUp() },
        fab = {
            if (spots.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.alertas_agregar)) },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item { InfoNote(stringResource(R.string.alertas_aviso), Modifier.padding(16.dp)) }
            if (spots.isEmpty()) item { Text(stringResource(R.string.alertas_sin_spots), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            else if (alerts.isEmpty()) item { EmptyState(Icons.Filled.NotificationsActive, stringResource(R.string.alertas_vacio), Modifier.heightIn(max = 320.dp)) }
            items(alerts, key = { it.id }) { a ->
                ListItem(
                    headlineContent = { Text(spots.firstOrNull { it.id == a.spotId }?.name ?: "–") },
                    supportingContent = { Text("≤ ${a.maxWindKmh?.let { fmt(it, 0) } ?: "–"} km/h · ${"%02d".format(a.hourFrom)}–${"%02d".format(a.hourTo)} h") },
                    leadingContent = { Switch(a.enabled, { vm.toggle(a) }) },
                    trailingContent = { IconButton(onClick = { toDelete = a }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar)) } },
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
    if (adding) ModalBottomSheet(onDismissRequest = { adding = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        FormColumn(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.alertas_agregar), style = MaterialTheme.typography.titleLarge)
            Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it }
            TextInput(wind, { wind = it }, stringResource(R.string.alertas_viento_max), keyboard = KeyboardType.Number)
            Text(stringResource(R.string.alertas_fase), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TidePhaseFilter.entries.forEach { p ->
                    FilterChip(selected = p in phases, onClick = { if (p in phases) phases -= p else phases += p }, label = { Text(phaseLabel(p)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Picker(stringResource(R.string.alertas_desde), hours.dropLast(1), from, Modifier.weight(1f), allowNone = false) { from = it }
                Picker(stringResource(R.string.alertas_hasta), hours.drop(1), to, Modifier.weight(1f), allowNone = false) { to = it }
            }
            Button(onClick = ::save, enabled = spotId != null, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.guardar), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    toDelete?.let { a ->
        ConfirmDeleteDialog(
            stringResource(R.string.alertas_borrar_titulo), spots.firstOrNull { it.id == a.spotId }?.name ?: "",
            onConfirm = { vm.delete(a); toDelete = null },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
fun phaseLabel(p: TidePhaseFilter) = stringResource(
    when (p) {
        TidePhaseFilter.SUBIENDO -> R.string.marea_subiendo
        TidePhaseFilter.BAJANDO -> R.string.marea_bajando
        TidePhaseFilter.CERCA_PLEAMAR -> R.string.fase_cerca_pleamar
        TidePhaseFilter.CERCA_BAJAMAR -> R.string.fase_cerca_bajamar
    },
)

private fun licenseTypeLabel(t: LicenseType) = when (t) {
    LicenseType.CONTINENTAL -> R.string.lic_tipo_continental; LicenseType.MARITIMA -> R.string.lic_tipo_maritima; LicenseType.AMBAS -> R.string.lic_tipo_ambas
}

private fun licenseDurationLabel(d: LicenseDuration) = when (d) {
    LicenseDuration.ANUAL -> R.string.lic_dur_anual; LicenseDuration.MENSUAL -> R.string.lic_dur_mensual; LicenseDuration.SEMANAL -> R.string.lic_dur_semanal
}

/** Perfil y licencia (RF-7.4). "Exento" es una casilla: no se pide motivo, edad ni datos de discapacidad. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(nav: NavController) {
    val vm = appViewModel { ProfileViewModel(it) }
    val p by vm.profile.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.perfil_guardado)
    var type by remember(p) { mutableStateOf(p.licenseType) }
    var duration by remember(p) { mutableStateOf(p.licenseDuration) }
    var purchase by remember(p) { mutableStateOf(p.purchaseDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }) }
    var remind by remember(p) { mutableStateOf(p.remindDaysBefore.toString()) }
    var exempt by remember(p) { mutableStateOf(p.exempt) }

    fun save() {
        vm.save(type, duration, purchase?.toString(), remind.toIntOrNull() ?: 7, exempt)
        message(savedText)
    }

    AppScaffold(
        title = stringResource(R.string.mas_perfil),
        onBack = { nav.navigateUp() },
        bottomBar = { SaveBar(stringResource(R.string.guardar), onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionCard(stringResource(R.string.perfil_estado)) {
                val st = vm.status(p)
                Text(stringResource(when (st) {
                    LicenseStatus.EXENTO -> R.string.lic_exento; LicenseStatus.SIN_LICENCIA -> R.string.lic_sin
                    LicenseStatus.VIGENTE -> R.string.lic_vigente; LicenseStatus.POR_VENCER -> R.string.lic_por_vencer
                    LicenseStatus.VENCIDA -> R.string.lic_vencida
                }), style = MaterialTheme.typography.titleMedium)
                p.expiresOn?.let { LabelValue(stringResource(R.string.perfil_vence), it) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { exempt = !exempt }.heightIn(min = 48.dp)) {
                Checkbox(exempt, { exempt = it }); Text(stringResource(R.string.perfil_exento))
            }
            if (!exempt) {
                Text(stringResource(R.string.perfil_tipo), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LicenseType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(stringResource(licenseTypeLabel(t))) }) }
                }
                Text(stringResource(R.string.perfil_duracion), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LicenseDuration.entries.forEach { d -> FilterChip(selected = duration == d, onClick = { duration = d }, label = { Text(stringResource(licenseDurationLabel(d))) }) }
                }
                DateField(purchase, stringResource(R.string.perfil_compra)) { purchase = it }
                TextInput(remind, { remind = it }, stringResource(R.string.perfil_recordar), keyboard = KeyboardType.Number)
            }
        }
    }
}

private fun themeLabel(m: ThemeMode) = when (m) {
    ThemeMode.SISTEMA -> R.string.tema_sistema; ThemeMode.CLARO -> R.string.tema_claro
    ThemeMode.OSCURO -> R.string.tema_oscuro; ThemeMode.SOL -> R.string.tema_sol
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController, settings: UiSettings) {
    val vm = appViewModel { SettingsViewModel(it) }
    val msg by vm.message.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(ImportMode.MERGE) }
    var confirmReplace by remember { mutableStateOf(false) }
    val okExport = stringResource(R.string.ajustes_exportado); val okImport = stringResource(R.string.ajustes_importado)
    val failText = stringResource(R.string.ajustes_error)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let { vm.export(it, okExport, failText) } }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.import(it, mode, okImport, failText) } }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    AppScaffold(title = stringResource(R.string.mas_ajustes), onBack = { nav.navigateUp() }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            SectionCard(stringResource(R.string.ajustes_apariencia)) {
                Text(stringResource(R.string.ajustes_tema), style = MaterialTheme.typography.titleSmall)
                val modes = ThemeMode.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = ThemeMode.of(settings.themeMode) == m,
                            onClick = { vm.setTheme(m.key) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(themeLabel(m)), maxLines = 1) }
                    }
                }
                Text(stringResource(R.string.ajustes_tema_sol_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard(stringResource(R.string.ajustes_mapa)) {
                SwitchRow(stringResource(R.string.ajustes_mapa_linea), stringResource(R.string.ajustes_mapa_linea_texto), settings.onlineMap) { vm.setOnlineMap(it) }
                OutlinedButton(onClick = { nav.navigate("mapas") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.mas_mapas)) }
            }
            if (Build.VERSION.SDK_INT >= 33) SectionCard(stringResource(R.string.ajustes_avisos)) {
                OutlinedButton(onClick = { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.ajustes_permitir_avisos))
                }
            }
            SectionCard(stringResource(R.string.ajustes_respaldo)) {
                Text(stringResource(R.string.ajustes_respaldo_texto), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { exportLauncher.launch("app-pesca-respaldo.zip") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.ajustes_exportar)) }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(mode == ImportMode.MERGE, { mode = ImportMode.MERGE }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.ajustes_combinar)) }
                    SegmentedButton(mode == ImportMode.REPLACE, { mode = ImportMode.REPLACE }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.ajustes_reemplazar)) }
                }
                OutlinedButton(onClick = {
                    if (mode == ImportMode.REPLACE) confirmReplace = true else importLauncher.launch(arrayOf("application/zip"))
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.ajustes_importar)) }
                msg?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
            SectionCard(stringResource(R.string.update_titulo)) { UpdateSection() }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmReplace) AlertDialog(
        onDismissRequest = { confirmReplace = false },
        title = { Text(stringResource(R.string.ajustes_reemplazar)) },
        text = { Text(stringResource(R.string.ajustes_reemplazar_aviso)) },
        confirmButton = { TextButton(onClick = { confirmReplace = false; importLauncher.launch(arrayOf("application/zip")) }) { Text(stringResource(R.string.continuar)) } },
        dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.cancelar)) } },
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(!checked) },
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onChange)
    }
}

@Composable
fun AttributionsScreen(nav: NavController) {
    val ctx = LocalContext.current
    AppScaffold(title = stringResource(R.string.mas_atribuciones), onBack = { nav.navigateUp() }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Attributions.sources.forEach { a ->
                SectionCard(a.name) {
                    Text(a.use, style = MaterialTheme.typography.bodyMedium)
                    LabelValue(stringResource(R.string.atrib_licencia), a.license)
                    Text(a.text, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url))) }) { Text(a.url) }
                }
            }
            SectionCard(stringResource(R.string.atrib_app)) { Text(stringResource(R.string.atrib_app_texto), style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun NoticesScreen(nav: NavController) {
    AppScaffold(title = stringResource(R.string.mas_avisos), onBack = { nav.navigateUp() }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Attributions.notices.forEach { n -> WarningBanner(n, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        }
    }
}

/** Avisos de la sección 11 en la primera apertura. */
@Composable
fun NoticesDialog() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.mas_avisos)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) { Attributions.notices.forEach { Text("• $it") } } },
        confirmButton = { TextButton(onClick = { scope.launch { c.settings.acceptNotices() } }) { Text(stringResource(R.string.entendido)) } },
    )
}
