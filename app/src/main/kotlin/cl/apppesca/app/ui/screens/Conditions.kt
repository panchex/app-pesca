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

/** Tarjeta grande de marea: altura ahora, sube o baja, curva de 24 h y próxima pleamar o bajamar. */
@Composable
fun TideHeroCard(tide: TideUi, time: ChileTime, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.marea_titulo), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            when (tide) {
                TideUi.Loading -> { Skeleton(48.dp); Skeleton(160.dp) }
                TideUi.NoTide -> Text(stringResource(R.string.marea_sin_marea), style = MaterialTheme.typography.bodyLarge)
                TideUi.NoStation -> Text(stringResource(R.string.marea_sin_estacion), style = MaterialTheme.typography.bodyLarge)
                is TideUi.Failed -> Text(tide.message, color = MaterialTheme.colorScheme.error)
                is TideUi.Ready -> TideHeroContent(tide.view, time)
            }
        }
    }
}

@Composable
private fun TideHeroContent(v: TideView, time: ChileTime) {
    if (v.status != DataStatus.REAL) WarningBanner(v.label ?: stringResource(R.string.marea_no_real), Modifier)
    val rising = v.state.trend == TideTrend.SUBIENDO
    val trendText = stringResource(if (rising) R.string.marea_subiendo else R.string.marea_bajando)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${fmt(v.displayHeightM)} m", style = MaterialTheme.typography.displaySmall)
        Icon(
            if (rising) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
            contentDescription = trendText, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp),
        )
        Column {
            Text(trendText, style = MaterialTheme.typography.titleMedium)
            Text("${fmt(abs(v.state.rateCmPerHour), 0)} cm/h", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    v.next.firstOrNull()?.let { (e, h) ->
        val mins = ((e.timeMs - v.state.timeMs) / 60_000L).coerceAtLeast(0)
        val name = stringResource(if (e.type == ExtremeType.HIGH) R.string.marea_pleamar else R.string.marea_bajamar)
        Text(
            stringResource(R.string.marea_proxima_en, name, time.formatTime(e.timeMs), mins / 60, mins % 60, fmt(h)),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    TideChart(v, time, Modifier.fillMaxWidth().height(160.dp))
}

/**
 * Curva de marea de 24 h. El punto "ahora" se ubica por la hora real de la serie,
 * con relleno degradado, horas cada 6 h y marcas de pleamar y bajamar.
 */
@Composable
fun TideChart(v: TideView, time: ChileTime, modifier: Modifier) {
    val pts = v.series
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val nowColor = MaterialTheme.colorScheme.tertiary
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val desc = stringResource(R.string.marea_grafico_desc)
    Canvas(modifier.semantics { contentDescription = desc }) {
        if (pts.size < 2) return@Canvas
        val t0 = pts.first().timeMs; val t1 = pts.last().timeMs
        val span = (t1 - t0).coerceAtLeast(1L).toFloat()
        val minH = pts.minOf { it.heightM }; val maxH = pts.maxOf { it.heightM }
        val hSpan = (maxH - minH).takeIf { it > 0 } ?: 1.0
        val bottomPad = 22.dp.toPx(); val topPad = 8.dp.toPx()
        val plotH = size.height - bottomPad - topPad
        fun x(t: Long) = size.width * (t - t0) / span
        fun y(h: Double) = topPad + (plotH * (1 - (h - minH) / hSpan)).toFloat()
        fun yAt(t: Long): Float {
            val i = pts.indexOfFirst { it.timeMs >= t }.let { if (it <= 0) 1 else it }
            val a = pts[i - 1]; val b = pts[i]
            val f = ((t - a.timeMs).toDouble() / (b.timeMs - a.timeMs).coerceAtLeast(1)).coerceIn(0.0, 1.0)
            return y(a.heightM + (b.heightM - a.heightM) * f)
        }

        val line = Path()
        pts.forEachIndexed { i, p -> if (i == 0) line.moveTo(x(p.timeMs), y(p.heightM)) else line.lineTo(x(p.timeMs), y(p.heightM)) }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, topPad + plotH); lineTo(0f, topPad + plotH); close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.20f), color.copy(alpha = 0.02f)), startY = topPad, endY = topPad + plotH))
        drawPath(line, color, style = Stroke(width = 3.dp.toPx()))

        // Horas cada 6 h (redondeadas a la hora local)
        val paint = android.graphics.Paint().apply { this.color = label; textSize = 11.dp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        var tick = t0 + (3_600_000L - (t0 % 3_600_000L)) % 3_600_000L
        while (tick <= t1) {
            if (time.localHour(tick) % 6 == 0) {
                val tx = x(tick)
                drawLine(axis.copy(alpha = 0.25f), Offset(tx, topPad), Offset(tx, topPad + plotH), strokeWidth = 1.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText(time.formatTime(tick), tx.coerceIn(16.dp.toPx(), size.width - 16.dp.toPx()), size.height - 4.dp.toPx(), paint)
            }
            tick += 3_600_000L
        }

        // Pleamar y bajamar dentro del gráfico
        v.next.forEach { (e, _) ->
            if (e.timeMs in t0..t1) {
                val c = Offset(x(e.timeMs), yAt(e.timeMs))
                drawCircle(surface, radius = 6.dp.toPx(), center = c)
                drawCircle(color, radius = 4.dp.toPx(), center = c)
            }
        }

        // Ahora: línea y punto según la hora real
        val now = v.state.timeMs
        if (now in t0..t1) {
            val nx = x(now)
            drawLine(nowColor.copy(alpha = 0.6f), Offset(nx, topPad), Offset(nx, topPad + plotH), strokeWidth = 2.dp.toPx())
            drawCircle(surface, radius = 8.dp.toPx(), center = Offset(nx, yAt(now)))
            drawCircle(nowColor, radius = 6.dp.toPx(), center = Offset(nx, yAt(now)))
        }
    }
}

/** Tres tarjetas chicas: viento con flecha, oleaje y luna. */
@Composable
fun ConditionTiles(weather: WeatherUi, moon: MoonIllumination?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val h = (weather as? WeatherUi.Ready)?.result?.let { WeatherMath.nearestHour(it.hourly, System.currentTimeMillis()) }
        Tile(stringResource(R.string.clima_viento), Modifier.weight(1f)) {
            when {
                weather is WeatherUi.Loading -> Skeleton(40.dp)
                h?.windKmh != null -> {
                    val compass = WeatherMath.compassPoint(h.windDirDeg)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(h.windKmh!!, 0), style = MaterialTheme.typography.headlineSmall)
                        h.windDirDeg?.let { d ->
                            // La flecha apunta hacia donde va el viento (viene de "compass").
                            Icon(
                                Icons.Filled.Navigation, contentDescription = stringResource(R.string.clima_viento_desde, compass),
                                modifier = Modifier.padding(start = 4.dp).size(22.dp).rotate((d + 180).toFloat()),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text("km/h · $compass", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reintentar)) }
            }
        }
        Tile(stringResource(R.string.clima_oleaje), Modifier.weight(1f)) {
            when {
                weather is WeatherUi.Loading -> Skeleton(40.dp)
                h?.waveM != null -> {
                    Text("${fmt(h.waveM!!, 1)} m", style = MaterialTheme.typography.headlineSmall)
                    Text(h.wavePeriodS?.let { "${fmt(it, 0)} s" } ?: "–", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Text("–", style = MaterialTheme.typography.headlineSmall)
            }
        }
        Tile(stringResource(R.string.astro_luna), Modifier.weight(1f)) {
            if (moon == null) Skeleton(40.dp) else {
                Text("${fmt(moon.illuminationPct, 0)} %", style = MaterialTheme.typography.headlineSmall)
                Text(moonName(moon.phaseName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@Composable
private fun Tile(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    Card(modifier.heightIn(min = 104.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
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
