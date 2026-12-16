package cl.apppesca.app.ui.screens

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.platform.OnlineMap
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.core.maps.MapStyle
import cl.apppesca.core.spots.MapWater
import cl.apppesca.core.spots.WaterGuesser
import cl.apppesca.core.spots.WaterSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.math.abs

/**
 * Mapa chico para ubicar un spot: el pin queda fijo al centro y se arrastra el mapa debajo
 * (o se toca un punto para centrarlo). Al soltar, avisa la coordenada nueva.
 * La coordenada se queda en el motor de mapas local: no se envía a ningún servidor.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun PinPickerMap(
    lat: Double?, lon: Double?, onMove: (Double, Double) -> Unit, modifier: Modifier = Modifier,
    onWater: ((WaterSuggestion?) -> Unit)? = null,
) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = UiSettings())
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val move by rememberUpdatedState(onMove)
    val water by rememberUpdatedState(onWater)
    val curLat by rememberUpdatedState(lat)
    val curLon by rememberUpdatedState(lon)
    var failed by remember { mutableStateOf(false) }
    val serverZones by c.serverMaps.zones.collectAsStateWithLifecycle()
    val localFiles by produceState(emptyList<java.io.File>(), serverZones) {
        value = withContext(Dispatchers.IO) { listOfNotNull(c.baseMap.file()) + c.serverMaps.completedFiles() }
    }
    val fallbackJson = remember(localFiles, dark) {
        localFiles.takeIf { it.isNotEmpty() }?.let { f -> MapStyle.forLocalFiles(f.map { it.absolutePath }, c.baseMap.info?.attribution ?: "© colaboradores de OpenStreetMap", dark) }
            ?: """{"version":8,"sources":{},"layers":[{"id":"fondo","type":"background","paint":{"background-color":"${if (dark) "#10161d" else "#f2efe9"}"}}]}"""
    }
    val useFallback = failed || !settings.onlineMap

    val mapView = remember {
        OnlineMap.init(ctx)
        MapView(ctx).apply {
            onCreate(null)
            // Dentro de una pantalla con desplazamiento: el mapa se queda con el gesto.
            setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    val holder = remember { arrayOfNulls<MapLibreMap>(1) }
    // Última coordenada que avisamos, para no mover la cámara de vuelta con nuestro propio cambio.
    val last = remember { doubleArrayOf(Double.NaN, Double.NaN) }
    // Solo se avisa cuando la persona movió o tocó el mapa (nunca por un movimiento propio de la app).
    val byUser = remember { booleanArrayOf(false) }

    DisposableEffect(lifecycle) {
        val fail = MapView.OnDidFailLoadingMapListener { failed = true }
        mapView.addOnDidFailLoadingMapListener(fail)
        // Cuando el mapa termina de dibujar: qué agua hay bajo el pin (se lee del mapa ya dibujado, sin red).
        val idle = MapView.OnDidBecomeIdleListener {
            val m = holder[0] ?: return@OnDidBecomeIdleListener
            if (curLat == null || curLon == null) return@OnDidBecomeIdleListener
            water?.invoke(runCatching { waterUnderPin(m, mapView) }.getOrNull())
        }
        mapView.addOnDidBecomeIdleListener(idle)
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
            mapView.removeOnDidFailLoadingMapListener(fail)
            mapView.removeOnDidBecomeIdleListener(idle)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(useFallback, fallbackJson) {
        mapView.getMapAsync { map ->
            if (holder[0] == null) {
                holder[0] = map
                map.uiSettings.isRotateGesturesEnabled = false
                map.uiSettings.isTiltGesturesEnabled = false
                val la = curLat; val lo = curLon
                // Sin coordenada: vista general, y no se propone ningún punto hasta que la persona mueva el mapa.
                val start = if (la != null && lo != null) LatLng(la, lo) else LatLng(-41.47, -72.94)
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(start, if (la != null) 14.0 else 6.0))
                if (la != null && lo != null) { last[0] = la; last[1] = lo }
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) byUser[0] = true
                }
                map.addOnCameraIdleListener {
                    if (!byUser[0]) return@addOnCameraIdleListener
                    byUser[0] = false
                    val t = map.cameraPosition.target ?: return@addOnCameraIdleListener
                    last[0] = t.latitude; last[1] = t.longitude
                    move(t.latitude, t.longitude)
                }
                map.addOnMapClickListener { p -> byUser[0] = true; map.animateCamera(CameraUpdateFactory.newLatLng(p)); true }
            }
            map.setStyle(if (useFallback) Style.Builder().fromJson(fallbackJson) else Style.Builder().fromUri(OnlineMap.STYLE_URL))
        }
    }

    // Coordenada que cambió desde afuera (botón "Usar mi ubicación"): centrar ahí.
    LaunchedEffect(lat, lon) {
        val m = holder[0] ?: return@LaunchedEffect
        if (lat == null || lon == null) return@LaunchedEffect
        if (abs(lat - last[0]) < 1e-6 && abs(lon - last[1]) < 1e-6) return@LaunchedEffect
        last[0] = lat; last[1] = lon
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), maxOf(m.cameraPosition.zoom, 14.0)))
    }

    val desc = stringResource(R.string.spots_mapa_desc)
    Box(modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium).semantics { contentDescription = desc }) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        // Pin fijo: la punta queda justo en el centro del mapa.
        Icon(
            Icons.Filled.Place, contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.align(Alignment.Center).size(40.dp).offset(y = (-20).dp),
        )
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
        ) {
            Text(stringResource(R.string.spots_mapa_ayuda), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
        }
    }
}

/**
 * Elementos de agua bajo el pin: primero el punto exacto, después cuadros de 24 y 72 dp alrededor.
 * Lee las propiedades "class" (OpenFreeMap) y "kind" (mapas sin conexión de Protomaps).
 */
private fun waterUnderPin(map: MapLibreMap, view: MapView): WaterSuggestion? {
    val cx = view.width / 2f
    val cy = view.height / 2f
    val d = view.resources.displayMetrics.density
    fun read(fs: List<org.maplibre.geojson.Feature>) = fs.mapNotNull { f ->
        val kind = listOf("class", "kind").firstNotNullOfOrNull { k -> if (f.hasProperty(k)) runCatching { f.getStringProperty(k) }.getOrNull() else null }
            ?: return@mapNotNull null
        val name = listOf("name:es", "name", "name:latin").firstNotNullOfOrNull { k -> if (f.hasProperty(k)) runCatching { f.getStringProperty(k) }.getOrNull() else null }
        MapWater(kind, name, label = f.geometry() is org.maplibre.geojson.Point)
    }
    val rings = buildList {
        add(read(map.queryRenderedFeatures(android.graphics.PointF(cx, cy))))
        listOf(12f, 36f).forEach { r ->
            val h = r * d
            add(read(map.queryRenderedFeatures(android.graphics.RectF(cx - h, cy - h, cx + h, cy + h))))
        }
    }
    return WaterGuesser.suggest(rings)
}
