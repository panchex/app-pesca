package cl.apppesca.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.apppesca.app.BuildConfig
import cl.apppesca.app.R
import cl.apppesca.app.platform.UpdateState
import cl.apppesca.app.ui.LocalContainer
import kotlinx.coroutines.launch

/** Al abrir la app: si hay una versión nueva publicada en GitHub, la ofrece. */
@Composable
fun UpdatePrompt() {
    val updater = LocalContainer.current.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { updater.checkIfDue() }
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text(stringResource(R.string.update_hay_nueva, s.manifest.versionName)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.manifest.notes.isNotBlank()) Text(s.manifest.notes.take(600), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.update_confirmar_android), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { updater.download(s) } }) { Text(stringResource(R.string.update_actualizar)) } },
            dismissButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.update_ahora_no)) } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.update_descargando, s.manifest.versionName)) },
            text = {
                val p = s.progress
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {},
        )
        is UpdateState.ReadyToInstall -> {
            LaunchedEffect(s.apk) { updater.install(s.apk) }
        }
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text(stringResource(R.string.update_permiso_titulo)) },
            text = { Text(stringResource(R.string.update_permiso_texto)) },
            confirmButton = { TextButton(onClick = { updater.install(s.apk) }) { Text(stringResource(R.string.update_instalar)) } },
            dismissButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.cancelar)) } },
        )
        else -> Unit
    }
}

/** Bloque de Ajustes: versión instalada y botón para buscar actualización a mano. */
@Composable
fun UpdateSection() {
    val updater = LocalContainer.current.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.update_version_instalada, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.bodySmall)
        if (!updater.enabled) {
            Text(stringResource(R.string.update_apagado), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        OutlinedButton(onClick = { scope.launch { updater.check() } }, enabled = state != UpdateState.Checking) {
            Text(stringResource(R.string.update_buscar))
        }
        val msg = when (val s = state) {
            UpdateState.Checking -> stringResource(R.string.update_buscando)
            UpdateState.UpToDate -> stringResource(R.string.update_al_dia)
            is UpdateState.Failed -> when (s.reason) {
                "network" -> stringResource(R.string.update_error_red)
                "download" -> stringResource(R.string.update_error_descarga)
                else -> stringResource(R.string.update_error_rechazada)
            }
            else -> null
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
