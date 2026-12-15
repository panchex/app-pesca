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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.apppesca.app.BuildConfig
import cl.apppesca.app.R
import cl.apppesca.app.platform.UpdateState
import cl.apppesca.app.ui.LocalContainer
import kotlinx.coroutines.launch

/**
 * Al abrir la app: si hay una versión nueva publicada en GitHub, la baja sola (con progreso visible)
 * y abre el instalador de Android apenas termina. Solo queda el toque en Instalar del sistema.
 */
@Composable
fun UpdatePrompt() {
    val updater = LocalContainer.current.updater
    val state by updater.state.collectAsStateWithLifecycle()
    var hidden by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { updater.checkIfDue() }
    // Al volver desde Ajustes con el permiso de instalar ya dado, sigue solo.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) updater.onResume() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    when (val s = state) {
        is UpdateState.Available -> Unit // dura un instante: la descarga parte sola
        is UpdateState.Downloading -> if (!hidden) AlertDialog(
            onDismissRequest = { hidden = true },
            title = { Text(stringResource(R.string.update_descargando, s.manifest.versionName)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val p = s.progress
                    if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    if (p != null) Text("${(p * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.update_auto_texto), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { hidden = true }) { Text(stringResource(R.string.update_segundo_plano)) } },
        )
        is UpdateState.ReadyToInstall -> {
            // Apenas termina la descarga se abre el instalador, una sola vez por archivo.
            LaunchedEffect(s.apk) { if (!s.launched) updater.install(s.apk) }
            if (s.launched) AlertDialog(
                onDismissRequest = { updater.dismiss() },
                title = { Text(stringResource(R.string.update_lista_titulo)) },
                text = { Text(stringResource(R.string.update_lista_texto), style = MaterialTheme.typography.bodySmall) },
                confirmButton = { TextButton(onClick = { updater.install(s.apk) }) { Text(stringResource(R.string.update_instalar)) } },
                dismissButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.update_ahora_no)) } },
            )
        }
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text(stringResource(R.string.update_permiso_titulo)) },
            text = { Text(stringResource(R.string.update_permiso_texto)) },
            confirmButton = { TextButton(onClick = { updater.install(s.apk) }) { Text(stringResource(R.string.update_instalar)) } },
            dismissButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.cancelar)) } },
        )
        is UpdateState.Failed -> if (s.reason == "download") AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text(stringResource(R.string.update_titulo)) },
            text = { Text(stringResource(R.string.update_error_descarga)) },
            confirmButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.entendido)) } },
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
        OutlinedButton(onClick = { scope.launch { updater.check() } }, enabled = state == UpdateState.Idle || state == UpdateState.UpToDate || state is UpdateState.Failed) {
            Text(stringResource(R.string.update_buscar))
        }
        val msg = when (val s = state) {
            UpdateState.Checking -> stringResource(R.string.update_buscando)
            UpdateState.UpToDate -> stringResource(R.string.update_al_dia)
            is UpdateState.Downloading -> stringResource(R.string.update_descargando, s.manifest.versionName)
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
