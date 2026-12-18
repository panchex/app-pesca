package cl.apppesca.app.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Phishing
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cl.apppesca.app.R
import cl.apppesca.app.ui.AppScaffold
import cl.apppesca.app.ui.EmptyState
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.SectionCard
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.core.species.Species
import cl.apppesca.core.species.SpeciesBan
import cl.apppesca.core.species.SpeciesWater
import java.util.Locale
import kotlin.math.abs

/** Catálogo de especies (RF-6). Embebido, o el del servidor cuando haya una versión vigente. */
@Composable
fun SpeciesScreen(nav: NavController) {
    val c = LocalContainer.current
    val cat by c.species.catalog.collectAsStateWithLifecycle()
    val problem by c.species.problem.collectAsStateWithLifecycle()
    val today = c.time.ymd(c.now())
    var q by remember { mutableStateOf("") }
    var solicitar by remember { mutableStateOf(false) }
    if (solicitar) SolicitarFichaDialog(q.trim(), nav) { solicitar = false }
    AppScaffold(title = stringResource(R.string.mas_especies), onBack = { nav.navigateUp() }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cat?.label?.takeIf { it.isNotBlank() }?.let { WarningBanner(it, Modifier) }
                    // De dónde sale el catálogo: así se ve si el del servidor no llegó y por qué.
                    val total = cat?.species?.size ?: 0
                    val conFoto = cat?.species?.count { it.photo != null } ?: 0
                    val origen = c.species.serverVersion?.let { stringResource(R.string.especies_origen_servidor, it) } ?: stringResource(R.string.especies_origen_app)
                    Text(stringResource(R.string.especies_resumen, origen, total, conFoto), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    problem?.let { Text(stringResource(R.string.especies_problema, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error) }
                    TextInput(q, { q = it }, stringResource(R.string.capturas_buscar_especie))
                    OutlinedButton(onClick = { solicitar = true }) { Text(stringResource(R.string.ficha_solicitar)) }
                }
            }
            items(cat?.search(q).orEmpty(), key = { it.id }) { s ->
                val tags = listOfNotNull(
                    if (s.ban?.activeOn(today) == true) stringResource(R.string.especie_tag_veda) else null,
                    if (s.underReview) stringResource(R.string.especie_tag_revision) else null,
                )
                ListItem(
                    leadingContent = { SpeciesThumb(s) },
                    headlineContent = { Text(s.commonName) },
                    supportingContent = {
                        Column {
                            Text(s.scientificName, fontStyle = FontStyle.Italic)
                            if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    },
                    modifier = Modifier.clickable { nav.navigate("especie/${s.id}") }.heightIn(min = 56.dp),
                )
                HorizontalDivider()
            }
        }
    }
}

/** Miniatura de la lista: la foto de la especie reducida, o el ícono de pez si no tiene. */
@Composable
private fun SpeciesThumb(s: Species) {
    val c = LocalContainer.current
    var bmp by remember(s.id, s.photo?.url) { mutableStateOf<Bitmap?>(null) }
    if (s.photo != null) LaunchedEffect(s.id, s.photo?.url) { bmp = c.species.photo(s, maxSide = 160) }
    val shape = MaterialTheme.shapes.small
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(48.dp)) {
        bmp?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape)) }
            ?: Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Phishing, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Ficha de una especie: veda destacada, foto con autor y licencia, rango y conservación. */
@Composable
fun SpeciesDetailScreen(nav: NavController, id: String) {
    val c = LocalContainer.current
    val cat by c.species.catalog.collectAsStateWithLifecycle()
    val s = cat?.get(id)
    AppScaffold(title = s?.commonName ?: stringResource(R.string.mas_especies), onBack = { nav.navigateUp() }) { pad ->
        if (s == null) { EmptyState(Icons.Filled.Phishing, stringResource(R.string.especie_no_encontrada), Modifier.padding(pad)); return@AppScaffold }
        val ctx = LocalContext.current
        val open: (String) -> Unit = { u -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
        val today = c.time.ymd(c.now())
        var solicitar by remember { mutableStateOf(false) }
        if (solicitar) SolicitarFichaDialog(s.commonName, nav) { solicitar = false }
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { solicitar = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Text(stringResource(R.string.ficha_solicitar)) }
            s.ban?.takeIf { it.activeOn(today) }?.let { BanBanner(it, open, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (s.underReview) WarningBanner(stringResource(R.string.especie_en_revision), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            cat?.label?.takeIf { it.isNotBlank() }?.let { WarningBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }

            s.photo?.let { p ->
                var bmp by remember(s.id) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(s.id) { bmp = c.species.photo(s) }
                bmp?.let { b ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Image(b.asImageBitmap(), contentDescription = s.commonName, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                        // Autor y licencia obligatorios junto a la foto, con enlace a la fuente.
                        Text(p.credit, style = MaterialTheme.typography.labelMedium)
                        Row {
                            TextButton(onClick = { open(p.sourceUrl) }) { Text(stringResource(R.string.especie_foto_fuente)) }
                            p.licenseUrl?.let { u -> TextButton(onClick = { open(u) }) { Text(stringResource(R.string.especie_foto_licencia)) } }
                        }
                    }
                }
            } ?: Text(stringResource(R.string.especie_sin_foto), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

            SectionCard(s.commonName) {
                Text(s.scientificName, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyLarge)
                s.family?.takeIf { it.isNotBlank() }?.let { Text(stringResource(R.string.especie_familia, it)) }
                if (s.aliases.isNotEmpty()) Text(stringResource(R.string.especie_otros_nombres, s.aliases.joinToString()))
                s.englishName?.takeIf { it.isNotBlank() }?.let { Text(stringResource(R.string.especie_ingles, it)) }
                val names = s.waters.map { waterName(it) }
                if (names.isNotEmpty()) Text(stringResource(R.string.especie_ambientes, names.joinToString()))
            }

            SectionCard(stringResource(R.string.especie_distribucion)) {
                Text(rangeText(s))
                s.distributionSource?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }

            s.conservation?.texto?.takeIf { it.isNotBlank() }?.let { t ->
                SectionCard(stringResource(R.string.especie_conservacion)) {
                    Text(t)
                    s.conservation?.rce?.fuenteUrl?.let { u -> TextButton(onClick = { open(u) }) { Text(stringResource(R.string.especie_rce_fuente)) } }
                }
            }
            s.notes?.takeIf { it.isNotBlank() }?.let { n -> SectionCard(stringResource(R.string.especie_notas)) { Text(n) } }
            Text(stringResource(R.string.aviso_normativa), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
        }
    }
}

/** Aviso de veda: captura y tenencia prohibidas, con la norma. Se usa en la ficha y al registrar una captura. */
@Composable
fun BanBanner(v: SpeciesBan, open: ((String) -> Unit)?, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Block, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.especie_veda_titulo), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                v.norma?.let { Text(it, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium) }
                v.hasta?.let { Text(stringResource(R.string.especie_veda_hasta, it), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall) }
                if (open != null) v.fuenteUrl?.let { u -> TextButton(onClick = { open(u) }) { Text(stringResource(R.string.especie_veda_norma)) } }
            }
        }
    }
}

@Composable
private fun waterName(w: SpeciesWater): String = stringResource(
    when (w) { SpeciesWater.mar -> R.string.agua_mar; SpeciesWater.lago -> R.string.agua_lago; SpeciesWater.rio -> R.string.agua_rio; SpeciesWater.estuario -> R.string.agua_estuario },
)

@Composable
private fun rangeText(s: Species): String {
    if (s.latMin == null || s.latMax == null) return stringResource(R.string.especie_sin_rango)
    val (a, b) = minOf(s.latMin!!, s.latMax!!) to maxOf(s.latMin!!, s.latMax!!)
    fun lat(v: Double) = String.format(Locale.forLanguageTag("es-CL"), "%.1f° %s", abs(v), if (v < 0) "S" else "N")
    val r = stringResource(R.string.especie_rango, lat(b), lat(a))
    return if (s.estimated) r + " " + stringResource(R.string.especie_rango_aprox) else r
}
