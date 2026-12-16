package cl.apppesca.app.ui.screens

import androidx.compose.ui.graphics.luminance
import android.graphics.PointF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Button
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import cl.apppesca.app.ui.LocalMessage
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.platform.OnlineMap
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.vm.SpotsViewModel
import cl.apppesca.core.maps.MapStyle
import cl.apppesca.core.model.Spot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale

private const val SRC = "mis-spots"
private const val LAYER = "mis-spots-capa"
private const val PIN_MAR = "#006B5C"
private const val PIN_LAGO = "#0B6687"
private const val PIN_RIO = "#6B4FA0"
private const val YO_SRC = "yo"
private const val YO_HALO = "yo-halo"
private const val YO_PUNTO = "yo-punto"
private const val YO_COLOR = "#1A73E8"

/** Tu posición como GeoJSON. Igual que los spots, se queda en el mapa del teléfono. */
private fun meGeoJson(lat: Double?, lon: Double?): String =
    if (lat == null || lon == null) "{\"type\":\"FeatureCollection\",\"features\":[]}"
    else String.format(Locale.ROOT, "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%.6f,%.6f]},\"properties\":{}}", lon, lat)

/** GeoJSON de los spots. Se queda en el motor de mapas local: nunca se envía a la red. */
private fun spotsGeoJson(spots: List<Spot>): String = spots.joinToString(",", "{\"type\":\"FeatureCollection\",\"features\":[", "]}") { s ->
    val name = JsonPrimitive(s.name).toString()
    val id = JsonPrimitive(s.id).toString()
    String.format(Locale.ROOT, "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%.6f,%.6f]},\"properties\":{\"id\":%s,\"name\":%s,\"agua\":\"%s\"}}", s.lon, s.lat, id, name, s.waterType.name)
}

/** Estilo vacío (solo fondo) si no hay nada más que mostrar. */
private fun emptyStyle(dark: Boolean) =
    """{"version":8,"sources":{},"layers":[{"id":"fondo","type":"background","paint":{"background-color":"${if (dark) "#10161d" else "#f2efe9"}"}}]}"""

/**
 * Mapa principal.
 * - Con "mapa en línea" activo: OpenFreeMap (si hay zonas descargadas, se usan desde el teléfono).
 * - Con "mapa en línea" apagado: solo lo descargado, sin pedir nada a la red.
 * - Si el estilo no carga (sin red y sin descargas): mapa base liviano incluido en la app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(nav: NavController, settings: UiSettings) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val vm = appViewModel { SpotsViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    // Último punto conocido de "Dónde estoy". Solo vive en la pantalla y en el mapa local.
    var meLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var meLon by rememberSaveable { mutableStateOf<Double?>(null) }
    val message = LocalMessage.current
    val noFix = stringResource(R.string.map_sin_ubicacion)
    val zones by c.offlineMaps.zones.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { c.offlineMaps.refresh() }

    val hasDownloads = zones.values.any { it.complete }
    val wantStyleUrl = settings.onlineMap || hasDownloads
    var failed by remember { mutableStateOf(false) }
    val useFallback = failed || !wantStyleUrl

    // Sin red o con el mapa en línea apagado: mapa base del APK más las provincias bajadas del servidor.
    val serverZones by c.serverMaps.zones.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { c.serverMaps.refresh() }
    val localFiles by produceState(emptyList<java.io.File>(), serverZones) {
        value = withContext(Dispatchers.IO) { listOfNotNull(c.baseMap.file()) + c.serverMaps.completedFiles() }
    }
    val attribution = when {
        !useFallback -> OnlineMap.ATTRIBUTION
        localFiles.isNotEmpty() -> c.baseMap.info?.attribution ?: "© colaboradores de OpenStreetMap"
        else -> ""
    }
    val darkMap = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fallbackJson = remember(localFiles, darkMap) {
        if (localFiles.isEmpty()) emptyStyle(darkMap)
        else MapStyle.forLocalFiles(localFiles.map { it.absolutePath }, c.baseMap.info?.attribution ?: "© colaboradores de OpenStreetMap", darkMap)
    }

    val mapView = remember {
        OnlineMap.init(ctx)
        MapView(ctx).apply { onCreate(null) }
    }
    val holder = remember { arrayOfNulls<MapLibreMap>(1) }

    DisposableEffect(settings.onlineMap) {
        OnlineMap.allowNetwork(settings.onlineMap)
        onDispose { OnlineMap.allowNetwork(true) }
    }

    DisposableEffect(lifecycle) {
        val failListener = MapView.OnDidFailLoadingMapListener { failed = true }
        mapView.addOnDidFailLoadingMapListener(failListener)
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.removeOnDidFailLoadingMapListener(failListener)
            mapView.onDestroy()
        }
    }

    fun addMe(style: Style) {
        style.addSource(GeoJsonSource(YO_SRC, meGeoJson(meLat, meLon)))
        style.addLayer(
            CircleLayer(YO_HALO, YO_SRC).withProperties(
                PropertyFactory.circleRadius(18f),
                PropertyFactory.circleColor(YO_COLOR),
                PropertyFactory.circleOpacity(0.18f),
            ),
        )
        style.addLayer(
            CircleLayer(YO_PUNTO, YO_SRC).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(YO_COLOR),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
            ),
        )
    }

    fun addSpots(style: Style) {
        style.addSource(GeoJsonSource(SRC, spotsGeoJson(spots)))
        style.addLayer(
            CircleLayer(LAYER, SRC).withProperties(
                PropertyFactory.circleRadius(10f),
                // Color por tipo de agua (mar, lago, río), con borde blanco para verse sobre cualquier fondo.
                PropertyFactory.circleColor(
                    Expression.match(
                        Expression.get("agua"), Expression.literal(PIN_MAR),
                        Expression.stop("LAGO", PIN_LAGO), Expression.stop("RIO", PIN_RIO),
                    ),
                ),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
            ),
        )
    }

    LaunchedEffect(useFallback, fallbackJson) {
        mapView.getMapAsync { map ->
            if (holder[0] == null) {
                holder[0] = map
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-41.47, -72.94), 7.0))
                fun spotAt(p: LatLng): String? {
                    val pt: PointF = map.projection.toScreenLocation(p)
                    // Un poco de margen alrededor del dedo para que el pin sea fácil de tocar.
                    val box = android.graphics.RectF(pt.x - 24f, pt.y - 24f, pt.x + 24f, pt.y + 24f)
                    return map.queryRenderedFeatures(box, LAYER).firstOrNull()?.getStringProperty("id")
                }
                // Tocar un spot abre su vista; mantener presionado en un punto vacío abre "Nuevo spot" ahí.
                map.addOnMapClickListener { p ->
                    val id = spotAt(p)
                    if (id != null) { nav.navigate("spot/$id"); true } else false
                }
                map.addOnMapLongClickListener { p ->
                    val id = spotAt(p)
                    if (id != null) nav.navigate("spot/$id")
                    else nav.navigate(String.format(Locale.ROOT, "spot-editar?lat=%.6f&lon=%.6f", p.latitude, p.longitude))
                    true
                }
            }
            val builder = if (useFallback) Style.Builder().fromJson(fallbackJson) else Style.Builder().fromUri(OnlineMap.STYLE_URL)
            map.setStyle(builder) { style -> addSpots(style); addMe(style) }
        }
    }

    LaunchedEffect(meLat, meLon) {
        holder[0]?.getStyle { style -> style.getSourceAs<GeoJsonSource>(YO_SRC)?.setGeoJson(meGeoJson(meLat, meLon)) }
    }

    fun locate() = scope.launch {
        val f = vm.currentLocation()
        if (f == null) { message(noFix); return@launch }
        meLat = f.lat; meLon = f.lon
        holder[0]?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(f.lat, f.lon), 13.0))
    }
    val locPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) locate() else message(noFix)
    }

    LaunchedEffect(spots) {
        holder[0]?.getStyle { style -> style.getSourceAs<GeoJsonSource>(SRC)?.setGeoJson(spotsGeoJson(spots)) }
    }

    AppScaffold(
        title = stringResource(R.string.tab_mapa),
        actions = {
            IconButton(onClick = { nav.navigate("mapas") }) {
                Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.mapas_titulo))
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
                val note = when {
                    failed && wantStyleUrl -> stringResource(R.string.map_sin_red)
                    !wantStyleUrl -> stringResource(R.string.map_apagado)
                    spots.isEmpty() -> stringResource(R.string.map_ayuda)
                    else -> null
                }
                if (note != null) Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    tonalElevation = 2.dp,
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(note, style = MaterialTheme.typography.bodyMedium)
                        if (failed && wantStyleUrl) TextButton(onClick = { failed = false }) { Text(stringResource(R.string.reintentar)) }
                        if (!wantStyleUrl || failed) TextButton(onClick = { nav.navigate("mapas") }) { Text(stringResource(R.string.mapas_titulo)) }
                    }
                }
            }
            if (attribution.isNotEmpty()) Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                shape = MaterialTheme.shapes.extraSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 6.dp),
            ) {
                Text(attribution, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(4.dp))
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End) {
                SmallFloatingActionButton(onClick = {
                    if (vm.hasLocationPermission()) locate()
                    else locPermission.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.map_mi_ubicacion)) }
                SmallFloatingActionButton(onClick = { nav.navigate("spot-editar") }, modifier = Modifier.padding(top = 12.dp)) {
                    Icon(Icons.Filled.AddLocationAlt, contentDescription = stringResource(R.string.spots_nuevo))
                }
                ExtendedFloatingActionButton(
                    onClick = { nav.navigate("captura-nueva") },
                    icon = { Icon(Icons.Filled.Phishing, contentDescription = null) },
                    text = { Text(stringResource(R.string.capturas_nueva)) },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}
