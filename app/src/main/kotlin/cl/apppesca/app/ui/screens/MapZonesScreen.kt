package cl.apppesca.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.platform.OfflineMaps
import cl.apppesca.app.platform.OfflineZone
import cl.apppesca.app.platform.OnlineMap
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.ConfirmDeleteDialog
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.core.maps.Bbox
import cl.apppesca.core.maps.OfflineLimits

/** Una fila descargable: una región entera o una provincia. */
private data class ZoneItem(val key: String, val name: String, val bbox: Bbox)

@Composable
private fun detailLabel(maxZoom: Int): String = stringResource(
    when {
        maxZoom >= 13 -> R.string.zonas_detalle_alto
        maxZoom >= 11 -> R.string.zonas_detalle_medio
        else -> R.string.zonas_detalle_bajo
    },
)

private fun mb(bytes: Long) = fmt(bytes / 1_048_576.0, 1)

/**
 * Mapas sin conexión por región y provincia (OpenFreeMap).
 * Toca una región para ver sus provincias. Se puede bajar la región completa (menos detalle)
 * o una provincia (más detalle). Cada descarga la inicia el usuario y respeta el límite de
 * OpenFreeMap: máximo 3.000 teselas y 50 MB.
 */
@Composable
fun OfflineZonesScreen(nav: NavController, settings: UiSettings) {
    val c = LocalContainer.current
    val file = c.bundled.zones
    val zones by c.offlineMaps.zones.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val tooBig = stringResource(R.string.zonas_muy_grande)
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<ZoneItem?>(null) }
    LaunchedEffect(Unit) { c.offlineMaps.refresh() }

    fun download(z: ZoneItem) {
        if (!c.offlineMaps.download(z.key, z.name, z.bbox)) message(tooBig)
    }

    AppScaffold(title = stringResource(R.string.mapas_titulo), onBack = { nav.navigateUp() }) { pad ->
        if (file == null || file.regions.isEmpty()) {
            EmptyState(Icons.Filled.Map, stringResource(R.string.zonas_sin_lista), Modifier.padding(pad))
            return@AppScaffold
        }
        val totalBytes = zones.values.sumOf { it.bytes }
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.zonas_intro), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    if (zones.isNotEmpty()) Text(
                        stringResource(R.string.zonas_ocupado, mb(totalBytes)),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    if (!settings.onlineMap) InfoNote(stringResource(R.string.zonas_linea_apagado), Modifier.padding(top = 8.dp))
                }
                HorizontalDivider()
            }
            items(file.regions, key = { it.id }) { r ->
                val open = expanded == r.id
                val regionItem = ZoneItem("region:${r.id}", r.name, r.bbox)
                val downloadedHere = (listOf(regionItem.key) + r.provinces.map { "prov:${it.id}" }).count { zones[it]?.complete == true }
                Column {
                    ListItem(
                        headlineContent = { Text(r.name, style = MaterialTheme.typography.titleMedium) },
                        supportingContent = {
                            val st = zones[regionItem.key]
                            Text(
                                when {
                                    st != null -> zoneStatus(regionItem, st)
                                    downloadedHere > 0 -> stringResource(R.string.zonas_descargadas_n, downloadedHere)
                                    else -> stringResource(R.string.zonas_provincias_n, r.provinces.size)
                                },
                                color = if (st?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ZoneAction(regionItem, zones[regionItem.key], ::download) { toDelete = it }
                                Icon(
                                    if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = stringResource(if (open) R.string.zonas_ocultar else R.string.zonas_ver_provincias),
                                )
                            }
                        },
                        modifier = Modifier.clickable { expanded = if (open) null else r.id },
                    )
                    AnimatedVisibility(open) {
                        Column(Modifier.padding(start = 16.dp)) {
                            r.provinces.forEach { p ->
                                ZoneRow(ZoneItem("prov:${p.id}", shortName(p.name), p.bbox), zones["prov:${p.id}"], ::download) { toDelete = it }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    InfoNote(stringResource(R.string.zonas_limite))
                    Spacer(Modifier.height(8.dp))
                    Text(file.attribution + " · " + OnlineMap.ATTRIBUTION, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    toDelete?.let { z ->
        ConfirmDeleteDialog(
            stringResource(R.string.zonas_borrar_titulo), z.name,
            onConfirm = { c.offlineMaps.delete(z.key); toDelete = null },
            onDismiss = { toDelete = null },
        )
    }
}

/** "Provincia de Llanquihue" -> "Llanquihue": dentro de su región no hace falta el prefijo. */
private fun shortName(n: String) = n.replaceFirst(Regex("^Provincia (de la |de los |de las |del |de )", RegexOption.IGNORE_CASE), "")

@Composable
private fun zoneStatus(z: ZoneItem, state: OfflineZone?): String {
    val plan = remember(z.bbox) { OfflineLimits.plan(z.bbox) }
    return when {
        state == null -> plan?.let { detailLabel(it.maxZoom) } ?: stringResource(R.string.zonas_muy_grande)
        state.error == OfflineMaps.ERR_NET -> stringResource(R.string.zonas_error_red)
        state.error == OfflineMaps.ERR_SIZE -> stringResource(R.string.zonas_error_limite)
        state.error != null -> stringResource(R.string.zonas_error, state.error)
        state.complete -> stringResource(R.string.zonas_listo, mb(state.bytes), detailLabel(state.maxZoom))
        else -> stringResource(R.string.zonas_bajando, ((state.progress ?: 0f) * 100).toInt())
    }
}

/** Botón de la derecha: descargar, avance, reintentar o borrar. */
@Composable
private fun ZoneAction(z: ZoneItem, state: OfflineZone?, onDownload: (ZoneItem) -> Unit, onDelete: (ZoneItem) -> Unit) {
    val plan = remember(z.bbox) { OfflineLimits.plan(z.bbox) }
    when {
        state == null -> IconButton(onClick = { onDownload(z) }, enabled = plan != null) {
            Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.zonas_descargar_x, z.name))
        }
        state.error != null -> IconButton(onClick = { onDownload(z) }) {
            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reintentar))
        }
        state.complete -> IconButton(onClick = { onDelete(z) }) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar))
        }
        else -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            val p = state.progress
            if (p != null) CircularProgressIndicator(progress = { p }, modifier = Modifier.size(28.dp))
            else CircularProgressIndicator(Modifier.size(28.dp))
        }
    }
}

@Composable
private fun ZoneRow(z: ZoneItem, state: OfflineZone?, onDownload: (ZoneItem) -> Unit, onDelete: (ZoneItem) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        headlineContent = { Text(z.name) },
        supportingContent = {
            Text(zoneStatus(z, state), color = if (state?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        leadingContent = {
            when {
                state?.complete == true -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                state?.error != null -> Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                else -> Spacer(Modifier.size(24.dp))
            }
        },
        trailingContent = { ZoneAction(z, state, onDownload, onDelete) },
        modifier = Modifier.fillMaxWidth(),
    )
}
