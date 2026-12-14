package cl.apppesca.app.ui.screens

import android.graphics.PointF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.vm.SpotsViewModel
import cl.apppesca.core.maps.MapStyle
import cl.apppesca.core.model.Spot
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale

private const val SRC = "mis-spots"
private const val LAYER = "mis-spots-capa"

/** GeoJSON de los spots. Se queda en el motor de mapas local: nunca se envía a la red. */
private fun spotsGeoJson(spots: List<Spot>): String = spots.joinToString(",", "{\"type\":\"FeatureCollection\",\"features\":[", "]}") { s ->
    val name = JsonPrimitive(s.name).toString()
    val id = JsonPrimitive(s.id).toString()
    String.format(Locale.ROOT, "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%.6f,%.6f]},\"properties\":{\"id\":%s,\"name\":%s}}", s.lon, s.lat, id, name)
}

/** Estilo vacío (solo fondo) cuando no hay mapa offline descargado. */
private fun emptyStyle(dark: Boolean) =
    """{"version":8,"sources":{},"layers":[{"id":"fondo","type":"background","paint":{"background-color":"${if (dark) "#10161d" else "#f2efe9"}"}}]}"""

@Composable
fun MapScreen(nav: NavController, settings: UiSettings) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val vm = appViewModel { SpotsViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val packs = c.bundled.mapPacks
    val active = packs?.packs?.firstOrNull { it.id == settings.activeMapPack && c.mapPacks.isDownloaded(it) }
    // Prioridad: paquete por provincia descargado > mapa base de Chile incluido en el APK > fondo liso.
    val baseFile by produceState<java.io.File?>(null) { value = withContext(Dispatchers.IO) { c.baseMap.file() } }
    val attribution = when {
        active != null -> packs?.attribution.orEmpty()
        baseFile != null -> c.baseMap.info?.attribution.orEmpty()
        else -> ""
    }
    val styleJson = remember(active, baseFile, settings.darkTheme) {
        when {
            active != null -> MapStyle.forLocalFile(c.mapPacks.file(active).absolutePath, attribution, settings.darkTheme)
            baseFile != null -> MapStyle.forLocalFile(baseFile!!.absolutePath, attribution, settings.darkTheme)
            else -> emptyStyle(settings.darkTheme)
        }
    }

    val mapView = remember {
        MapLibre.getInstance(ctx)
        MapView(ctx).apply { onCreate(null) }
    }
    val holder = remember { arrayOfNulls<MapLibreMap>(1) }

    DisposableEffect(lifecycle) {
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
        onDispose { lifecycle.removeObserver(obs); mapView.onDestroy() }
    }

    fun applyStyle(map: MapLibreMap) {
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            style.addSource(GeoJsonSource(SRC, spotsGeoJson(spots)))
            style.addLayer(
                CircleLayer(LAYER, SRC).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor("#4FC3F7"),
                    PropertyFactory.circleStrokeWidth(2f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                ),
            )
        }
    }

    LaunchedEffect(styleJson) {
        mapView.getMapAsync { map ->
            if (holder[0] == null) {
                holder[0] = map
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-41.47, -72.94), 7.0))
                map.addOnMapClickListener { p ->
                    val pt: PointF = map.projection.toScreenLocation(p)
                    val f = map.queryRenderedFeatures(pt, LAYER).firstOrNull()
                    val id = f?.getStringProperty("id")
                    if (id != null) { nav.navigate("spot/$id"); true } else false
                }
                map.addOnMapLongClickListener { p ->
                    nav.navigate(String.format(Locale.ROOT, "spot-editar?lat=%.6f&lon=%.6f", p.latitude, p.longitude)); true
                }
            }
            applyStyle(map)
        }
    }

    LaunchedEffect(spots) {
        holder[0]?.getStyle { style -> style.getSourceAs<GeoJsonSource>(SRC)?.setGeoJson(spotsGeoJson(spots)) }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) {
            if (active == null && baseFile == null) WarningBanner(stringResource(R.string.map_sin_mapa))
            if (active == null && baseFile != null) Text(stringResource(R.string.map_base_aviso), modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            if (spots.isEmpty()) Text(stringResource(R.string.map_ayuda), modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            if (attribution.isNotEmpty()) Text(attribution, modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            FloatingActionButton(onClick = {
                scope.launch {
                    vm.currentLocation()?.let { f -> holder[0]?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(f.lat, f.lon), 13.0)) }
                }
            }) { Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.map_mi_ubicacion)) }
            FloatingActionButton(onClick = { nav.navigate("spot-editar") }, modifier = Modifier.padding(top = 12.dp)) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.spots_nuevo))
            }
        }
    }
}
