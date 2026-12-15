package cl.apppesca.app.ui.screens

import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import cl.apppesca.app.R
import cl.apppesca.app.ui.WarnColor
import cl.apppesca.app.ui.WarningBanner
import cl.apppesca.core.astro.MoonPhaseName
import cl.apppesca.core.regulations.RuleAnswer

@Composable
fun moonName(p: MoonPhaseName): String = stringResource(
    when (p) {
        MoonPhaseName.NUEVA -> R.string.luna_nueva
        MoonPhaseName.CRECIENTE -> R.string.luna_creciente
        MoonPhaseName.CUARTO_CRECIENTE -> R.string.luna_cuarto_creciente
        MoonPhaseName.GIBOSA_CRECIENTE -> R.string.luna_gibosa_creciente
        MoonPhaseName.LLENA -> R.string.luna_llena
        MoonPhaseName.GIBOSA_MENGUANTE -> R.string.luna_gibosa_menguante
        MoonPhaseName.CUARTO_MENGUANTE -> R.string.luna_cuarto_menguante
        MoonPhaseName.MENGUANTE -> R.string.luna_menguante
    },
)

/** "Qué rige aquí" (RF-7): regla, cita, fecha de la fuente; gris si está vieja. La app nunca decide si se puede pescar. */
@Composable
fun RulesBlock(a: RuleAnswer?) {
    if (a == null) { Text(stringResource(R.string.normativa_sin_datos)); return }
    if (a.isExample) WarningBanner(stringResource(R.string.ejemplo_no_real))
    // Vieja: texto en onSurfaceVariant (contraste AA) más una etiqueta con ícono; el color no es la única señal.
    val faded = if (a.stale) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    if (a.stale) StaleLabel(stringResource(R.string.normativa_vieja, a.daysSinceSource))
    if (a.usedGeneral) Text(stringResource(R.string.normativa_general), style = MaterialTheme.typography.bodyMedium)
    if (a.needsSectionConfirmation) Text(stringResource(R.string.normativa_tramo), style = MaterialTheme.typography.bodyMedium, color = WarnColor)
    if (a.rules.isEmpty()) Text(stringResource(R.string.normativa_sin_reglas), color = faded)
    a.rules.forEach { r ->
        Text(r.text, color = faded, style = MaterialTheme.typography.bodyMedium)
        Text(r.citation, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    Text(stringResource(R.string.normativa_fuente_fecha, a.sourceDate), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.aviso_normativa), style = MaterialTheme.typography.bodyMedium, color = WarnColor)
}

/** Etiqueta "Desactualizada" con ícono de reloj, para datos con fecha vieja. */
@Composable
fun StaleLabel(detail: String) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.History, contentDescription = null, tint = WarnColor)
        Text(stringResource(R.string.desactualizada), color = WarnColor, style = MaterialTheme.typography.labelLarge)
    }
    Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
