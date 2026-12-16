package cl.apppesca.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.SectionHeader
import cl.apppesca.app.ui.appViewModel
import cl.apppesca.app.vm.SpotDetailViewModel
import cl.apppesca.app.vm.TodayViewModel
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.WaterType

/** Inicio: condiciones de ahora en tu spot y registrar una captura en un toque. */
@Composable
fun TodayScreen(nav: NavController) {
    val vm = appViewModel { TodayViewModel(it) }
    val spots by vm.spots.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(spots?.size) {
        val list = spots ?: return@LaunchedEffect
        if (selected == null || list.none { it.id == selected }) selected = vm.defaultSpot()
    }

    AppScaffold(title = stringResource(R.string.tab_hoy)) { pad ->
        val list = spots
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                list == null -> { Skeleton(56.dp); Skeleton(260.dp) }
                list.isEmpty() -> EmptyState(Icons.Filled.Place, stringResource(R.string.hoy_sin_spots), Modifier.heightIn(max = 360.dp)) {
                    Button(onClick = { nav.navigate("spot-editar") }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Icon(Icons.Filled.AddLocationAlt, contentDescription = null)
                        Text("  " + stringResource(R.string.spots_nuevo))
                    }
                }
                else -> {
                    val spot = list.firstOrNull { it.id == selected }
                    SpotSelector(list, spot) { selected = it }
                    if (spot != null) TodayConditions(nav, spot)
                }
            }

            Button(
                onClick = { nav.navigate(selected?.let { "captura-nueva?spotId=$it" } ?: "captura-nueva") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Icon(Icons.Filled.Phishing, contentDescription = null)
                Text("  " + stringResource(R.string.hoy_registrar), style = MaterialTheme.typography.titleMedium)
            }

            if (recent.isNotEmpty()) {
                val catalog = LocalContainer.current.species.current
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionHeaderInline(stringResource(R.string.hoy_ultimas)) }
                    TextButton(onClick = { nav.navigate("capturas") }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.hoy_ver_todas)) }
                }
                recent.forEach { k ->
                    ListItem(
                        headlineContent = { Text(speciesLabel(catalog, k)) },
                        supportingContent = { Text(listOfNotNull(vm.time.formatDateTime(k.time), k.lengthCm?.let { "${fmt(it, 0)} cm" }).joinToString(" · ")) },
                        leadingContent = { CatchThumb(k, 56.dp) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.clickable { nav.navigate("captura/${k.id}") },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeaderInline(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SpotSelector(spots: List<Spot>, current: Spot?, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Card(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(stringResource(R.string.hoy_spot), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(current?.name ?: "–", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = stringResource(R.string.hoy_cambiar_spot), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            spots.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.name) },
                    leadingIcon = { Icon(Icons.Filled.Place, contentDescription = null) },
                    onClick = { onPick(s.id); open = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun TodayConditions(nav: NavController, spot: Spot) {
    val vm = appViewModel(key = "spot-${spot.id}") { SpotDetailViewModel(it, spot.id) }
    val tide by vm.tide.collectAsStateWithLifecycle()
    val weather by vm.weather.collectAsStateWithLifecycle()
    val moon by vm.moon.collectAsStateWithLifecycle()
    val sun by vm.sun.collectAsStateWithLifecycle()
    val marine = spot.waterType == WaterType.MAR
    TideHeroCard(tide, vm.time)
    ConditionTiles(weather, moon, onRetry = { vm.reloadWeather() }, sun = sun, marine = marine, time = vm.time)
    HourlyStrip(weather, tide, vm.time, marine = marine)
    SafetyNotes(listOfNotNull(if (spot.waterType == WaterType.MAR) stringResource(R.string.aviso_marea) else null, stringResource(R.string.aviso_no_rescate)))
    TextButton(onClick = { nav.navigate("spot/${spot.id}") }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.hoy_ver_spot))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp))
    }
}
