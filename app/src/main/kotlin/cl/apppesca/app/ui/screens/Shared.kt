package cl.apppesca.app.ui.screens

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
    val faded = if (a.stale) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else MaterialTheme.colorScheme.onSurface
    if (a.stale) Text(stringResource(R.string.normativa_vieja, a.daysSinceSource), color = WarnColor, style = MaterialTheme.typography.bodySmall)
    if (a.usedGeneral) Text(stringResource(R.string.normativa_general), style = MaterialTheme.typography.bodySmall)
    if (a.needsSectionConfirmation) Text(stringResource(R.string.normativa_tramo), style = MaterialTheme.typography.bodySmall, color = WarnColor)
    if (a.rules.isEmpty()) Text(stringResource(R.string.normativa_sin_reglas), color = faded)
    a.rules.forEach { r ->
        Text(r.text, color = faded, style = MaterialTheme.typography.bodyMedium)
        Text(r.citation, color = faded, style = MaterialTheme.typography.labelSmall)
    }
    Text(stringResource(R.string.normativa_fuente_fecha, a.sourceDate), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.aviso_normativa), style = MaterialTheme.typography.bodySmall, color = WarnColor)
}
