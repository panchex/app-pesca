package cl.apppesca.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.Alignment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.platform.ShareRenderer
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.ConfirmDeleteDialog
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.FormColumn
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.SaveBar
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.ui.messageForKey
import cl.apppesca.app.vm.CatchesViewModel
import cl.apppesca.core.catches.CatchInput
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.species.SpeciesCatalog
import kotlinx.coroutines.launch
import java.io.File

/** Nombre visible de la especie de una captura. */
fun speciesLabel(catalog: SpeciesCatalog?, k: Catch): String =
    if (k.speciesId == SpeciesCatalog.OTHER_ID) k.speciesOtherText ?: "Otra especie"
    else k.speciesId?.let { id ->
        // Si la especie ya no está en el catálogo (se achicó), se muestra su id legible en vez de perderla.
        catalog?.get(id)?.commonName ?: id.replace('-', ' ').replaceFirstChar { it.uppercase() }
    } ?: "Especie sin indicar"

/** Fila de captura reutilizada en la lista de capturas y en la ficha del spot. */
@Composable
fun CatchRow(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(Icons.Filled.Phishing, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CatchListScreen(nav: NavController) {
    val vm = appViewModel { CatchesViewModel(it) }
    val catches by vm.catches.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    AppScaffold(
        title = stringResource(R.string.tab_capturas),
        fab = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate("captura-nueva") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.capturas_nueva)) },
            )
        },
    ) { pad ->
        if (catches.isEmpty()) EmptyState(Icons.Filled.Phishing, stringResource(R.string.capturas_vacio), Modifier.padding(pad))
        else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            // Agrupadas por día, con el encabezado de fecha fijo arriba al desplazar.
            val byDay = catches.sortedByDescending { it.time }.groupBy { vm.time.localDate(it.time) }
            byDay.forEach { (day, list) ->
                stickyHeader(key = "d-$day") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d 'de' MMMM yyyy", java.util.Locale.forLanguageTag("es-CL")))
                                .replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                items(list, key = { it.id }) { k ->
                    val spot = spots.firstOrNull { it.id == k.spotId }?.name
                    ListItem(
                        headlineContent = { Text(speciesLabel(vm.species, k)) },
                        supportingContent = { Text(listOfNotNull(vm.time.formatTime(k.time), spot).joinToString(" · ")) },
                        leadingContent = { CatchThumb(k, 56.dp) },
                        trailingContent = {
                            k.lengthCm?.let { cm ->
                                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        "${fmt(cm, 0)} cm", style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.clickable { nav.navigate("captura/${k.id}") },
                    )
                    HorizontalDivider()
                }
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
}

/**
 * Registrar una captura en pocos toques: foto, especie, Guardar. El resto va en "Más detalles".
 * "Guardar" solo la registra y vuelve atrás; compartir es opcional, desde la ficha de la captura.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CatchEditScreen(nav: NavController, spotId0: String?, handle: SavedStateHandle) {
    val vm = appViewModel { CatchesViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val lures by vm.lures.collectAsStateWithLifecycle()
    val history by vm.catches.collectAsStateWithLifecycle()
    val photo by vm.photo.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val cameraPath by handle.getStateFlow<String?>("photoPath", null).collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val saved = stringResource(R.string.capturas_guardada)

    var spotId by rememberSaveable { mutableStateOf(spotId0) }
    var speciesId by rememberSaveable { mutableStateOf<String?>(null) }
    var other by rememberSaveable { mutableStateOf("") }
    var length by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var lureId by rememberSaveable { mutableStateOf<String?>(null) }
    var rod by rememberSaveable { mutableStateOf("") }
    var reel by rememberSaveable { mutableStateOf("") }
    var setId by rememberSaveable { mutableStateOf<String?>(null) }
    var rodId by rememberSaveable { mutableStateOf<String?>(null) }
    var reelId by rememberSaveable { mutableStateOf<String?>(null) }
    var lineId by rememberSaveable { mutableStateOf<String?>(null) }
    var useSet by rememberSaveable { mutableStateOf(true) }
    var notes by rememberSaveable { mutableStateOf("") }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var speciesSheet by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    // Equipo propuesto: el favorito para el tipo de pesca del spot; si no hay, lo último usado.
    // Si cambias el equipo a mano, ya no se toca.
    var gearAuto by rememberSaveable { mutableStateOf(true) }
    var lastApplied by rememberSaveable { mutableStateOf(false) }
    var favName by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(spotId, spots, lures) {
        if (!gearAuto) return@LaunchedEffect
        val sp = spots.firstOrNull { it.id == spotId }
        val fav = cl.apppesca.core.gear.GearRules.favoriteFor(lures, sp?.fishingType, sp?.waterType)
        if (fav != null) {
            useSet = true; setId = fav.id; rodId = null; reelId = null; lineId = fav.lineId
            fav.lureId?.let { lureId = it }
            favName = fav.name
        } else {
            favName = null
            if (!lastApplied) {
                lastApplied = true
                vm.lastUsed()?.let { lu ->
                    lureId = lu.lureId; rod = lu.rod.orEmpty(); reel = lu.reel.orEmpty()
                    setId = lu.setId; rodId = lu.rodId; reelId = lu.reelId; lineId = lu.lineId
                    useSet = lu.setId != null || (lu.rodId == null && lu.reelId == null)
                }
            }
        }
    }
    // Spot automático: por la foto, tu ubicación o un viaje en curso, mientras no lo elijas a mano.
    var spotTouched by rememberSaveable { mutableStateOf(spotId0 != null) }
    var spotReason by remember { mutableStateOf<cl.apppesca.core.spots.SpotSuggestion?>(null) }
    var locTick by remember { mutableStateOf(0) }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { locTick++ }
    var askedLocation by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(spots.isNotEmpty()) {
        if (spots.isNotEmpty() && !spotTouched && !vm.hasLocationPermission() && !askedLocation) {
            askedLocation = true
            locLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    LaunchedEffect(photo, spots, locTick) {
        if (spotTouched) return@LaunchedEffect
        vm.suggestSpot(photo)?.let { g -> spotId = g.spotId; spotReason = g }
    }
    LaunchedEffect(cameraPath) {
        cameraPath?.let { vm.importCameraFile(it); handle["photoPath"] = null }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.importPhoto(it) } }

    // Hay algo escrito que se perdería al salir.
    val dirty = photo != null || speciesId != null || length.isNotBlank() || weight.isNotBlank() || notes.isNotBlank() || other.isNotBlank()
    fun leave() { if (dirty) confirmDiscard = true else nav.navigateUp() }
    BackHandler(enabled = dirty && !busy) { confirmDiscard = true }

    fun save() {
        val p = photo
        val input = CatchInput(
            spotId = spotId,
            time = p?.takenAt ?: System.currentTimeMillis(),
            timeSource = if (p?.takenAt != null) TimeSource.EXIF else TimeSource.AHORA,
            speciesId = speciesId, speciesOtherText = other,
            lengthCm = length.replace(',', '.').toDoubleOrNull(), weightKg = weight.replace(',', '.').toDoubleOrNull(),
            lureId = lureId, rod = rod, reel = reel, notes = notes,
            lure = lures.firstOrNull { it.id == lureId }?.name,
        ).let { inp ->
            // Equipo registrado: los nombres salen de las piezas; si no hay piezas, queda el texto escrito.
            val g = cl.apppesca.core.gear.GearRules.choose(lures, if (useSet) setId else null, if (useSet) null else rodId, if (useSet) null else reelId, lineId)
            inp.copy(
                setId = g.setId, rodId = g.rodId, reelId = g.reelId, lineId = g.lineId, line = g.line,
                rod = g.rod ?: rod, reel = g.reel ?: reel,
            )
        }
        vm.save(input) { message(saved); nav.popBackStack() }
    }

    val catalog = vm.species
    // Especies recientes (las 6 últimas distintas); sin historial, las probables para la latitud del spot.
    val recentIds = remember(history) {
        history.sortedByDescending { it.time }.mapNotNull { it.speciesId }.filter { it != SpeciesCatalog.OTHER_ID }.distinct().take(6)
    }
    val spot = spots.firstOrNull { it.id == spotId }
    val chipIds = (if (recentIds.isNotEmpty()) recentIds else catalog?.forLatitude(spot?.lat, spot?.waterType)?.first.orEmpty().take(6).map { it.id })
        .let { ids -> if (speciesId != null && speciesId != SpeciesCatalog.OTHER_ID && speciesId !in ids) listOf(speciesId!!) + ids else ids }

    AppScaffold(
        title = stringResource(R.string.capturas_nueva),
        onBack = ::leave,
        bottomBar = { SaveBar(stringResource(R.string.capturas_guardar), busy = busy, onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            // 1. Foto primero: un toque abre la cámara.
            val p = photo
            if (p == null) {
                Card(
                    onClick = { nav.navigate("camara") },
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(stringResource(R.string.capturas_tomar_foto), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            } else {
                PhotoView(vm.photoFile(p.fileName))
                Text(
                    if (p.takenAt != null) stringResource(R.string.capturas_hora_foto, vm.time.formatDateTime(p.takenAt)) else stringResource(R.string.capturas_hora_ahora),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p != null) OutlinedButton(onClick = { nav.navigate("camara") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null); Text("  " + stringResource(R.string.capturas_otra_foto))
                }
                OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null); Text("  " + stringResource(R.string.capturas_galeria))
                }
            }
            InfoNote(stringResource(R.string.capturas_sin_gps))

            // 2. Especie: recientes en fichas; "Otra…" abre la búsqueda.
            Text(stringResource(R.string.capturas_especie), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                chipIds.forEach { sid ->
                    FilterChip(
                        selected = speciesId == sid,
                        onClick = { speciesId = if (speciesId == sid) null else sid },
                        label = { Text(catalog?.get(sid)?.commonName ?: sid) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                FilterChip(
                    selected = speciesId == SpeciesCatalog.OTHER_ID,
                    onClick = { speciesSheet = true },
                    label = { Text(if (speciesId == SpeciesCatalog.OTHER_ID) stringResource(R.string.especie_otro) else stringResource(R.string.capturas_otra_especie)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            if (speciesId == SpeciesCatalog.OTHER_ID) TextInput(other, { other = it }, stringResource(R.string.capturas_otro_texto))
            // Especie en veda: captura y tenencia prohibidas. Se avisa antes de guardar.
            catalog?.get(speciesId)?.ban?.takeIf { it.activeOn(vm.time.ymd(System.currentTimeMillis())) }?.let { v ->
                BanBanner(v, null)
                Text(stringResource(R.string.capturas_veda_devolver), style = MaterialTheme.typography.bodyMedium)
            }

            // 3. Largo con botones grandes de ±1 cm.
            Text(stringResource(R.string.capturas_largo), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val cm = length.replace(',', '.').toDoubleOrNull()
                FilledTonalIconButton(
                    onClick = { length = fmt(((cm ?: 1.0) - 1).coerceAtLeast(0.0), 0) },
                    modifier = Modifier.size(56.dp),
                ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.capturas_menos_cm)) }
                OutlinedTextField(
                    length, { length = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' } },
                    suffix = { Text("cm") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = { length = fmt((cm ?: 0.0) + 1, 0) },
                    modifier = Modifier.size(56.dp),
                ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.capturas_mas_cm)) }
            }

            Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it; spotTouched = true; spotReason = null }
            spotReason?.takeIf { it.spotId == spotId }?.let { g ->
                val dist = g.distanceM?.let { m -> if (m < 1000) "${m.toInt()} m" else "${fmt(m / 1000, 1)} km" }
                Text(
                    when (g.reason) {
                        cl.apppesca.core.spots.SpotReason.FOTO -> stringResource(R.string.capturas_spot_por_foto, dist ?: "")
                        cl.apppesca.core.spots.SpotReason.GPS -> stringResource(R.string.capturas_spot_por_gps, dist ?: "")
                        cl.apppesca.core.spots.SpotReason.VIAJE -> stringResource(R.string.capturas_spot_por_viaje)
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (spotId == null) InfoNote(stringResource(R.string.capturas_sin_spot_aviso))

            // 4. Equipo: un conjunto (caña + carrete) o piezas sueltas, más línea y señuelo.
            GearChooser(
                lures, useSet, setId, rodId, reelId, lineId, lureId, rod, reel,
                onUseSet = { useSet = it; gearAuto = false; favName = null },
                onSet = { setId = it; gearAuto = false; favName = null }, onRod = { rodId = it; gearAuto = false; favName = null },
                onReel = { reelId = it; gearAuto = false; favName = null }, onLine = { lineId = it; gearAuto = false; favName = null },
                onLure = { lureId = it; gearAuto = false; favName = null },
                onRodText = { rod = it; gearAuto = false }, onReelText = { reel = it; gearAuto = false },
                onManage = { nav.navigate("equipo") },
            )
            favName?.let {
                Text(stringResource(R.string.capturas_equipo_favorito, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // 5. Más detalles, plegado.
            Surface(
                onClick = { moreOpen = !moreOpen },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(stringResource(R.string.capturas_mas_detalles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(if (moreOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = stringResource(if (moreOpen) R.string.ocultar else R.string.mostrar))
                }
            }
            if (moreOpen) {
                TextInput(weight, { weight = it }, stringResource(R.string.capturas_peso), keyboard = KeyboardType.Decimal)
                TextInput(notes, { notes = it }, stringResource(R.string.spots_notas), minLines = 3)
            }
            InfoNote(stringResource(R.string.capturas_entorno_auto))
            error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        }
    }

    if (speciesSheet) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var q by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { speciesSheet = false }, sheetState = sheet) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.capturas_buscar_especie), style = MaterialTheme.typography.titleLarge)
                TextInput(q, { q = it }, stringResource(R.string.capturas_buscar_especie))
                catalog?.let { InfoNote(it.label) }
            }
            val list = catalog?.let { c -> if (q.isBlank()) c.forLatitude(spot?.lat, spot?.waterType).let { it.first + it.second } else c.search(q) }.orEmpty()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(list, key = { it.id }) { sp ->
                    ListItem(
                        headlineContent = { Text(sp.commonName) },
                        supportingContent = { Text(sp.scientificName, fontStyle = FontStyle.Italic) },
                        modifier = Modifier.clickable { speciesId = sp.id; speciesSheet = false },
                    )
                }
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.especie_otro)) },
                        supportingContent = { Text(stringResource(R.string.capturas_otra_texto_ayuda)) },
                        modifier = Modifier.clickable { speciesId = SpeciesCatalog.OTHER_ID; speciesSheet = false },
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(stringResource(R.string.descartar_titulo)) },
        text = { Text(stringResource(R.string.descartar_texto)) },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.discardPhoto(); nav.navigateUp() }) { Text(stringResource(R.string.descartar), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.seguir_editando)) } },
    )
}

@Composable
fun PhotoView(file: File?) {
    val bmp by produceState<android.graphics.Bitmap?>(null, file) {
        value = file?.takeIf { it.exists() }?.let { f ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
    }
    bmp?.let {
        Image(
            it.asImageBitmap(), contentDescription = null,
            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun CatchDetailScreen(nav: NavController, id: String) {
    val vm = appViewModel { CatchesViewModel(it) }
    val catches by vm.catches.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    val lures by vm.lures.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val message = LocalMessage.current
    val deleted = stringResource(R.string.capturas_borrada)
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUpload by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    val uploaded = stringResource(R.string.captura_subida)
    val container = cl.apppesca.app.ui.LocalContainer.current
    val k = catches.firstOrNull { it.id == id }
    val photoFile by produceState<File?>(null, k?.photoId) { value = k?.let { vm.photoOf(it) } }

    AppScaffold(
        title = k?.let { speciesLabel(vm.species, it) } ?: stringResource(R.string.tab_capturas),
        onBack = { nav.navigateUp() },
        actions = {
            if (k != null) {
                IconButton(enabled = !uploading, onClick = { confirmUpload = true }) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = stringResource(R.string.captura_subir))
                }
                IconButton(onClick = { scope.launch { ctx.startActivity(ShareRenderer.shareIntent(ctx, vm.shareFile(k))) } }) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.compartir))
                }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar)) }
            }
        },
    ) { pad ->
        if (k == null) return@AppScaffold
        val env = k.environment
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    vm.time.formatDateTime(k.time) + " · " + stringResource(when (k.timeSource) {
                        TimeSource.EXIF -> R.string.hora_exif; TimeSource.AHORA -> R.string.hora_ahora; TimeSource.MANUAL -> R.string.hora_manual
                    }),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PhotoView(photoFile)
            }
            SectionCard(stringResource(R.string.capturas_datos)) {
                val spot = spots.firstOrNull { it.id == k.spotId }
                LabelValue(stringResource(R.string.capturas_spot), spot?.name ?: stringResource(R.string.ninguno))
                k.lengthCm?.let { LabelValue(stringResource(R.string.capturas_largo), "${fmt(it, 0)} cm") }
                k.weightKg?.let { LabelValue(stringResource(R.string.capturas_peso), "${fmt(it)} kg") }
                (lures.firstOrNull { it.id == k.lureId }?.name ?: k.lure)?.let { LabelValue(stringResource(R.string.capturas_senuelo), it) }
                k.setId?.let { sid -> lures.firstOrNull { it.id == sid }?.let { LabelValue(stringResource(R.string.gear_conjunto), it.name) } }
                k.rod?.let { LabelValue(stringResource(R.string.capturas_cana), it) }
                k.reel?.let { LabelValue(stringResource(R.string.capturas_carrete), it) }
                k.line?.let { LabelValue(stringResource(R.string.gear_linea), it) }
                k.notes?.let { Text(it) }
                if (spot != null) TextButton(onClick = { nav.navigate("spot/${spot.id}") }) { Text(stringResource(R.string.capturas_ver_spot)) }
            }
            SectionCard(stringResource(R.string.capturas_entorno)) {
                if (env == null) Text(stringResource(R.string.capturas_sin_entorno))
                env?.tide?.let { t -> LabelValue(stringResource(R.string.marea_altura), "${fmt(t.heightM)} m · ${t.trend}") }
                env?.moon?.let { m -> LabelValue(stringResource(R.string.astro_luna), "${fmt(m.illuminationPct, 0)} %") }
                env?.wind?.let { w -> LabelValue(stringResource(R.string.clima_viento), "${fmt(w.speedKmh, 0)} km/h") }
                env?.wave?.let { w -> LabelValue(stringResource(R.string.clima_oleaje), "${fmt(w.heightM, 1)} m") }
                if (env?.weatherPending == true) Text(stringResource(R.string.capturas_clima_pendiente), style = MaterialTheme.typography.bodySmall)
            }
            InfoNote(stringResource(R.string.compartir_aviso), Modifier.padding(16.dp))
            Spacer(Modifier.height(24.dp))
        }
        if (confirmDelete) ConfirmDeleteDialog(
            stringResource(R.string.capturas_borrar_titulo), stringResource(R.string.capturas_borrar_texto),
            onConfirm = { vm.delete(k) { message(deleted); nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
        if (confirmUpload) AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text(stringResource(R.string.captura_subir)) },
            text = { Text(stringResource(R.string.captura_subir_texto)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUpload = false
                    uploading = true
                    scope.launch {
                        val r = container.cuentas.subirCaptura(
                            id = k.id,
                            especie = speciesLabel(vm.species, k),
                            largoCm = k.lengthCm,
                            pesoKg = k.weightKg,
                            fechaMs = k.time,
                            foto = photoFile,
                        )
                        uploading = false
                        when (r) {
                            is cl.apppesca.core.cuenta.ApiResult.Ok -> message(uploaded)
                            is cl.apppesca.core.cuenta.ApiResult.Error -> if (r.sinSesion) nav.navigate("cuenta") else message(r.mensaje)
                        }
                    }
                }) { Text(stringResource(R.string.captura_subir)) }
            },
            dismissButton = { TextButton(onClick = { confirmUpload = false }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
}


/** Elegir el equipo de la captura. Sin cañas ni carretes registrados, se pueden escribir a mano. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GearChooser(
    all: List<cl.apppesca.core.model.Lure>,
    useSet: Boolean, setId: String?, rodId: String?, reelId: String?, lineId: String?, lureId: String?,
    rodText: String, reelText: String,
    onUseSet: (Boolean) -> Unit,
    onSet: (String?) -> Unit, onRod: (String?) -> Unit, onReel: (String?) -> Unit, onLine: (String?) -> Unit, onLure: (String?) -> Unit,
    onRodText: (String) -> Unit, onReelText: (String) -> Unit,
    onManage: () -> Unit,
) {
    val of = { k: cl.apppesca.core.model.GearKind -> cl.apppesca.core.gear.GearRules.ofKind(all, k).map { it.id to it.name } }
    val sets = of(cl.apppesca.core.model.GearKind.CONJUNTO)
    val rods = of(cl.apppesca.core.model.GearKind.CANA)
    val reels = of(cl.apppesca.core.model.GearKind.CARRETE)
    val lines = of(cl.apppesca.core.model.GearKind.LINEA)
    val lures = of(cl.apppesca.core.model.GearKind.SENUELO)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.mas_equipo), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onManage) { Text(stringResource(R.string.capturas_equipo_gestionar)) }
    }
    if (sets.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = useSet, onClick = { onUseSet(true) }, label = { Text(stringResource(R.string.gear_conjunto)) })
        FilterChip(selected = !useSet, onClick = { onUseSet(false) }, label = { Text(stringResource(R.string.capturas_piezas_sueltas)) })
    }
    if (sets.isNotEmpty() && useSet) {
        Picker(stringResource(R.string.gear_conjunto), sets, setId) { onSet(it) }
    } else if (rods.isNotEmpty() || reels.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Picker(stringResource(R.string.capturas_cana), rods, rodId, Modifier.weight(1f)) { onRod(it) }
            Picker(stringResource(R.string.capturas_carrete), reels, reelId, Modifier.weight(1f)) { onReel(it) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextInput(rodText, onRodText, stringResource(R.string.capturas_cana), Modifier.weight(1f))
            TextInput(reelText, onReelText, stringResource(R.string.capturas_carrete), Modifier.weight(1f))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (lines.isNotEmpty()) Picker(stringResource(R.string.gear_linea), lines, lineId, Modifier.weight(1f)) { onLine(it) }
        Picker(stringResource(R.string.capturas_senuelo), lures, lureId, Modifier.weight(1f)) { onLure(it) }
    }
}
