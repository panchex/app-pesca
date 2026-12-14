package cl.apppesca.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFF4FC3F7),
    onPrimary = Color(0xFF002233),
    secondary = Color(0xFF80CBC4),
    background = Color(0xFF10161D),
    surface = Color(0xFF16202A),
    surfaceVariant = Color(0xFF1E2A36),
    onBackground = Color(0xFFD8DEE4),
    onSurface = Color(0xFFD8DEE4),
    error = Color(0xFFFF8A80),
)

private val Light = lightColorScheme(
    primary = Color(0xFF0277BD),
    secondary = Color(0xFF00796B),
)

/** Tema oscuro por defecto (pescar de noche o al amanecer), con interruptor en Ajustes. */
@Composable
fun PescaTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

/** Color de aviso para datos de ejemplo o sintéticos. */
val WarnColor = Color(0xFFFFB74D)
