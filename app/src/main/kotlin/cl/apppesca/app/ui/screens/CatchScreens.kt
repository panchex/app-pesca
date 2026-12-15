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
    else k.speciesId?.let { catalog?.get(it)?.commonName } ?: "Especie sin indicar"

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
            items(catches, key = { it.id }) { k ->
                val spot = spots.firstOrNull { it.id == k.spotId }?.name
                CatchRow(
                    speciesLabel(vm.species, k),
                    listOfNotNull(vm.time.formatDateTime(k.time), spot, k.lengthCm?.let { "${fmt(it, 0)} cm" }).joinToString(" · "),
                ) { nav.navigate("captura/${k.id}") }
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
}

/**
 * Registrar una captura. "Guardar" solo la registra y vuelve atrás; compartir es opcional y se hace
 * después desde la ficha de la captura.
 */
@Composable
fun CatchEditScreen(nav: NavController, spotId0: String?, handle: SavedStateHandle) {
    val vm = appViewModel { CatchesViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val lures by vm.lures.collectAsStateWithLifecycle()
    val photo by vm.photo.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val cameraPath by handle.getStateFlow<String?>("photoPath", null).collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val saved = stringResource(R.string.capturas_guardada)

    var spotId by remember { mutableStateOf(spotId0) }
    var speciesId by remember { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf("") }
    var length by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("") }
    var lureId by remember { mutableStateOf<String?>(null) }
    var rod by remember { mutableStateOf("") }
    var reel by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var speciesQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.lastUsed()?.let { lu -> lureId = lu.lureId; rod = lu.rod.orEmpty(); reel = lu.reel.orEmpty(); speciesId = lu.speciesId }
        // Sin spot elegido: propone el spot guardado más cercano (si hay permiso de ubicación).
        if (spotId == null) vm.nearestSpot()?.let { spotId = it }
    }
    LaunchedEffect(cameraPath) {
        cameraPath?.let { vm.importCameraFile(it); handle["photoPath"] = null }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.importPhoto(it) } }

    fun save() {
        val p = photo
        val input = CatchInput(
            spotId = spotId,
            time = p?.takenAt ?: System.currentTimeMillis(),
            timeSource = if (p?.takenAt != null) TimeSource.EXIF else TimeSource.AHORA,
            speciesId = speciesId, speciesOtherText = other,
            lengthCm = length.replace(',', '.').toDoubleOrNull(), weightKg = weight.replace(',', '.').toDoubleOrNull(),
            lureId = lureId, rod = rod, reel = reel, notes = notes,
        )
        vm.save(input) { message(saved); nav.popBackStack() }
    }

    AppScaffold(
        title = stringResource(R.string.capturas_nueva),
        onBack = { nav.navigateUp() },
        actions = { TextButton(onClick = ::save, enabled = !busy) { Text(stringResource(R.string.guardar)) } },
        bottomBar = { SaveBar(stringResource(R.string.capturas_guardar), busy = busy, onClick = ::save) },
    ) { pad ->
        FormColumn(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it }
            if (spotId == null) InfoNote(stringResource(R.string.capturas_sin_spot_aviso))

            // Especie (RF-6): búsqueda por nombre común, científico o alias; "otro" siempre disponible.
            val catalog = vm.species
            catalog?.let { WarningBanner(it.label, Modifier) }
            TextInput(speciesQuery, { speciesQuery = it }, stringResource(R.string.capturas_buscar_especie))
            val options = (catalog?.search(speciesQuery).orEmpty().take(8).map { it.id to it.commonName }) + (SpeciesCatalog.OTHER_ID to stringResource(R.string.especie_otro))
            Picker(stringResource(R.string.capturas_especie), options, speciesId) { speciesId = it }
            if (speciesId == SpeciesCatalog.OTHER_ID) TextInput(other, { other = it }, stringResource(R.string.capturas_otro_texto))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextInput(length, { length = it }, stringResource(R.string.capturas_largo), Modifier.weight(1f), KeyboardType.Decimal)
                TextInput(weight, { weight = it }, stringResource(R.string.capturas_peso), Modifier.weight(1f), KeyboardType.Decimal)
            }

            Text(stringResource(R.string.capturas_foto), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { nav.navigate("camara") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null); Text("  " + stringResource(R.string.capturas_camara))
                }
                OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null); Text("  " + stringResource(R.string.capturas_galeria))
                }
            }
            photo?.let { p ->
                PhotoView(vm.photoFile(p.fileName))
                Text(
                    if (p.takenAt != null) stringResource(R.string.capturas_hora_foto, vm.time.formatDateTime(p.takenAt)) else stringResource(R.string.capturas_hora_ahora),
                    style = MaterialTheme.typography.bodySmall,
                )
                InfoNote(stringResource(R.string.capturas_sin_gps))
            }

            Text(stringResource(R.string.capturas_equipo), style = MaterialTheme.typography.titleSmall)
            Picker(stringResource(R.string.capturas_senuelo), lures.map { it.id to it.name }, lureId) { lureId = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextInput(rod, { rod = it }, stringResource(R.string.capturas_cana), Modifier.weight(1f))
                TextInput(reel, { reel = it }, stringResource(R.string.capturas_carrete), Modifier.weight(1f))
            }
            TextInput(notes, { notes = it }, stringResource(R.string.spots_notas), minLines = 3)
            InfoNote(stringResource(R.string.capturas_entorno_auto))
            error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        }
    }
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
    val k = catches.firstOrNull { it.id == id }
    val photoFile by produceState<File?>(null, k?.photoId) { value = k?.let { vm.photoOf(it) } }

    AppScaffold(
        title = k?.let { speciesLabel(vm.species, it) } ?: stringResource(R.string.tab_capturas),
        onBack = { nav.navigateUp() },
        actions = {
            if (k != null) {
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
                lures.firstOrNull { it.id == k.lureId }?.let { LabelValue(stringResource(R.string.capturas_senuelo), it.name) }
                k.rod?.let { LabelValue(stringResource(R.string.capturas_cana), it) }
                k.reel?.let { LabelValue(stringResource(R.string.capturas_carrete), it) }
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
            SectionCard(stringResource(R.string.compartir)) {
                Text(stringResource(R.string.compartir_opcional), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { scope.launch { ctx.startActivity(ShareRenderer.shareIntent(ctx, vm.shareFile(k))) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Share, contentDescription = null); Text("  " + stringResource(R.string.compartir))
                }
                InfoNote(stringResource(R.string.compartir_aviso))
            }
            Spacer(Modifier.height(24.dp))
        }
        if (confirmDelete) ConfirmDeleteDialog(
            stringResource(R.string.capturas_borrar_titulo), stringResource(R.string.capturas_borrar_texto),
            onConfirm = { vm.delete(k) { message(deleted); nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
    }
}
