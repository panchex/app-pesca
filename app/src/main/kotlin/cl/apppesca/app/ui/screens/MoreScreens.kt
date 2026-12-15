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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.SectionCard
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
import cl.apppesca.core.model.LicenseDuration
import cl.apppesca.core.model.LicenseType
import cl.apppesca.core.model.TidePhaseFilter
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun MoreScreen(nav: NavController) {
    val items = listOf(
        "equipo" to R.string.mas_equipo, "especies" to R.string.mas_especies, "normativa" to R.string.mas_normativa,
        "alertas" to R.string.mas_alertas, "perfil" to R.string.mas_perfil, "ajustes" to R.string.mas_ajustes,
        "mapas" to R.string.mas_mapas, "atribuciones" to R.string.mas_atribuciones, "avisos" to R.string.mas_avisos,
    )
    LazyColumn(Modifier.fillMaxSize()) {
        items(items) { (route, label) ->
            ListItem(headlineContent = { Text(stringResource(label)) }, modifier = Modifier.clickable { nav.navigate(route) })
            HorizontalDivider()
        }
    }
}

/** Equipo (RF-5): señuelos y, al tocar uno, sus capturas y en qué spots. */
@Composable
fun GearScreen() {
    val vm = appViewModel { CatchesViewModel(it) }
    val lures by vm.lures.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var stats by remember { mutableStateOf<LureStats?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mas_equipo), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.gear_nombre)) }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(type, { type = it }, label = { Text(stringResource(R.string.gear_tipo)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(color, { color = it }, label = { Text(stringResource(R.string.gear_color)) }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(weight, { weight = it }, label = { Text(stringResource(R.string.gear_peso)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(qty, { qty = it }, label = { Text(stringResource(R.string.gear_cantidad)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            vm.saveLure(LureInput(name, type, color, weight.replace(',', '.').toDoubleOrNull(), qty.toIntOrNull()), null)
            name = ""; type = ""; color = ""; weight = ""; qty = ""
        }) { Text(stringResource(R.string.gear_agregar)) }
        lures.forEach { l ->
            ListItem(
                headlineContent = { Text(l.name) },
                supportingContent = { Text(listOfNotNull(l.type, l.color, l.weightG?.let { "${fmt(it, 0)} g" }, l.quantity?.let { "x$it" }).joinToString(" · ")) },
                trailingContent = { TextButton(onClick = { vm.deleteLure(l.id) }) { Text(stringResource(R.string.borrar)) } },
                modifier = Modifier.clickable { scope.launch { stats = vm.lureStats(l) } },
            )
        }
        stats?.let { s ->
            SectionCard(s.lure.name) {
                Text(stringResource(R.string.gear_stats, s.catches.size, s.spotIds.size))
                s.catches.take(10).forEach { k -> Text("${vm.time.formatDateTime(k.time)} · ${k.environment?.tide?.trend ?: "–"}", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Catálogo de especies (RF-6). Lista inicial POR VALIDAR por el dueño; fotos solo con licencia libre. */
@Composable
fun SpeciesScreen() {
    val c = LocalContainer.current
    val cat = c.bundled.species
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        cat?.let { WarningBanner(it.label) }
        OutlinedTextField(q, { q = it }, label = { Text(stringResource(R.string.capturas_buscar_especie)) }, modifier = Modifier.fillMaxWidth().padding(16.dp))
        LazyColumn {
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
fun RegulationsScreen() {
    val c = LocalContainer.current
    val m = c.bundled.regulations
    if (m == null) { Text(stringResource(R.string.normativa_sin_datos), Modifier.padding(16.dp)); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val days = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(m.source.sourceDate), c.time.localDate(c.now())) }.getOrDefault(0)
        val stale = days > c.config.regulations.staleAfterDays
        if (m.status != "real") WarningBanner(m.label ?: stringResource(R.string.ejemplo_no_real))
        SectionCard(m.source.name) {
            Text(stringResource(R.string.normativa_fuente_fecha, m.source.sourceDate))
            if (stale) Text(stringResource(R.string.normativa_vieja, days), color = WarnColor)
            Text(m.source.url, style = MaterialTheme.typography.labelSmall)
            Text(stringResource(R.string.aviso_normativa), color = WarnColor, style = MaterialTheme.typography.bodySmall)
        }
        val faded = if (stale) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else MaterialTheme.colorScheme.onSurface
        m.rules.forEach { r ->
            SectionCard(listOfNotNull(r.bodyName ?: stringResource(R.string.normativa_general_titulo), r.speciesId, r.section).joinToString(" · ")) {
                Text(r.text, color = faded)
                Text(r.citation, color = faded, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Alertas (RF-9): viento máximo, fase de marea y franja horaria por spot. */
@Composable
fun AlertsScreen() {
    val vm = appViewModel { AlertsViewModel(it) }
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    var spotId by remember { mutableStateOf<String?>(null) }
    var wind by remember { mutableStateOf("25") }
    var from by remember { mutableStateOf("6") }
    var to by remember { mutableStateOf("20") }
    val phases = remember { mutableStateListOf<TidePhaseFilter>() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mas_alertas), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.alertas_aviso), style = MaterialTheme.typography.bodySmall)
        Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it }
        OutlinedTextField(wind, { wind = it }, label = { Text(stringResource(R.string.alertas_viento_max)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TidePhaseFilter.entries.forEach { p ->
                FilterChip(selected = p in phases, onClick = { if (p in phases) phases -= p else phases += p }, label = { Text(phaseLabel(p)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(from, { from = it }, label = { Text(stringResource(R.string.alertas_desde)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(to, { to = it }, label = { Text(stringResource(R.string.alertas_hasta)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Button(enabled = spotId != null, onClick = {
            vm.add(spotId!!, wind.replace(',', '.').toDoubleOrNull(), phases.toList(), from.toIntOrNull() ?: 0, to.toIntOrNull() ?: 24)
        }) { Text(stringResource(R.string.alertas_agregar)) }
        alerts.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(a.enabled, { vm.toggle(a) })
                Text(
                    "${spots.firstOrNull { it.id == a.spotId }?.name ?: "–"} · ≤${a.maxWindKmh?.let { fmt(it, 0) } ?: "–"} km/h · ${a.hourFrom}–${a.hourTo} h",
                    Modifier.weight(1f).padding(start = 8.dp),
                )
                TextButton(onClick = { vm.delete(a) }) { Text(stringResource(R.string.borrar)) }
            }
        }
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

/** Perfil y licencia (RF-7.4). "Exento" es una casilla: no se pide motivo, edad ni datos de discapacidad. */
@Composable
fun ProfileScreen() {
    val vm = appViewModel { ProfileViewModel(it) }
    val p by vm.profile.collectAsStateWithLifecycle()
    var type by remember(p) { mutableStateOf(p.licenseType) }
    var duration by remember(p) { mutableStateOf(p.licenseDuration) }
    var purchase by remember(p) { mutableStateOf(p.purchaseDate.orEmpty()) }
    var remind by remember(p) { mutableStateOf(p.remindDaysBefore.toString()) }
    var exempt by remember(p) { mutableStateOf(p.exempt) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mas_perfil), style = MaterialTheme.typography.headlineSmall)
        val st = vm.status(p)
        LabelValue(stringResource(R.string.perfil_estado), stringResource(when (st) {
            LicenseStatus.EXENTO -> R.string.lic_exento; LicenseStatus.SIN_LICENCIA -> R.string.lic_sin
            LicenseStatus.VIGENTE -> R.string.lic_vigente; LicenseStatus.POR_VENCER -> R.string.lic_por_vencer
            LicenseStatus.VENCIDA -> R.string.lic_vencida
        }))
        p.expiresOn?.let { LabelValue(stringResource(R.string.perfil_vence), it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(exempt, { exempt = it }); Text(stringResource(R.string.perfil_exento))
        }
        if (!exempt) {
            Text(stringResource(R.string.perfil_tipo), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LicenseType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
            }
            Text(stringResource(R.string.perfil_duracion), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LicenseDuration.entries.forEach { d -> FilterChip(selected = duration == d, onClick = { duration = d }, label = { Text(d.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
            }
            OutlinedTextField(purchase, { purchase = it }, label = { Text(stringResource(R.string.perfil_compra)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(remind, { remind = it }, label = { Text(stringResource(R.string.perfil_recordar)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Button(onClick = { vm.save(type, duration, purchase.ifBlank { null }, remind.toIntOrNull() ?: 7, exempt) }) { Text(stringResource(R.string.guardar)) }
    }
}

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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mas_ajustes), style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ajustes_tema_oscuro), Modifier.weight(1f)); Switch(settings.darkTheme, { vm.setDark(it) })
        }
        if (Build.VERSION.SDK_INT >= 33) {
            OutlinedButton(onClick = { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.ajustes_permitir_avisos)) }
        }
        SectionCard(stringResource(R.string.ajustes_respaldo)) {
            Text(stringResource(R.string.ajustes_respaldo_texto), style = MaterialTheme.typography.bodySmall)
            Button(onClick = { exportLauncher.launch("app-pesca-respaldo.zip") }) { Text(stringResource(R.string.ajustes_exportar)) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(mode == ImportMode.MERGE, { mode = ImportMode.MERGE }, label = { Text(stringResource(R.string.ajustes_combinar)) })
                FilterChip(mode == ImportMode.REPLACE, { mode = ImportMode.REPLACE }, label = { Text(stringResource(R.string.ajustes_reemplazar)) })
            }
            OutlinedButton(onClick = {
                if (mode == ImportMode.REPLACE) confirmReplace = true else importLauncher.launch(arrayOf("application/zip"))
            }) { Text(stringResource(R.string.ajustes_importar)) }
        }
        msg?.let { Text(it) }
        SectionCard(stringResource(R.string.update_titulo)) { UpdateSection() }
        TextButton(onClick = { nav.navigate("mapas") }) { Text(stringResource(R.string.mas_mapas)) }
        TextButton(onClick = { nav.navigate("atribuciones") }) { Text(stringResource(R.string.mas_atribuciones)) }
        TextButton(onClick = { nav.navigate("avisos") }) { Text(stringResource(R.string.mas_avisos)) }
    }
    if (confirmReplace) AlertDialog(
        onDismissRequest = { confirmReplace = false },
        title = { Text(stringResource(R.string.ajustes_reemplazar)) },
        text = { Text(stringResource(R.string.ajustes_reemplazar_aviso)) },
        confirmButton = { TextButton(onClick = { confirmReplace = false; importLauncher.launch(arrayOf("application/zip")) }) { Text(stringResource(R.string.continuar)) } },
        dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.cancelar)) } },
    )
}

/** Paquetes de mapa offline (PMTiles) descargados desde el servidor del dueño. */
@Composable
fun MapPacksScreen(settings: UiSettings) {
    val vm = appViewModel { SettingsViewModel(it) }
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    var base by remember(settings.mapsBaseUrl) { mutableStateOf(settings.mapsBaseUrl) }
    val noUrl = stringResource(R.string.mapas_sin_url)
    val f = vm.packsFile
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mas_mapas), style = MaterialTheme.typography.headlineSmall)
        f?.label?.let { WarningBanner(it) }
        Text(stringResource(R.string.mapas_explicacion), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(base, { base = it }, label = { Text(stringResource(R.string.mapas_url_base)) }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { vm.setMapsBaseUrl(base) }) { Text(stringResource(R.string.guardar)) }
        msg?.let { Text(it) }
        f?.packs.orEmpty().forEach { p ->
            SectionCard(p.name) {
                Text(listOfNotNull(p.region, p.sizeMB?.let { "${fmt(it, 0)} MB" }, p.builtAt).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                if (p.id in progress) {
                    val v = progress[p.id]
                    if (v != null) LinearProgressIndicator(progress = { v }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.id in downloaded) {
                        Button(onClick = { vm.setActive(if (settings.activeMapPack == p.id) null else p.id) }) {
                            Text(stringResource(if (settings.activeMapPack == p.id) R.string.mapas_activo else R.string.mapas_usar))
                        }
                        TextButton(onClick = { vm.deletePack(p); if (settings.activeMapPack == p.id) vm.setActive(null) }) { Text(stringResource(R.string.borrar)) }
                    } else {
                        Button(enabled = p.id !in progress, onClick = { vm.download(p, settings.mapsBaseUrl, noUrl) }) { Text(stringResource(R.string.mapas_descargar)) }
                    }
                }
            }
        }
        f?.attribution?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
fun AttributionsScreen() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.mas_atribuciones), Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall)
        Attributions.sources.forEach { a ->
            SectionCard(a.name) {
                Text(a.use, style = MaterialTheme.typography.bodySmall)
                LabelValue(stringResource(R.string.atrib_licencia), a.license)
                Text(a.text, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url))) }) { Text(a.url) }
            }
        }
        SectionCard(stringResource(R.string.atrib_app)) { Text(stringResource(R.string.atrib_app_texto), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun NoticesScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.mas_avisos), style = MaterialTheme.typography.headlineSmall)
        Attributions.notices.forEach { Text("• $it") }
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
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Attributions.notices.forEach { Text("• $it") } } },
        confirmButton = { TextButton(onClick = { scope.launch { c.settings.acceptNotices() } }) { Text(stringResource(R.string.entendido)) } },
    )
}
