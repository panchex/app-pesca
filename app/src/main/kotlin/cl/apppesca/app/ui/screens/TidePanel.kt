package cl.apppesca.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Water
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cl.apppesca.app.R
import cl.apppesca.app.ui.LabelValue
import cl.apppesca.app.ui.WarnColor
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.vm.TideUi
import cl.apppesca.app.vm.TideView
import cl.apppesca.app.vm.WeatherUi
import cl.apppesca.core.astro.MoonIllumination
import cl.apppesca.core.astro.SunTimes
import cl.apppesca.core.tides.DataStatus
import cl.apppesca.core.tides.ExtremeType
import cl.apppesca.core.tides.PrecisionLevel
import cl.apppesca.core.tides.TideExtreme
import cl.apppesca.core.time.ChileTime
import cl.apppesca.core.weather.HourlyWeather
import cl.apppesca.core.weather.WeatherMath
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

private const val HOUR = 3_600_000L

/**
 * Tarjeta de marea: hoy, mañana o pasado; la lectura de arriba sigue al dedo sobre la curva
 * (o marca "ahora"); barra de avance entre la marea anterior y la siguiente; pleamares y bajamares del
 * día en una fila; detalle técnico (fuerza, precisión, estación) plegado al final.
 */
@Composable
fun TideHeroCard(tide: TideUi, time: ChileTime, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tide) {
                TideUi.Loading -> { CardTitle(Icons.Filled.Waves, stringResource(R.string.marea_titulo)); Skeleton(48.dp); Skeleton(160.dp) }
                TideUi.NoTide -> { CardTitle(Icons.Filled.Waves, stringResource(R.string.marea_titulo)); Text(stringResource(R.string.marea_sin_marea), style = MaterialTheme.typography.bodyLarge) }
                TideUi.NoStation -> { CardTitle(Icons.Filled.Waves, stringResource(R.string.marea_titulo)); Text(stringResource(R.string.marea_sin_estacion), style = MaterialTheme.typography.bodyLarge) }
                is TideUi.Failed -> { CardTitle(Icons.Filled.Waves, stringResource(R.string.marea_titulo)); Text(tide.message, color = MaterialTheme.colorScheme.error) }
                is TideUi.Ready -> TideContent(tide.view, time)
            }
        }
    }
}

@Composable
private fun CardTitle(icon: ImageVector, text: String, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        trailing()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TideContent(v: TideView, time: ChileTime) {
    val now = v.state.timeMs
    val days = if (v.dayBounds.size >= 2) v.dayBounds.size - 1 else 0
    var day by rememberSaveable { mutableStateOf(0) }
    var picked by rememberSaveable(day) { mutableStateOf<Long?>(null) }
    val d0 = v.dayBounds.getOrNull(day) ?: (now - 3 * HOUR)
    val d1 = v.dayBounds.getOrNull(day + 1) ?: (now + 21 * HOUR)
    // Sin toque: "ahora" en hoy; en otro día, la misma hora del reloj.
    val sel = (picked ?: if (day == 0) now else d0 + (now - (v.dayBounds.firstOrNull() ?: now))).coerceIn(d0, d1 - 1)
    val isNow = picked == null && day == 0

    CardTitle(Icons.Filled.Waves, stringResource(R.string.marea_titulo)) {
        if (picked != null) TextButton(onClick = { picked = null }, modifier = Modifier.heightIn(min = 40.dp)) {
            Text(stringResource(if (day == 0) R.string.marea_volver_ahora else R.string.marea_soltar))
        }
    }
    if (v.status != DataStatus.REAL) WarningBanner(v.label ?: stringResource(R.string.marea_no_real), Modifier)

    if (days > 1) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        (0 until days).forEach { i ->
            SegmentedButton(
                selected = day == i,
                onClick = { day = i },
                shape = SegmentedButtonDefaults.itemShape(i, days),
                label = { Text(dayLabel(i, v.dayBounds[i], time), maxLines = 1) },
            )
        }
    }

    TideReadout(v, time, sel, isNow)
    TideChart(
        v, time, d0, d1, sel, now,
        onPick = { picked = it },
        modifier = Modifier.fillMaxWidth().height(170.dp),
    )
    Text(
        stringResource(R.string.marea_toca_curva),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ExtremesRow(v.extremes.filter { it.first.timeMs in d0 until d1 }, time, now, sel)
    TideDetails(v)
}

@Composable
private fun dayLabel(i: Int, start: Long, time: ChileTime): String = when (i) {
    0 -> stringResource(R.string.marea_hoy)
    1 -> stringResource(R.string.marea_manana)
    else -> time.localDate(start).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("es-CL"))
        .replaceFirstChar { it.uppercase() } + " " + time.localDate(start).dayOfMonth
}

/** Altura grande en el instante elegido, si sube o baja y a qué ritmo, y cuánto falta para el cambio. */
@Composable
private fun TideReadout(v: TideView, time: ChileTime, sel: Long, isNow: Boolean) {
    val h = if (isNow) v.displayHeightM else v.heightAt(sel)
    val rate = if (isNow) v.state.rateCmPerHour else v.rateAt(sel)
    val (prev, next) = v.around(sel)
    val rising = next?.first?.type == ExtremeType.HIGH || (next == null && (rate ?: 0.0) > 0)
    val trendText = stringResource(if (rising) R.string.marea_subiendo else R.string.marea_bajando)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                if (isNow) stringResource(R.string.marea_ahora) else time.formatTime(sel),
                style = MaterialTheme.typography.labelLarge,
                color = if (isNow) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(h?.let { "${fmt(it)} m" } ?: "–", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
                Icon(
                    if (rising) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                    contentDescription = trendText, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(trendText, style = MaterialTheme.typography.titleMedium)
            rate?.let { Text("${fmt(abs(it), 0)} cm/h", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    // Avance entre la marea anterior y la siguiente.
    if (prev != null && next != null) {
        val span = (next.first.timeMs - prev.first.timeMs).coerceAtLeast(1L)
        val f = ((sel - prev.first.timeMs).toFloat() / span).coerceIn(0f, 1f)
        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
        val name = extremeName(next.first.type)
        val mins = ((next.first.timeMs - sel) / 60_000L).coerceAtLeast(0)
        Row(Modifier.fillMaxWidth()) {
            Text(
                "${extremeName(prev.first.type)} ${time.formatTime(prev.first.timeMs)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.marea_falta, name, (mins / 60).toInt(), (mins % 60).toInt(), fmt(next.second)),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun extremeName(t: ExtremeType) = stringResource(if (t == ExtremeType.HIGH) R.string.marea_pleamar else R.string.marea_bajamar)

/**
 * Curva de un día local (00 a 24 h), con la misma escala vertical para los tres días.
 * Tocar o arrastrar elige la hora; la línea fina marca "ahora" si cae en el día.
 */
@Composable
private fun TideChart(
    v: TideView, time: ChileTime, d0: Long, d1: Long, sel: Long, now: Long,
    onPick: (Long) -> Unit, modifier: Modifier,
) {
    val pts = remember(v, d0) { v.series.filter { it.timeMs in (d0 - 15 * 60_000L)..(d1 + 15 * 60_000L) } }
    val minH = remember(v) { v.series.minOfOrNull { it.heightM } ?: 0.0 }
    val maxH = remember(v) { v.series.maxOfOrNull { it.heightM } ?: 1.0 }
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val nowColor = MaterialTheme.colorScheme.tertiary
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val desc = stringResource(R.string.marea_grafico_desc)
    val span = (d1 - d0).coerceAtLeast(1L).toFloat()
    fun toTime(x: Float, w: Float) = d0 + ((x / w).coerceIn(0f, 1f) * span).toLong()

    Canvas(
        modifier
            .semantics { contentDescription = desc }
            .pointerInput(d0) { detectTapGestures { o -> onPick(toTime(o.x, size.width.toFloat())) } }
            .pointerInput(d0) { detectHorizontalDragGestures { change, _ -> onPick(toTime(change.position.x, size.width.toFloat())) } },
    ) {
        if (pts.size < 2) return@Canvas
        val hSpan = (maxH - minH).takeIf { it > 0 } ?: 1.0
        val bottomPad = 20.dp.toPx(); val topPad = 10.dp.toPx()
        val plotH = size.height - bottomPad - topPad
        fun x(t: Long) = size.width * (t - d0) / span
        fun y(h: Double) = topPad + (plotH * (1 - (h - minH) / hSpan)).toFloat()
        fun yAt(t: Long): Float = y(v.heightAt(t) ?: pts.first().heightM)

        val line = Path()
        pts.forEachIndexed { i, p -> if (i == 0) line.moveTo(x(p.timeMs), y(p.heightM)) else line.lineTo(x(p.timeMs), y(p.heightM)) }
        val fill = Path().apply { addPath(line); lineTo(x(pts.last().timeMs), topPad + plotH); lineTo(x(pts.first().timeMs), topPad + plotH); close() }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0.02f)), startY = topPad, endY = topPad + plotH))
        drawPath(line, color, style = Stroke(width = 3.dp.toPx()))

        // 00, 06, 12, 18 h
        val paint = android.graphics.Paint().apply { this.color = label; textSize = 11.dp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        var tick = d0
        while (tick < d1) {
            if (time.localHour(tick) % 6 == 0) {
                val tx = x(tick)
                drawLine(axis.copy(alpha = 0.18f), Offset(tx, topPad), Offset(tx, topPad + plotH), strokeWidth = 1.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText(time.formatTime(tick), tx.coerceIn(16.dp.toPx(), size.width - 16.dp.toPx()), size.height - 4.dp.toPx(), paint)
            }
            tick += HOUR
        }

        // Pleamar y bajamar
        v.extremes.forEach { (e, _) ->
            if (e.timeMs in d0 until d1) {
                val c = Offset(x(e.timeMs), yAt(e.timeMs))
                drawCircle(surface, radius = 6.dp.toPx(), center = c)
                drawCircle(color, radius = 4.dp.toPx(), center = c)
            }
        }

        if (now in d0 until d1) {
            val nx = x(now)
            drawLine(nowColor.copy(alpha = 0.45f), Offset(nx, topPad), Offset(nx, topPad + plotH), strokeWidth = 1.5.dp.toPx())
        }
        // Hora elegida (o ahora)
        val sx = x(sel)
        drawLine(color.copy(alpha = 0.7f), Offset(sx, topPad), Offset(sx, topPad + plotH), strokeWidth = 2.dp.toPx())
        drawCircle(surface, radius = 9.dp.toPx(), center = Offset(sx, yAt(sel)))
        drawCircle(if (sel == now) nowColor else color, radius = 7.dp.toPx(), center = Offset(sx, yAt(sel)))
    }
}

/** Pleamares y bajamares del día elegido, una columna por cambio. Las que ya pasaron, atenuadas. */
@Composable
private fun ExtremesRow(list: List<Pair<TideExtreme, Double>>, time: ChileTime, now: Long, sel: Long) {
    if (list.isEmpty()) return
    val nextAfterSel = list.firstOrNull { it.first.timeMs > sel }?.first?.timeMs
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { (e, h) ->
            val high = e.type == ExtremeType.HIGH
            val past = e.timeMs < now
            val focus = e.timeMs == nextAfterSel
            Surface(
                Modifier.weight(1f),
                shape = MaterialTheme.shapes.small,
                color = if (focus) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    Modifier.padding(vertical = 8.dp, horizontal = 4.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val alpha = if (past) 0.5f else 1f
                    Icon(
                        if (high) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                        contentDescription = extremeName(e.type),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha), modifier = Modifier.size(18.dp),
                    )
                    Text(time.formatTime(e.timeMs), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
                    Text("${fmt(h, 1)} m", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
                }
            }
        }
    }
}

/** Fuerza, precisión y estación: una línea, que se abre con el detalle. */
@Composable
private fun TideDetails(v: TideView) {
    var open by rememberSaveable { mutableStateOf(false) }
    val precisionText = stringResource(
        when (v.precision.level) {
            PrecisionLevel.ALTA -> R.string.precision_alta
            PrecisionLevel.MEDIA -> R.string.precision_media
            PrecisionLevel.BAJA -> R.string.precision_baja
            PrecisionLevel.MUY_BAJA -> R.string.precision_muy_baja
            PrecisionLevel.AJUSTADA -> R.string.precision_ajustada
        },
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(MaterialTheme.shapes.small).clickable { open = !open },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.marea_resumen, fmt(v.state.cycleRangeM, 1), precisionText),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
        Icon(
            if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = stringResource(if (open) R.string.ocultar else R.string.mostrar),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabelValue(stringResource(R.string.marea_fuerza), "${fmt(v.state.cycleRangeM)} m · ${fmt(abs(v.state.rateCmPerHour), 0)} cm/h")
        LabelValue(stringResource(R.string.marea_precision), stringResource(R.string.marea_precision_km, precisionText, fmt(v.precision.distanceKm, 0)))
        Text(stringResource(R.string.marea_fuente, v.stationName, v.datumLabel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Cuatro datos de ahora, cada uno con su ícono: viento (flecha hacia donde sopla y ráfagas), oleaje,
 * luna (dibujada según la fase) y luz del día.
 */
@Composable
fun ConditionTiles(
    weather: WeatherUi, moon: MoonIllumination?, onRetry: () -> Unit, modifier: Modifier = Modifier,
    sun: SunTimes? = null, marine: Boolean = true, time: ChileTime? = null,
) {
    val h = (weather as? WeatherUi.Ready)?.result?.let { WeatherMath.nearestHour(it.hourly, System.currentTimeMillis()) }
    val loading = weather is WeatherUi.Loading
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoTile(
                Modifier.weight(1f).fillMaxHeight(), { TileIcon(Icons.Filled.Air) }, stringResource(R.string.clima_viento), loading,
                value = h?.windKmh?.let { "${fmt(it, 0)} km/h" },
                sub = h?.let { x ->
                    val compass = WeatherMath.compassPoint(x.windDirDeg)
                    listOfNotNull(x.gustKmh?.let { stringResource(R.string.clima_rafagas_val, fmt(it, 0)) }, stringResource(R.string.clima_del, compass)).joinToString(" · ")
                },
                trailing = h?.windDirDeg?.let { d ->
                    val kmh = h?.windKmh
                    @Composable {
                        Icon(
                            Icons.Filled.Navigation, contentDescription = stringResource(R.string.clima_viento_desde, WeatherMath.compassPoint(d)),
                            modifier = Modifier.size(20.dp).rotate((d + 180).toFloat()), tint = windColor(kmh),
                        )
                    }
                },
                valueColor = windColor(h?.windKmh),
                onRetry = if (weather is WeatherUi.Failed) onRetry else null,
            )
            InfoTile(
                Modifier.weight(1f).fillMaxHeight(), { TileIcon(Icons.Filled.Waves) }, stringResource(R.string.clima_oleaje), loading && marine,
                value = if (!marine) stringResource(R.string.clima_no_aplica) else h?.waveM?.let { "${fmt(it, 1)} m" },
                sub = if (!marine) stringResource(R.string.clima_solo_mar) else h?.wavePeriodS?.let { stringResource(R.string.clima_periodo, fmt(it, 0)) },
            )
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoTile(
                Modifier.weight(1f).fillMaxHeight(), { if (moon != null) MoonIcon(moon.phase, 20.dp) else TileIcon(Icons.Filled.Water) },
                stringResource(R.string.astro_luna), moon == null,
                value = moon?.let { "${fmt(it.illuminationPct, 0)} %" },
                sub = moon?.let { moonName(it.phaseName) },
            )
            val rise = sun?.sunrise
            val set = sun?.sunset
            if (sun != null && time != null) InfoTile(
                Modifier.weight(1f).fillMaxHeight(), { TileIcon(Icons.Filled.WbTwilight) }, stringResource(R.string.astro_sol), false,
                value = "${rise?.let { time.formatTime(it) } ?: "–"}–${set?.let { time.formatTime(it) } ?: "–"}",
                sub = if (rise != null && set != null) {
                    val m = (set - rise) / 60_000L
                    stringResource(R.string.astro_luz, (m / 60).toInt(), (m % 60).toInt())
                } else null,
            ) else Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun windColor(kmh: Double?): Color = when {
    kmh == null -> MaterialTheme.colorScheme.onSurface
    kmh >= 45 -> MaterialTheme.colorScheme.error
    kmh >= 30 -> WarnColor
    else -> MaterialTheme.colorScheme.onSurface
}

@Composable
private fun TileIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
}

@Composable
private fun InfoTile(
    modifier: Modifier, icon: @Composable () -> Unit, title: String, loading: Boolean,
    value: String?, sub: String?, trailing: (@Composable () -> Unit)? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface, onRetry: (() -> Unit)? = null,
) {
    // Ícono y título arriba, valor abajo con todo el ancho: los cuatro cuadros quedan alineados.
    Card(modifier.heightIn(min = 96.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) { icon() }
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
                trailing?.takeIf { value != null && !loading }?.invoke()
            }
            when {
                loading -> Skeleton(24.dp)
                value != null -> Text(
                    value, style = if (value.length > 9) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = valueColor, maxLines = 1, softWrap = false,
                )
                onRetry != null -> TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 40.dp)) { Text(stringResource(R.string.reintentar)) }
                else -> Text("–", style = MaterialTheme.typography.titleLarge)
            }
            if (!loading && sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

/**
 * Luna dibujada según la fase (0 nueva, 0,5 llena). Vista desde el hemisferio sur: creciente iluminada
 * a la izquierda.
 */
@Composable
fun MoonIcon(phase: Double, size: Dp, modifier: Modifier = Modifier) {
    val lit = Color(0xFFF2E6B8)
    val dark = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = Offset(this.size.width / 2, this.size.height / 2)
        drawCircle(dark, r, c)
        val p = ((phase % 1.0) + 1.0) % 1.0
        val waxing = p < 0.5
        val k = cos(2 * PI * p) // 1 nueva, -1 llena
        val rx = (r * abs(k)).toFloat()
        val circle = Rect(c.x - r, c.y - r, c.x + r, c.y + r)
        val ellipse = Rect(c.x - rx, c.y - r, c.x + rx, c.y + r)
        val crescent = k > 0 // menos de la mitad iluminada
        val path = Path()
        if (waxing) {
            // Semicírculo izquierdo de abajo hacia arriba y terminador de vuelta.
            path.arcTo(circle, 90f, 180f, true)
            path.arcTo(ellipse, 270f, if (crescent) -180f else 180f, false)
        } else {
            path.arcTo(circle, 270f, 180f, true)
            path.arcTo(ellipse, 90f, if (crescent) -180f else 180f, false)
        }
        path.close()
        drawPath(path, lit)
        drawCircle(lit.copy(alpha = 0.5f), r, c, style = Stroke(1.dp.toPx()))
    }
}

/**
 * Próximas 24 horas en columnas: hora, viento con flecha y ráfaga, oleaje y altura de la marea.
 * Se desliza hacia el lado; la hora actual va resaltada.
 */
@Composable
fun HourlyStrip(weather: WeatherUi, tide: TideUi, time: ChileTime, marine: Boolean, modifier: Modifier = Modifier) {
    val r = (weather as? WeatherUi.Ready)?.result ?: return
    val now = System.currentTimeMillis()
    val hours: List<HourlyWeather> = remember(r) { r.hourly.filter { it.timeMs >= now - 30 * 60_000L }.take(24) }
    if (hours.isEmpty()) return
    val tv = (tide as? TideUi.Ready)?.view
    val showWave = marine && hours.any { it.waveM != null }
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.padding(horizontal = 16.dp)) { CardTitle(Icons.Filled.Air, stringResource(R.string.horas_titulo)) }
            if (r.stale) WarningBanner(stringResource(R.string.clima_viejo, time.formatDateTime(r.fetchedAt)), Modifier.padding(horizontal = 16.dp))
            Row {
                // Leyenda fija a la izquierda
                Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 22.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    LegendIcon(Icons.Filled.Air, stringResource(R.string.horas_viento))
                    LegendIcon(Icons.Filled.Navigation, stringResource(R.string.horas_rafaga), alpha = 0f)
                    if (showWave) LegendIcon(Icons.Filled.Waves, stringResource(R.string.horas_oleaje))
                    if (tv != null) LegendIcon(Icons.Filled.Water, stringResource(R.string.horas_marea))
                }
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(hours, key = { it.timeMs }) { hw ->
                        val current = abs(hw.timeMs - now) < 30 * 60_000L
                        Column(
                            Modifier.width(52.dp).clip(MaterialTheme.shapes.small)
                                .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                if (current) stringResource(R.string.marea_ahora) else "%02d".format(time.localHour(hw.timeMs)),
                                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.height(18.dp),
                            )
                            Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(hw.windKmh?.let { fmt(it, 0) } ?: "–", style = MaterialTheme.typography.titleSmall, color = windColor(hw.windKmh))
                                hw.windDirDeg?.let { d ->
                                    Icon(Icons.Filled.Navigation, contentDescription = null, modifier = Modifier.size(14.dp).rotate((d + 180).toFloat()), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Text(hw.gustKmh?.let { fmt(it, 0) } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(28.dp).padding(top = 4.dp))
                            if (showWave) Text(hw.waveM?.let { fmt(it, 1) } ?: "–", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.height(28.dp).padding(top = 4.dp))
                            if (tv != null) Text(tv.heightAt(hw.timeMs)?.let { fmt(it, 1) } ?: "–", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.height(28.dp).padding(top = 4.dp))
                        }
                    }
                }
            }
            Text(
                r.attribution, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun LegendIcon(icon: ImageVector, desc: String, alpha: Float = 1f) {
    Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) {
        if (alpha > 0f) Icon(icon, contentDescription = desc, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        else Text(stringResource(R.string.horas_raf_corto), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pastilla con ícono y texto (tipo de agua, lugar). */
@Composable
fun InfoPill(icon: ImageVector, text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
        }
    }
}
