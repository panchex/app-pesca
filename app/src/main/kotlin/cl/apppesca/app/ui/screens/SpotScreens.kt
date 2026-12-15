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
    var body by remember { mutableStateOf("") }
    var bodyId by remember { mutableStateOf<String?>(null) }
    var region by remember { mutableStateOf("CL-LL") }
    var notes by remember { mutableStateOf("") }
    var offMin by remember { mutableStateOf("") }
    var offM by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != null) vm.load(id)?.let { s ->
            existing = s; name = s.name; lat = s.lat.toString(); lon = s.lon.toString(); type = s.waterType
            body = s.waterBodyName.orEmpty(); bodyId = s.waterBodyId; region = s.regionCode ?: region; notes = s.notes.orEmpty()
            offMin = s.tideManualOffset?.timeMinutes?.toString().orEmpty(); offM = s.tideManualOffset?.heightOffsetM?.toString().orEmpty()
        } else if (lat0 == null) vm.currentLocation()?.let { f -> lat = String.format(Locale.ROOT, "%.6f", f.lat); lon = String.format(Locale.ROOT, "%.6f", f.lon) }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { vm.currentLocation()?.let { f -> lat = String.format(Locale.ROOT, "%.6f", f.lat); lon = String.format(Locale.ROOT, "%.6f", f.lon) } }
    }

    fun save() {
        val input = SpotInput(
            name, lat.replace(',', '.').toDoubleOrNull() ?: Double.NaN, lon.replace(',', '.').toDoubleOrNull() ?: Double.NaN, type,
            waterBodyId = bodyId, waterBodyName = body, regionCode = region.ifBlank { null }, notes = notes,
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
            TextButton(onClick = ::save) { Text(stringResource(R.string.guardar)) }
        },
        bottomBar = { SaveBar(stringResource(R.string.spots_guardar), onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            TextInput(name, { name = it }, stringResource(R.string.spots_nombre))
            Text(stringResource(R.string.spots_tipo_agua), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WaterType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(waterLabel(t)) }) }
            }
            if (type != WaterType.MAR) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        body, { body = it; bodyId = null; expanded = true },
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
            TextInput(region, { region = it }, stringResource(R.string.spots_region))
            Text(stringResource(R.string.spots_ubicacion), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextInput(lat, { lat = it }, stringResource(R.string.spots_lat), Modifier.weight(1f), KeyboardType.Decimal)
                TextInput(lon, { lon = it }, stringResource(R.string.spots_lon), Modifier.weight(1f), KeyboardType.Decimal)
            }
            OutlinedButton(
                onClick = { permLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Icon(Icons.Filled.MyLocation, contentDescription = null); Text("  " + stringResource(R.string.spots_usar_gps)) }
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
    val catalog = LocalContainer.current.bundled.species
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
            Text(
                listOfNotNull(waterLabel(s.waterType), s.waterBodyName, s.commune).joinToString(" · "),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Capturas de este spot, arriba para verlas al tiro.
            SectionCard(stringResource(R.string.capturas_aqui, catches.size)) {
                if (catches.isEmpty()) Text(stringResource(R.string.capturas_aqui_vacio), style = MaterialTheme.typography.bodyMedium)
                catches.take(20).forEach { k ->
                    CatchRow(
                        speciesLabel(catalog, k),
                        listOfNotNull(t.formatDateTime(k.time), k.lengthCm?.let { "${fmt(it, 0)} cm" }).joinToString(" · "),
                    ) { nav.navigate("captura/${k.id}") }
                }
            }

            // Marea (RF-2)
            SectionCard(stringResource(R.string.marea_titulo)) {
                when (val u = tide) {
                    TideUi.Loading -> Text(stringResource(R.string.cargando))
                    TideUi.NoTide -> Text(stringResource(R.string.marea_sin_marea))
                    TideUi.NoStation -> Text(stringResource(R.string.marea_sin_estacion))
                    is TideUi.Failed -> Text(u.message, color = MaterialTheme.colorScheme.error)
                    is TideUi.Ready -> {
                        val v = u.view
                        if (v.status != DataStatus.REAL) WarningBanner(v.label ?: stringResource(R.string.marea_no_real), Modifier)
                        LabelValue(stringResource(R.string.marea_altura), "${fmt(v.displayHeightM)} m")
                        LabelValue(
                            stringResource(R.string.marea_tendencia),
                            stringResource(if (v.state.trend == TideTrend.SUBIENDO) R.string.marea_subiendo else R.string.marea_bajando),
                        )
                        LabelValue(stringResource(R.string.marea_fuerza), "${fmt(v.state.cycleRangeM)} m · ${fmt(abs(v.state.rateCmPerHour), 0)} cm/h")
                        LabelValue(stringResource(R.string.marea_proximo), "${v.state.minutesToNext / 60} h ${v.state.minutesToNext % 60} min")
                        TideChart(v.series.map { it.heightM }, Modifier.fillMaxWidth().height(120.dp))
                        v.next.forEach { (e, h) ->
                            LabelValue(
                                stringResource(if (e.type == ExtremeType.HIGH) R.string.marea_pleamar else R.string.marea_bajamar),
                                "${t.formatDateTime(e.timeMs)} · ${fmt(h)} m",
                            )
                        }
                        val precisionText = stringResource(
                            when (v.precision.level) {
                                PrecisionLevel.ALTA -> R.string.precision_alta
                                PrecisionLevel.MEDIA -> R.string.precision_media
                                PrecisionLevel.BAJA -> R.string.precision_baja
                                PrecisionLevel.MUY_BAJA -> R.string.precision_muy_baja
                                PrecisionLevel.AJUSTADA -> R.string.precision_ajustada
                            },
                        )
                        LabelValue(stringResource(R.string.marea_precision), "$precisionText (${fmt(v.precision.distanceKm, 0)} km)")
                        Text(stringResource(R.string.marea_fuente, v.stationName, v.datumLabel), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.aviso_marea), style = MaterialTheme.typography.bodySmall, color = WarnColor)
                    }
                }
            }

            // Viento y oleaje (RF-2.3)
            SectionCard(stringResource(R.string.clima_titulo)) {
                when (val w = weather) {
                    WeatherUi.Loading -> Text(stringResource(R.string.cargando))
                    is WeatherUi.Failed -> {
                        Text(stringResource(R.string.clima_sin_red))
                        TextButton(onClick = { vm.reloadWeather() }) { Text(stringResource(R.string.reintentar)) }
                    }
                    is WeatherUi.Ready -> {
                        val r = w.result
                        val now = System.currentTimeMillis()
                        val h = WeatherMath.nearestHour(r.hourly, now)
                        if (r.stale) WarningBanner(stringResource(R.string.clima_viejo, t.formatDateTime(r.fetchedAt)), Modifier)
                        if (h?.windKmh != null) {
                            LabelValue(stringResource(R.string.clima_viento), "${fmt(h.windKmh!!, 0)} km/h ${WeatherMath.compassPoint(h.windDirDeg)}")
                            h.gustKmh?.let { LabelValue(stringResource(R.string.clima_rafagas), "${fmt(it, 0)} km/h") }
                        }
                        h?.waveM?.let { LabelValue(stringResource(R.string.clima_oleaje), "${fmt(it, 1)} m · ${h?.wavePeriodS?.let { p -> fmt(p, 0) } ?: "–"} s") }
                        if (r.marineUnavailable) Text(stringResource(R.string.clima_sin_oleaje), style = MaterialTheme.typography.bodySmall)
                        Text(r.attribution, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Sol y luna (RF-6, cálculo local)
            SectionCard(stringResource(R.string.astro_titulo)) {
                sun?.let { st ->
                    LabelValue(stringResource(R.string.astro_amanecer), st.sunrise?.let { t.formatTime(it) } ?: "–")
                    LabelValue(stringResource(R.string.astro_atardecer), st.sunset?.let { t.formatTime(it) } ?: "–")
                }
                moon?.let { m -> LabelValue(stringResource(R.string.astro_luna), "${moonName(m.phaseName)} · ${fmt(m.illuminationPct, 0)} %") }
            }

            // Normativa (RF-7)
            SectionCard(stringResource(R.string.normativa_que_rige)) { RulesBlock(rules) }

            SectionCard(stringResource(R.string.spots_ir)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Navigation.googleMaps(s.lat, s.lon)))) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Google Maps") }
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Navigation.waze(s.lat, s.lon)))) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Waze") }
                }
                InfoNote(stringResource(R.string.spots_ir_aviso))
                Text(stringResource(R.string.aviso_acceso), style = MaterialTheme.typography.bodySmall, color = WarnColor)
            }
            Spacer(Modifier.height(96.dp))
        }
    }
}

@Composable
fun TideChart(values: List<Double>, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min(); val max = values.max(); val span = (max - min).takeIf { it > 0 } ?: 1.0
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = (size.height * (1 - (v - min) / span)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 4f))
        // "ahora" está 3 h después del inicio de una serie de 24 h
        val nowX = size.width * 3f / 24f
        drawLine(axis, Offset(nowX, 0f), Offset(nowX, size.height), strokeWidth = 2f)
    }
}
