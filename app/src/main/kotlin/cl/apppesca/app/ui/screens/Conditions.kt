package cl.apppesca.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cl.apppesca.app.R
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.WarnColor
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.vm.TideUi
import cl.apppesca.app.vm.TideView
import cl.apppesca.app.vm.WeatherUi
import cl.apppesca.core.astro.MoonIllumination
import cl.apppesca.core.model.Catch
import cl.apppesca.core.tides.DataStatus
import cl.apppesca.core.tides.ExtremeType
import cl.apppesca.core.tides.TideTrend
import cl.apppesca.core.time.ChileTime
import cl.apppesca.core.weather.WeatherMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * Avisos de seguridad (marea es predicción, acceso, etc.) en un solo recuadro plegable por pantalla.
 * Cerrado muestra el título con ícono; abierto, cada aviso en bodyMedium con buen contraste.
 */
@Composable
fun SafetyNotes(texts: List<String>, modifier: Modifier = Modifier, startOpen: Boolean = false) {
    if (texts.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(startOpen) }
    Surface(modifier.fillMaxWidth(), color = WarnColor.copy(alpha = 0.10f), shape = MaterialTheme.shapes.medium) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = !open }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = WarnColor, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.avisos_titulo, texts.size),
                    color = WarnColor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(if (open) R.string.ocultar else R.string.mostrar),
                    tint = WarnColor,
                )
            }
            if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                texts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
}

/** Bloque gris mientras carga (en vez de "Cargando…"). */
@Composable
fun Skeleton(height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(height).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .semantics { contentDescription = "…" },
    )
}

private val thumbCache = LruCache<String, Bitmap>(48)

/** Miniatura de la foto de una captura (o ícono si no tiene). Se lee en segundo plano y se guarda en memoria. */
@Composable
fun CatchThumb(k: Catch, size: Dp, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    val c = LocalContainer.current
    val bmp by produceState(k.photoId?.let { thumbCache.get(it) }, k.photoId) {
        val id = k.photoId ?: return@produceState
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file: File = c.repo.photo(id)?.let { c.photos.file(it.fileName) } ?: return@runCatching null
                decodeThumb(file, 256)?.also { thumbCache.put(id, it) }
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(corner)
    Box(
        modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        else Icon(Icons.Filled.Phishing, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Decodifica reduciendo hasta que el lado menor quede cerca de [target] px. */
fun decodeThumb(file: File, target: Int): Bitmap? {
    if (!file.exists()) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, o)
    var sample = 1
    val minSide = minOf(o.outWidth, o.outHeight)
    while (minSide / (sample * 2) >= target) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}
