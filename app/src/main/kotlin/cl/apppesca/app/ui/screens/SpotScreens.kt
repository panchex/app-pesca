package cl.apppesca.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Water
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.ConfirmDeleteDialog
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.FormColumn
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.SaveBar
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.WarnColor
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.SpotDetailViewModel
import cl.apppesca.app.vm.SpotsViewModel
import cl.apppesca.app.vm.TideUi
import cl.apppesca.app.vm.WeatherUi
import cl.apppesca.core.maps.Navigation
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.SpotInput
import cl.apppesca.core.tides.DataStatus
import cl.apppesca.core.tides.ExtremeType
import cl.apppesca.core.tides.PrecisionLevel
import cl.apppesca.core.tides.TideOffset
import cl.apppesca.core.tides.TideTrend
import cl.apppesca.core.weather.WeatherMath
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@Composable
fun waterLabel(t: WaterType) = stringResource(
    when (t) { WaterType.MAR -> R.string.agua_mar; WaterType.LAGO -> R.string.agua_lago; WaterType.RIO -> R.string.agua_rio },
)

/** Nombre corto del tipo de pesca, para elegirlo debajo del tipo de agua (playa, roca, bote). */
@Composable
fun fishingShort(t: cl.apppesca.core.model.FishingType) = stringResource(
    when (t) {
        cl.apppesca.core.model.FishingType.MAR_PLAYA, cl.apppesca.core.model.FishingType.LAGO_PLAYA -> R.string.pesca_playa
        cl.apppesca.core.model.FishingType.MAR_ROCA, cl.apppesca.core.model.FishingType.LAGO_ROCA -> R.string.pesca_roca
        cl.apppesca.core.model.FishingType.MAR_BOTE -> R.string.pesca_bote
        cl.apppesca.core.model.FishingType.RIO -> R.string.pesca_orilla
    },
)

/** Nombre completo del tipo de pesca (mar, roca), para el equipo y la ficha del spot. */
@Composable
fun fishingLabel(t: cl.apppesca.core.model.FishingType) = stringResource(
    when (t) {
        cl.apppesca.core.model.FishingType.MAR_PLAYA -> R.string.pesca_mar_playa
        cl.apppesca.core.model.FishingType.MAR_ROCA -> R.string.pesca_mar_roca
        cl.apppesca.core.model.FishingType.MAR_BOTE -> R.string.pesca_mar_bote
        cl.apppesca.core.model.FishingType.RIO -> R.string.pesca_rio
        cl.apppesca.core.model.FishingType.LAGO_PLAYA -> R.string.pesca_lago_playa
        cl.apppesca.core.model.FishingType.LAGO_ROCA -> R.string.pesca_lago_roca
    },
)

fun fmt(x: Double, d: Int = 2): String = String.format(Locale.forLanguageTag("es-CL"), "%.${d}f", x)

@Composable
fun SpotListScreen(nav: NavController) {
    val vm = appViewModel { SpotsViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    AppScaffold(
        title = stringResource(R.string.tab_spots),
        fab = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate("spot-editar") },
                icon = { Icon(Icons.Filled.AddLocationAlt, contentDescription = null) },
                text = { Text(stringResource(R.string.spots_nuevo)) },
            )
        },
    ) { pad ->
        if (spots.isEmpty()) EmptyState(Icons.Filled.Place, stringResource(R.string.spots_vacio), Modifier.padding(pad))
        else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item { InfoNote(stringResource(R.string.spots_privados), Modifier.padding(16.dp)) }
            items(spots, key = { it.id }) { s ->
                ListItem(
                    headlineContent = { Text(s.name) },
                    supportingContent = { Text(listOfNotNull(waterLabel(s.waterType), s.waterBodyName, s.commune).joinToString(" · ")) },
                    leadingContent = { Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { nav.navigate("spot/${s.id}") },
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotEditScreen(nav: NavController, id: String?, lat0: Double?, lon0: Double?) {
    val vm = appViewModel { SpotsViewModel(it) }
    val error by vm.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val message = LocalMessage.current
    val savedText = stringResource(R.string.spots_guardado)
    val deletedText = stringResource(R.string.spots_borrado)
    var existing by remember { mutableStateOf<Spot?>(null) }
    var name by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf(lat0?.let { String.format(Locale.ROOT, "%.6f", it) } ?: "") }
    var lon by remember { mutableStateOf(lon0?.let { String.format(Locale.ROOT, "%.6f", it) } ?: "") }
    var type by remember { mutableStateOf(WaterType.MAR) }
    var fishing by remember { mutableStateOf<cl.apppesca.core.model.FishingType?>(null) }
    var body by remember { mutableStateOf("") }
    var bodyId by remember { mutableStateOf<String?>(null) }
    var region by remember { mutableStateOf<String?>(null) }
    var province by remember { mutableStateOf<String?>(null) }
    val bundled = LocalContainer.current.bundled
    val regions = bundled.regions
    val zones = bundled.zones
    // Lo que la persona cambió a mano no se vuelve a sugerir. Al editar un spot no se sugiere nada.
    var typeAuto by remember { mutableStateOf(id == null) }
    var zoneAuto by remember { mutableStateOf(id == null) }
    var bodyAuto by remember { mutableStateOf(id == null) }
    var typeSuggested by remember { mutableStateOf(false) }
    var zoneSuggested by remember { mutableStateOf<Boolean?>(null) }
    var notes by remember { mutableStateOf("") }
    var offMin by remember { mutableStateOf("") }
    var offM by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null) vm.load(id)?.let { s ->
            existing = s; name = s.name; lat = s.lat.toString(); lon = s.lon.toString(); type = s.waterType; fishing = s.fishingType
            body = s.waterBodyName.orEmpty(); bodyId = s.waterBodyId; region = s.regionCode; province = s.province; notes = s.notes.orEmpty()
            offMin = s.tideManualOffset?.timeMinutes?.toString().orEmpty(); offM = s.tideManualOffset?.heightOffsetM?.toString().orEmpty()
        } else if (lat0 == null) vm.currentLocation()?.let { f -> lat = String.format(Locale.ROOT, "%.6f", f.lat); lon = String.format(Locale.ROOT, "%.6f", f.lon) }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { vm.currentLocation()?.let { f -> lat = String.format(Locale.ROOT, "%.6f", f.lat); lon = String.format(Locale.ROOT, "%.6f", f.lon) } }
    }

    // Región y provincia según la ubicación del pin (se calcula en el teléfono).
    LaunchedEffect(lat, lon, zones) {
        if (!zoneAuto || zones == null) return@LaunchedEffect
        val la = lat.replace(',', '.').toDoubleOrNull() ?: return@LaunchedEffect
        val lo = lon.replace(',', '.').toDoubleOrNull() ?: return@LaunchedEffect
        cl.apppesca.core.maps.ZoneLocator.locate(zones, la, lo)?.let { g ->
            g.region.ref?.takeIf { code -> regions.any { it.first == code } }?.let { region = it }
            province = g.province?.name
            zoneSuggested = g.exact
        }
    }

    fun save() {
        val input = SpotInput(
            name, lat.replace(',', '.').toDoubleOrNull() ?: Double.NaN, lon.replace(',', '.').toDoubleOrNull() ?: Double.NaN, type,
            waterBodyId = bodyId, waterBodyName = body, regionCode = region, notes = notes, province = province,
            fishingType = cl.apppesca.core.gear.FishingTypes.fit(fishing, type),
        )
        val off = TideOffset(offMin.replace(',', '.').toDoubleOrNull() ?: 0.0, 1.0, offM.replace(',', '.').toDoubleOrNull() ?: 0.0)
        val isNew = existing == null
        vm.save(existing, input, off) { sid ->
            message(savedText)
            nav.popBackStack()
            if (isNew) nav.navigate("spot/$sid")
        }
    }

    AppScaffold(
        title = stringResource(if (id == null) R.string.spots_nuevo else R.string.spots_editar),
        onBack = { nav.navigateUp() },
        actions = {
            if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar)) }
        },
        bottomBar = { SaveBar(stringResource(R.string.spots_guardar), onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            TextInput(name, { name = it }, stringResource(R.string.spots_nombre))
            Text(stringResource(R.string.spots_tipo_agua), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WaterType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t; typeAuto = false; typeSuggested = false }, label = { Text(waterLabel(t)) }) }
            }
            if (typeSuggested) Text(stringResource(R.string.spots_tipo_sugerido), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Tipo de pesca: playa, roca o bote en mar; playa o roca en lago. En río no hay que elegir.
            val fishOptions = cl.apppesca.core.gear.FishingTypes.forWater(type)
            if (fishOptions.size > 1) {
                Text(stringResource(R.string.spots_tipo_pesca), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fishOptions.forEach { f ->
                        FilterChip(selected = fishing == f, onClick = { fishing = if (fishing == f) null else f }, label = { Text(fishingShort(f)) })
                    }
                }
                Text(stringResource(R.string.spots_tipo_pesca_ayuda), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (type != WaterType.MAR) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        body, { body = it; bodyId = null; bodyAuto = false; expanded = true },
                        label = { Text(stringResource(if (type == WaterType.LAGO) R.string.spots_lago else R.string.spots_rio)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable),
                    )
                    val sug = vm.suggestions(body, type, region)
                    ExposedDropdownMenu(expanded = expanded && sug.isNotEmpty(), onDismissRequest = { expanded = false }) {
                        sug.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { body = s.body.name; bodyId = s.body.id; expanded = false }) }
                    }
                }
                vm.waterBodiesLabel?.let { WarningBanner(it, Modifier) }
            }
            Text(stringResource(R.string.spots_ubicacion), style = MaterialTheme.typography.titleSmall)
            PinPickerMap(
                lat.replace(',', '.').toDoubleOrNull(), lon.replace(',', '.').toDoubleOrNull(),
                onMove = { la, lo -> lat = String.format(Locale.ROOT, "%.6f", la); lon = String.format(Locale.ROOT, "%.6f", lo) },
                onWater = { w ->
                    if (w != null && typeAuto) { type = w.type; typeSuggested = true }
                    if (w != null && bodyAuto && w.type != WaterType.MAR) w.name?.let { n -> body = n; bodyId = null }
                },
            )
            Text(
                if (lat.isNotBlank() && lon.isNotBlank()) "${lat.take(10)}, ${lon.take(10)}" else stringResource(R.string.spots_sin_ubicacion),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { permLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Icon(Icons.Filled.MyLocation, contentDescription = null); Text("  " + stringResource(R.string.spots_usar_gps)) }
            if (regions.isNotEmpty()) Picker(stringResource(R.string.spots_region_elegir), regions, region) { region = it; province = null; zoneAuto = false; zoneSuggested = null }
            val provinces = zones?.regions?.firstOrNull { it.ref == region }?.provinces.orEmpty()
            if (provinces.isNotEmpty()) Picker(stringResource(R.string.spots_provincia), provinces.map { it.name to it.name }, province) { province = it; zoneAuto = false; zoneSuggested = null }
            zoneSuggested?.let { exact ->
                Text(
                    stringResource(if (exact) R.string.spots_zona_sugerida else R.string.spots_zona_aprox),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            InfoNote(stringResource(R.string.spots_privado_aviso))
            TextInput(notes, { notes = it }, stringResource(R.string.spots_notas), minLines = 3)
            if (type == WaterType.MAR) {
                Text(stringResource(R.string.spots_ajuste_marea), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextInput(offMin, { offMin = it }, stringResource(R.string.spots_ajuste_min), Modifier.weight(1f), KeyboardType.Number)
                    TextInput(offM, { offM = it }, stringResource(R.string.spots_ajuste_m), Modifier.weight(1f), KeyboardType.Decimal)
                }
            }
            error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmDelete) existing?.let { ex ->
        ConfirmDeleteDialog(
            stringResource(R.string.spots_borrar_titulo), stringResource(R.string.spots_borrar_texto, ex.name),
            onConfirm = { vm.delete(ex.id) { message(deletedText); nav.popBackStack("spots", false) || nav.popBackStack("mapa", false) } },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
fun SpotDetailScreen(nav: NavController, id: String) {
    val vm = appViewModel(key = "spot-$id") { SpotDetailViewModel(it, id) }
    val spot by vm.spot.collectAsStateWithLifecycle()
    val tide by vm.tide.collectAsStateWithLifecycle()
    val weather by vm.weather.collectAsStateWithLifecycle()
    val sun by vm.sun.collectAsStateWithLifecycle()
    val moon by vm.moon.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val catches by vm.catches.collectAsStateWithLifecycle()
    val catalog = LocalContainer.current.species.current
    val ctx = LocalContext.current
    val t = vm.time

    AppScaffold(
        title = spot?.name ?: stringResource(R.string.tab_spots),
        onBack = { nav.navigateUp() },
        actions = {
            spot?.let { s -> IconButton(onClick = { nav.navigate("spot-editar?id=${s.id}") }) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.editar)) } }
        },
        fab = {
            spot?.let { s ->
                ExtendedFloatingActionButton(
                    onClick = { nav.navigate("captura-nueva?spotId=${s.id}") },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.capturas_nueva)) },
                )
            }
        },
    ) { pad ->
        val s = spot ?: return@AppScaffold
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            // Dónde: tipo de agua, cuerpo de agua y comuna en pastillas con ícono.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoPill(if (s.waterType == WaterType.MAR) Icons.Filled.Waves else Icons.Filled.Water, s.fishingType?.let { fishingLabel(it) } ?: waterLabel(s.waterType))
                s.waterBodyName?.takeIf { it.isNotBlank() }?.let { InfoPill(Icons.Filled.Place, it) }
                s.commune?.takeIf { it.isNotBlank() && it != s.waterBodyName }?.let { InfoPill(Icons.Filled.LocationCity, it) }
                s.province?.takeIf { it.isNotBlank() }?.let { InfoPill(Icons.Filled.LocationCity, it.removePrefix("Provincia de ").removePrefix("Provincia del ")) }
            }

            // Ahora: marea (con días y curva táctil), cuatro datos con ícono y las próximas horas.
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TideHeroCard(tide, t)
                ConditionTiles(weather, moon, onRetry = { vm.reloadWeather() }, sun = sun, marine = s.waterType == WaterType.MAR, time = t)
                HourlyStrip(weather, tide, t, marine = s.waterType == WaterType.MAR)
                (weather as? WeatherUi.Ready)?.result?.takeIf { it.marineUnavailable && s.waterType == WaterType.MAR }?.let {
                    InfoNote(stringResource(R.string.clima_sin_oleaje))
                }
            }

            // Capturas de este spot en una fila con fotos.
            SectionCard(stringResource(R.string.capturas_aqui, catches.size)) {
                if (catches.isEmpty()) Text(stringResource(R.string.capturas_aqui_vacio), style = MaterialTheme.typography.bodyMedium)
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(catches.take(30), key = { it.id }) { k ->
                        Column(
                            Modifier.width(112.dp).clickable { nav.navigate("captura/${k.id}") },
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CatchThumb(k, 112.dp, corner = 12.dp)
                            Text(speciesLabel(catalog, k), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(k.lengthCm?.let { "${fmt(it, 0)} cm" }, t.formatDateTime(k.time).substringBefore(' ')).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Normativa (RF-7)
            SectionCard(stringResource(R.string.normativa_que_rige)) { RulesBlock(rules) }

            SectionCard(stringResource(R.string.spots_ir)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Navigation.googleMaps(s.lat, s.lon)))) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.ir_google_maps)) }
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Navigation.waze(s.lat, s.lon)))) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.ir_waze)) }
                }
                InfoNote(stringResource(R.string.spots_ir_aviso))
            }
            SafetyNotes(
                listOfNotNull(
                    if (s.waterType == WaterType.MAR) stringResource(R.string.aviso_marea) else null,
                    stringResource(R.string.aviso_acceso),
                    stringResource(R.string.aviso_no_rescate),
                ),
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(96.dp))
        }
    }
}
