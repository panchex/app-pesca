package cl.apppesca.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.LocalContainer

/** Cámara (CameraX). La foto se guarda en caché; PhotoStore la vuelve a codificar sin EXIF ni GPS. */
@Composable
fun CameraScreen(nav: NavController) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val container = LocalContainer.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) perm.launch(Manifest.permission.CAMERA) }
    if (granted) { CameraBody(nav, Modifier.background(Color.Black).windowInsetsPadding(WindowInsets.systemBars)); return }
    AppScaffold(stringResource(R.string.capturas_camara), onBack = { nav.navigateUp() }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.camara_sin_permiso))
            Button(onClick = { perm.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.reintentar)) }
        }
    }
}

@Composable
private fun CameraBody(nav: NavController, modifier: Modifier) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val container = LocalContainer.current
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    // Satélites y ubicación simulada en el instante del disparo (solo en el teléfono).
    DisposableEffect(Unit) {
        container.captureSensors.acquire()
        onDispose { container.captureSensors.release() }
    }
    Box(modifier.fillMaxSize()) {
        AndroidView(factory = { c ->
            PreviewView(c).also { pv ->
                val future = ProcessCameraProvider.getInstance(c)
                future.addListener({
                    val provider = future.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                    provider.unbindAll()
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                }, ContextCompat.getMainExecutor(c))
            }
        }, modifier = Modifier.fillMaxSize())
        // Cerrar, arriba a la izquierda, sobre un fondo oscuro para que se vea con cualquier imagen.
        FilledIconButton(
            onClick = { nav.navigateUp() },
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.55f), contentColor = Color.White),
        ) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cerrar)) }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            error?.let {
                Surface(color = Color.Black.copy(alpha = 0.7f), shape = MaterialTheme.shapes.small, modifier = Modifier.padding(bottom = 12.dp)) {
                    Text(it, color = Color.White, modifier = Modifier.padding(8.dp))
                }
            }
            // Obturador circular de 72 dp con borde blanco; se desactiva mientras guarda.
            FilledIconButton(
                enabled = !saving,
                onClick = {
                    saving = true; error = null
                    val f = container.photos.newCaptureFile()
                    container.captureSensors.markCapture(f.absolutePath)
                    capture.takePicture(
                        ImageCapture.OutputFileOptions.Builder(f).build(),
                        ContextCompat.getMainExecutor(ctx),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                                nav.previousBackStackEntry?.savedStateHandle?.set("photoPath", f.absolutePath)
                                nav.popBackStack()
                            }
                            override fun onError(e: ImageCaptureException) { error = e.message; saving = false }
                        },
                    )
                },
                modifier = Modifier.size(72.dp).border(4.dp, Color.White, CircleShape),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.9f), contentColor = Color.Black,
                    disabledContainerColor = Color.Gray, disabledContentColor = Color.DarkGray,
                ),
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(28.dp), color = Color.Black, strokeWidth = 3.dp)
                else Icon(Icons.Filled.PhotoCamera, contentDescription = stringResource(R.string.camara_tomar), modifier = Modifier.size(32.dp))
            }
        }
    }
}
