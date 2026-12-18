package cl.apppesca.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.InfoNote
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.LocalMessage
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.core.cuenta.ApiResult
import cl.apppesca.core.cuenta.CapturaEnServidor
import cl.apppesca.core.cuenta.CuentaAdmin
import cl.apppesca.core.cuenta.Rol
import cl.apppesca.core.cuenta.SolicitudFicha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun rolLabel(r: Rol): String = stringResource(when (r) {
    Rol.ADMIN -> R.string.rol_admin; Rol.MOD -> R.string.rol_mod; Rol.USER -> R.string.rol_user
})

/** Cuenta: entrar con Google, ver el rol, salir, y los accesos según el rol. */
@Composable
fun CuentaScreen(nav: NavController) {
    val c = LocalContainer.current
    val cuenta by c.cuentas.cuenta.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ocupado by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { c.cuentas.refrescar() }

    AppScaffold(title = stringResource(R.string.cuenta_titulo), onBack = { nav.navigateUp() }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!c.cuentas.servidorConfigurado) {
                WarningBanner(stringResource(R.string.cuenta_sin_servidor), Modifier)
                return@Column
            }
            val k = cuenta
            if (k == null) {
                Text(stringResource(R.string.cuenta_explica), style = MaterialTheme.typography.bodyMedium)
                Button(
                    enabled = !ocupado,
                    onClick = {
                        ocupado = true; error = null
                        scope.launch { error = c.cuentas.entrar(ctx); ocupado = false }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.cuenta_entrar_google)) }
                if (ocupado) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                InfoNote(stringResource(R.string.cuenta_privacidad), Modifier)
            } else {
                SectionCard(stringResource(R.string.cuenta_titulo)) {
                    k.nombre?.let { LabelValue(stringResource(R.string.cuenta_nombre), it) }
                    k.email?.let { LabelValue(stringResource(R.string.cuenta_correo), it) }
                    LabelValue(stringResource(R.string.cuenta_rol), rolLabel(k.rol))
                }
                val accesos = buildList {
                    add(Triple("solicitudes", if (k.rol.puedeModerar) R.string.solicitudes_titulo_mod else R.string.solicitudes_titulo, Icons.Filled.Inbox))
                    add(Triple("capturas-subidas", if (k.rol.puedeModerar) R.string.subidas_titulo_mod else R.string.subidas_titulo, Icons.Filled.CloudUpload))
                    if (k.rol.puedeAdministrar) add(Triple("usuarios", R.string.usuarios_titulo, Icons.Filled.ManageAccounts))
                }
                Column {
                    accesos.forEach { (ruta, label, icono) ->
                        ListItem(
                            headlineContent = { Text(stringResource(label)) },
                            leadingContent = { Icon(icono, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.clickable { nav.navigate(ruta) },
                        )
                    }
                }
                OutlinedButton(onClick = { scope.launch { c.cuentas.salir() } }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cuenta_salir))
                }
            }
        }
    }
}

/** Pide al equipo la ficha de una especie. Sin sesión, lleva a la pantalla de cuenta. */
@Composable
fun SolicitarFichaDialog(inicial: String, nav: NavController, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val cuenta by c.cuentas.cuenta.collectAsStateWithLifecycle()
    val message = LocalMessage.current
    val scope = rememberCoroutineScope()
    var especie by remember { mutableStateOf(inicial) }
    var nota by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val enviada = stringResource(R.string.ficha_solicitada)
    if (cuenta == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.ficha_solicitar)) },
            text = { Text(stringResource(R.string.ficha_requiere_cuenta)) },
            confirmButton = { TextButton(onClick = { onDismiss(); nav.navigate("cuenta") }) { Text(stringResource(R.string.cuenta_titulo)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ficha_solicitar)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ficha_explica), style = MaterialTheme.typography.bodyMedium)
                TextInput(especie, { especie = it }, stringResource(R.string.ficha_especie))
                TextInput(nota, { nota = it }, stringResource(R.string.ficha_nota), minLines = 2)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !ocupado && especie.isNotBlank(), onClick = {
                ocupado = true
                scope.launch {
                    when (val r = c.cuentas.conSesion { solicitarFicha(it, especie.trim(), nota.trim()) }) {
                        is ApiResult.Ok -> { message(enviada); onDismiss() }
                        is ApiResult.Error -> error = r.mensaje
                    }
                    ocupado = false
                }
            }) { Text(stringResource(R.string.enviar)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
    )
}

/** Solicitudes de ficha: el usuario ve las suyas; mod y admin ven todas y las marcan hechas o descartadas. */
@Composable
fun SolicitudesScreen(nav: NavController) {
    val c = LocalContainer.current
    val cuenta by c.cuentas.cuenta.collectAsStateWithLifecycle()
    val mod = cuenta?.rol?.puedeModerar == true
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<SolicitudFicha>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var nueva by remember { mutableStateOf(false) }
    suspend fun cargar() {
        when (val r = c.cuentas.conSesion { solicitudes(it, todas = mod) }) {
            is ApiResult.Ok -> { items = r.value; error = null }
            is ApiResult.Error -> error = r.mensaje
        }
    }
    LaunchedEffect(mod) { cargar() }
    AppScaffold(
        title = stringResource(if (mod) R.string.solicitudes_titulo_mod else R.string.solicitudes_titulo),
        onBack = { nav.navigateUp() },
        actions = { IconButton(onClick = { scope.launch { cargar() } }) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.actualizar)) } },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(onClick = { nueva = true }) { Text(stringResource(R.string.ficha_solicitar)) }
                    if (items?.isEmpty() == true) Text(stringResource(R.string.solicitudes_vacio))
                }
            }
            items(items.orEmpty(), key = { it.id }) { s ->
                ListItem(
                    headlineContent = { Text(s.especie) },
                    supportingContent = {
                        Column {
                            s.nota?.let { Text(it) }
                            Text(
                                listOfNotNull(estadoLabel(s.estado), s.autor, s.creadaEn.take(10)).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (mod) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val cambiar: (String) -> Unit = { e ->
                                    scope.launch {
                                        when (val r = c.cuentas.conSesion { resolverSolicitud(it, s.id, e) }) {
                                            is ApiResult.Ok -> cargar()
                                            is ApiResult.Error -> error = r.mensaje
                                        }
                                    }
                                }
                                if (s.estado != "hecha") TextButton(onClick = { cambiar("hecha") }) { Text(stringResource(R.string.solicitud_hecha)) }
                                if (s.estado != "descartada") TextButton(onClick = { cambiar("descartada") }) { Text(stringResource(R.string.solicitud_descartar)) }
                                if (s.estado != "pendiente") TextButton(onClick = { cambiar("pendiente") }) { Text(stringResource(R.string.solicitud_reabrir)) }
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }
    if (nueva) SolicitarFichaDialog("", nav) { nueva = false; scope.launch { cargar() } }
}

@Composable
private fun estadoLabel(e: String) = stringResource(when (e) {
    "hecha" -> R.string.solicitud_estado_hecha; "descartada" -> R.string.solicitud_estado_descartada; else -> R.string.solicitud_estado_pendiente
})

/** Capturas subidas al servidor: las propias; mod y admin ven todas y pueden borrar. */
@Composable
fun CapturasSubidasScreen(nav: NavController) {
    val c = LocalContainer.current
    val cuenta by c.cuentas.cuenta.collectAsStateWithLifecycle()
    val mod = cuenta?.rol?.puedeModerar == true
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<CapturaEnServidor>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var borrar by remember { mutableStateOf<CapturaEnServidor?>(null) }
    suspend fun cargar() {
        when (val r = c.cuentas.conSesion { capturas(it, todas = mod) }) {
            is ApiResult.Ok -> { items = r.value; error = null }
            is ApiResult.Error -> error = r.mensaje
        }
    }
    LaunchedEffect(mod) { cargar() }
    AppScaffold(
        title = stringResource(if (mod) R.string.subidas_titulo_mod else R.string.subidas_titulo),
        onBack = { nav.navigateUp() },
        actions = { IconButton(onClick = { scope.launch { cargar() } }) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.actualizar)) } },
    ) { pad ->
        if (items?.isEmpty() == true && error == null) { EmptyState(Icons.Filled.CloudUpload, stringResource(R.string.subidas_vacio), Modifier.padding(pad)); return@AppScaffold }
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) } }
            items(items.orEmpty(), key = { it.id }) { k ->
                var bmp by remember(k.id) { mutableStateOf<Bitmap?>(null) }
                if (k.conFoto) LaunchedEffect(k.id) {
                    val r = c.cuentas.conSesion { fotoDeCaptura(it, k.id) }
                    if (r is ApiResult.Ok) bmp = withContext(Dispatchers.Default) {
                        val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                        BitmapFactory.decodeByteArray(r.value, 0, r.value.size, o)
                    }
                }
                ListItem(
                    leadingContent = {
                        bmp?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp)) }
                    },
                    headlineContent = { Text(k.especie ?: stringResource(R.string.especie_sin_nombre)) },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                k.fecha.take(10),
                                k.largoCm?.let { "${fmt(it, 1)} cm" },
                                k.pesoG?.let { "${fmt(it / 1000.0)} kg" },
                                k.autor.takeIf { mod },
                            ).joinToString(" · "),
                        )
                    },
                    trailingContent = { IconButton(onClick = { borrar = k }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.borrar)) } },
                )
                HorizontalDivider()
            }
        }
    }
    borrar?.let { k ->
        cl.apppesca.app.ui.ConfirmDeleteDialog(
            title = stringResource(R.string.subidas_borrar),
            text = stringResource(R.string.subidas_borrar_texto),
            onConfirm = {
                borrar = null
                scope.launch {
                    when (val r = c.cuentas.conSesion { borrarCaptura(it, k.id) }) {
                        is ApiResult.Ok -> cargar()
                        is ApiResult.Error -> error = r.mensaje
                    }
                }
            },
            onDismiss = { borrar = null },
        )
    }
}

/** Usuarios y roles (solo admin). */
@Composable
fun UsuariosScreen(nav: NavController) {
    val c = LocalContainer.current
    val yo by c.cuentas.cuenta.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<CuentaAdmin>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var elegir by remember { mutableStateOf<CuentaAdmin?>(null) }
    suspend fun cargar() {
        when (val r = c.cuentas.conSesion { cuentasAdmin(it) }) {
            is ApiResult.Ok -> { items = r.value; error = null }
            is ApiResult.Error -> error = r.mensaje
        }
    }
    LaunchedEffect(Unit) { cargar() }
    AppScaffold(title = stringResource(R.string.usuarios_titulo), onBack = { nav.navigateUp() }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) } }
            items(items.orEmpty(), key = { it.id }) { u ->
                val propio = u.id == yo?.id
                ListItem(
                    leadingContent = { Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(u.nombre ?: u.email ?: u.id.take(8)) },
                    supportingContent = { Text(listOfNotNull(u.email, rolLabel(u.rol)).joinToString(" · ")) },
                    modifier = if (propio) Modifier else Modifier.clickable { elegir = u },
                )
                HorizontalDivider()
            }
        }
    }
    elegir?.let { u ->
        AlertDialog(
            onDismissRequest = { elegir = null },
            title = { Text(stringResource(R.string.usuarios_cambiar_rol, u.nombre ?: u.email ?: "")) },
            text = {
                Column {
                    Rol.entries.forEach { r ->
                        TextButton(enabled = r != u.rol, onClick = {
                            elegir = null
                            scope.launch {
                                when (val res = c.cuentas.conSesion { cambiarRol(it, u.id, r) }) {
                                    is ApiResult.Ok -> cargar()
                                    is ApiResult.Error -> error = res.mensaje
                                }
                            }
                        }) { Text(rolLabel(r)) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { elegir = null }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
}
