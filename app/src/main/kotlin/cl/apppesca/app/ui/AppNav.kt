package cl.apppesca.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cl.apppesca.app.R
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.ui.screens.AlertsScreen
import cl.apppesca.app.ui.screens.AttributionsScreen
import cl.apppesca.app.ui.screens.CameraScreen
import cl.apppesca.app.ui.screens.CapturasSubidasScreen
import cl.apppesca.app.ui.screens.CuentaScreen
import cl.apppesca.app.ui.screens.SolicitudesScreen
import cl.apppesca.app.ui.screens.UsuariosScreen
import cl.apppesca.app.ui.screens.CatchDetailScreen
import cl.apppesca.app.ui.screens.CatchEditScreen
import cl.apppesca.app.ui.screens.CatchListScreen
import cl.apppesca.app.ui.screens.GearScreen
import cl.apppesca.app.ui.screens.OfflineZonesScreen
import cl.apppesca.app.ui.screens.MapScreen
import cl.apppesca.app.ui.screens.MoreScreen
import cl.apppesca.app.ui.screens.NoticesDialog
import cl.apppesca.app.ui.screens.NoticesScreen
import cl.apppesca.app.ui.screens.ProfileScreen
import cl.apppesca.app.ui.screens.RegulationsScreen
import cl.apppesca.app.ui.screens.SettingsScreen
import cl.apppesca.app.ui.screens.SpeciesScreen
import cl.apppesca.app.ui.screens.SpeciesDetailScreen
import cl.apppesca.app.ui.screens.SpotDetailScreen
import cl.apppesca.app.ui.screens.SpotEditScreen
import cl.apppesca.app.ui.screens.SpotListScreen
import cl.apppesca.app.ui.screens.TodayScreen
import cl.apppesca.app.ui.screens.TripEditScreen
import cl.apppesca.app.ui.screens.TripsScreen
import cl.apppesca.app.ui.screens.UpdatePrompt
import cl.apppesca.app.ui.screens.WhatsNewPrompt

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("hoy", R.string.tab_hoy, Icons.Filled.WbSunny),
    Tab("mapa", R.string.tab_mapa, Icons.Filled.Map),
    Tab("spots", R.string.tab_spots, Icons.Filled.Place),
    Tab("capturas", R.string.tab_capturas, Icons.Filled.Phishing),
    Tab("mas", R.string.tab_mas, Icons.Filled.Menu),
)

@Composable
fun AppNav(settings: UiSettings) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val message: (String) -> Unit = { text -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }

    if (!settings.noticesAccepted) NoticesDialog() else { WhatsNewPrompt(); UpdatePrompt() }
    // Catálogo de especies: revisa si el servidor tiene una versión vigente (si no, sigue el embebido).
    val container = cl.apppesca.app.ui.LocalContainer.current
    androidx.compose.runtime.LaunchedEffect(Unit) { container.species.refresh() }

    // Cada pantalla trae su propia barra superior (AppScaffold); aquí solo va la barra de pestañas.
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar, Modifier.windowInsetsPadding(WindowInsets.navigationBars)) },
        bottomBar = {
            if (tabs.any { it.route == current }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = current == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, contentDescription = null) },
                            alwaysShowLabel = true,
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }
        },
    ) { pad ->
      CompositionLocalProvider(LocalMessage provides message) {
        NavHost(nav, startDestination = "hoy", modifier = Modifier.padding(pad).consumeWindowInsets(pad)) {
            composable("hoy") { TodayScreen(nav) }
            composable("mapa") { MapScreen(nav, settings) }
            composable("spots") { SpotListScreen(nav) }
            composable(
                "spot-editar?id={id}&lat={lat}&lon={lon}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("lat") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("lon") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { e ->
                SpotEditScreen(nav, e.arguments?.getString("id"), e.arguments?.getString("lat")?.toDoubleOrNull(), e.arguments?.getString("lon")?.toDoubleOrNull())
            }
            composable("spot/{id}") { e -> SpotDetailScreen(nav, e.arguments?.getString("id").orEmpty()) }
            composable("capturas") { CatchListScreen(nav) }
            composable(
                "captura-nueva?spotId={spotId}",
                arguments = listOf(navArgument("spotId") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e -> CatchEditScreen(nav, e.arguments?.getString("spotId"), e.savedStateHandle) }
            composable("captura/{id}") { e -> CatchDetailScreen(nav, e.arguments?.getString("id").orEmpty()) }
            composable("camara") { CameraScreen(nav) }
            composable("viajes") { TripsScreen(nav) }
            composable("viaje-nuevo") { TripEditScreen(nav) }
            composable("mas") { MoreScreen(nav) }
            composable("equipo") { GearScreen(nav) }
            composable("especies") { SpeciesScreen(nav) }
            composable("especie/{id}") { e -> SpeciesDetailScreen(nav, e.arguments?.getString("id").orEmpty()) }
            composable("normativa") { RegulationsScreen(nav) }
            composable("alertas") { AlertsScreen(nav) }
            composable("perfil") { ProfileScreen(nav) }
            composable("ajustes") { SettingsScreen(nav, settings) }
            composable("mapas") { OfflineZonesScreen(nav, settings) }
            composable("atribuciones") { AttributionsScreen(nav) }
            composable("avisos") { NoticesScreen(nav) }
            composable("cuenta") { CuentaScreen(nav) }
            composable("solicitudes") { SolicitudesScreen(nav) }
            composable("capturas-subidas") { CapturasSubidasScreen(nav) }
            composable("usuarios") { UsuariosScreen(nav) }
        }
      }
    }
}
