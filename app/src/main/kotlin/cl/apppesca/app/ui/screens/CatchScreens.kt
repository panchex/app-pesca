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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import cl.apppesca.app.ui.LabelValue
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

private fun CatchesViewModel.speciesName(k: Catch): String =
    if (k.speciesId == SpeciesCatalog.OTHER_ID) k.speciesOtherText ?: "Otro" else species?.get(k.speciesId)?.commonName ?: "–"

@Composable
fun CatchListScreen(nav: NavController) {
    val vm = appViewModel { CatchesViewModel(it) }
    val catches by vm.catches.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tab_capturas), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { nav.navigate("captura-nueva") }) { Text(stringResource(R.string.capturas_nueva)) }
        }
        if (catches.isEmpty()) Text(stringResource(R.string.capturas_vacio), Modifier.padding(16.dp))
        LazyColumn {
            items(catches, key = { it.id }) { k ->
                val spot = spots.firstOrNull { it.id == k.spotId }?.name
                ListItem(
                    headlineContent = { Text(vm.speciesName(k)) },
                    supportingContent = { Text(listOfNotNull(vm.time.formatDateTime(k.time), spot, k.lengthCm?.let { "${fmt(it, 0)} cm" }).joinToString(" · ")) },
                    modifier = Modifier.clickable { nav.navigate("captura/${k.id}") },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun CatchEditScreen(nav: NavController, spotId0: String?, handle: SavedStateHandle) {
    val vm = appViewModel { CatchesViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val lures by vm.lures.collectAsStateWithLifecycle()
    val photo by vm.photo.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val cameraPath by handle.getStateFlow<String?>("photoPath", null).collectAsStateWithLifecycle()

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
    }
    LaunchedEffect(cameraPath) {
        cameraPath?.let { vm.importCameraFile(it); handle["photoPath"] = null }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.importPhoto(it) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.capturas_nueva), style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { nav.navigate("camara") }) { Text(stringResource(R.string.capturas_camara)) }
            OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.capturas_galeria)) }
        }
        photo?.let { p ->
            PhotoView(vm.photoFile(p.fileName))
            Text(
                if (p.takenAt != null) stringResource(R.string.capturas_hora_foto, vm.time.formatDateTime(p.takenAt)) else stringResource(R.string.capturas_hora_ahora),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(stringResource(R.string.capturas_sin_gps), style = MaterialTheme.typography.bodySmall)
        }
        Picker(stringResource(R.string.capturas_spot), spots.map { it.id to it.name }, spotId) { spotId = it }

        // Especie (RF-6): búsqueda por nombre común, científico o alias; "otro" siempre disponible.
        val catalog = vm.species
        catalog?.let { WarningBanner(it.label) }
        OutlinedTextField(speciesQuery, { speciesQuery = it }, label = { Text(stringResource(R.string.capturas_buscar_especie)) }, modifier = Modifier.fillMaxWidth())
        val options = (catalog?.search(speciesQuery).orEmpty().take(8).map { it.id to it.commonName }) + (SpeciesCatalog.OTHER_ID to stringResource(R.string.especie_otro))
        Picker(stringResource(R.string.capturas_especie), options, speciesId) { speciesId = it }
        if (speciesId == SpeciesCatalog.OTHER_ID) OutlinedTextField(other, { other = it }, label = { Text(stringResource(R.string.capturas_otro_texto)) }, modifier = Modifier.fillMaxWidth())

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(length, { length = it }, label = { Text(stringResource(R.string.capturas_largo)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(weight, { weight = it }, label = { Text(stringResource(R.string.capturas_peso)) }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        Picker(stringResource(R.string.capturas_senuelo), lures.map { it.id to it.name }, lureId) { lureId = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(rod, { rod = it }, label = { Text(stringResource(R.string.capturas_cana)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(reel, { reel = it }, label = { Text(stringResource(R.string.capturas_carrete)) }, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.spots_notas)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Text(stringResource(R.string.capturas_entorno_auto), style = MaterialTheme.typography.bodySmall)
        error?.let { Text(messageForKey(it), color = MaterialTheme.colorScheme.error) }
        Button(enabled = !busy, onClick = {
            val p = photo
            val input = CatchInput(
                spotId = spotId,
                time = p?.takenAt ?: System.currentTimeMillis(),
                timeSource = if (p?.takenAt != null) TimeSource.EXIF else TimeSource.AHORA,
                speciesId = speciesId, speciesOtherText = other,
                lengthCm = length.replace(',', '.').toDoubleOrNull(), weightKg = weight.replace(',', '.').toDoubleOrNull(),
                lureId = lureId, rod = rod, reel = reel, notes = notes,
            )
            vm.save(input) { id -> nav.popBackStack(); nav.navigate("captura/$id") }
        }) { Text(stringResource(if (busy) R.string.guardando else R.string.guardar)) }
    }
}

@Composable
fun Picker(label: String, options: List<Pair<String, String>>, selected: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(options.firstOrNull { it.first == selected }?.second ?: stringResource(R.string.ninguno))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.ninguno)) }, onClick = { onPick(null); open = false })
            options.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { onPick(id); open = false }) }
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
    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 260.dp), contentScale = ContentScale.Fit) }
}

@Composable
fun CatchDetailScreen(nav: NavController, id: String) {
    val vm = appViewModel { CatchesViewModel(it) }
    val catches by vm.catches.collectAsStateWithLifecycle()
    val spots by vm.spots.collectAsStateWithLifecycle()
    val lures by vm.lures.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val k = catches.firstOrNull { it.id == id } ?: return
    val photoFile by produceState<File?>(null, k.photoId) { value = vm.photoOf(k) }
    val env = k.environment

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(16.dp)) {
            Text(vm.speciesName(k), style = MaterialTheme.typography.headlineSmall)
            Text(vm.time.formatDateTime(k.time) + " · " + stringResource(when (k.timeSource) {
                TimeSource.EXIF -> R.string.hora_exif; TimeSource.AHORA -> R.string.hora_ahora; TimeSource.MANUAL -> R.string.hora_manual
            }))
        }
        PhotoView(photoFile)
        SectionCard(stringResource(R.string.capturas_datos)) {
            spots.firstOrNull { it.id == k.spotId }?.let { LabelValue(stringResource(R.string.capturas_spot), it.name) }
            k.lengthCm?.let { LabelValue(stringResource(R.string.capturas_largo), "${fmt(it, 0)} cm") }
            k.weightKg?.let { LabelValue(stringResource(R.string.capturas_peso), "${fmt(it)} kg") }
            lures.firstOrNull { it.id == k.lureId }?.let { LabelValue(stringResource(R.string.capturas_senuelo), it.name) }
            k.rod?.let { LabelValue(stringResource(R.string.capturas_cana), it) }
            k.reel?.let { LabelValue(stringResource(R.string.capturas_carrete), it) }
            k.notes?.let { Text(it) }
        }
        SectionCard(stringResource(R.string.capturas_entorno)) {
            if (env == null) Text(stringResource(R.string.capturas_sin_entorno))
            env?.tide?.let { t -> LabelValue(stringResource(R.string.marea_altura), "${fmt(t.heightM)} m · ${t.trend}") }
            env?.moon?.let { m -> LabelValue(stringResource(R.string.astro_luna), "${fmt(m.illuminationPct, 0)} %") }
            env?.wind?.let { w -> LabelValue(stringResource(R.string.clima_viento), "${fmt(w.speedKmh, 0)} km/h") }
            env?.wave?.let { w -> LabelValue(stringResource(R.string.clima_oleaje), "${fmt(w.heightM, 1)} m") }
            if (env?.weatherPending == true) Text(stringResource(R.string.capturas_clima_pendiente), style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                scope.launch {
                    val f = vm.shareFile(k)
                    ctx.startActivity(ShareRenderer.shareIntent(ctx, f))
                }
            }) { Text(stringResource(R.string.compartir)) }
            TextButton(onClick = { vm.delete(k) { nav.popBackStack() } }) { Text(stringResource(R.string.borrar)) }
        }
        Text(stringResource(R.string.compartir_aviso), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
    }
}
