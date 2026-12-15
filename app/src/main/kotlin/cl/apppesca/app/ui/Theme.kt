package cl.apppesca.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Paleta "mar" completa: todos los roles de Material 3 definidos (sin los morados por defecto).
private val Dark = darkColorScheme(
    primary = Color(0xFF8ECDF2), onPrimary = Color(0xFF00344A),
    primaryContainer = Color(0xFF004C6A), onPrimaryContainer = Color(0xFFC6E7FF),
    secondary = Color(0xFFB4CAD6), onSecondary = Color(0xFF1F333D),
    secondaryContainer = Color(0xFF354A54), onSecondaryContainer = Color(0xFFD0E6F2),
    tertiary = Color(0xFF7FD8C4), onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF005045), onTertiaryContainer = Color(0xFF9BF5DF),
    background = Color(0xFF0F1418), onBackground = Color(0xFFDEE3E8),
    surface = Color(0xFF0F1418), onSurface = Color(0xFFDEE3E8),
    surfaceVariant = Color(0xFF40484D), onSurfaceVariant = Color(0xFFC0C7CD),
    surfaceTint = Color(0xFF8ECDF2),
    outline = Color(0xFF8A9297), outlineVariant = Color(0xFF40484D),
    surfaceContainerLowest = Color(0xFF0A0F12), surfaceContainerLow = Color(0xFF171C20),
    surfaceContainer = Color(0xFF1B2024), surfaceContainerHigh = Color(0xFF252B2F),
    surfaceContainerHighest = Color(0xFF30363A), surfaceBright = Color(0xFF353A3E), surfaceDim = Color(0xFF0F1418),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFDEE3E8), inverseOnSurface = Color(0xFF2C3135), inversePrimary = Color(0xFF0B6687),
)

private val Light = lightColorScheme(
    primary = Color(0xFF0B6687), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC6E7FF), onPrimaryContainer = Color(0xFF001E2C),
    secondary = Color(0xFF4D616C), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD0E6F2), onSecondaryContainer = Color(0xFF081E27),
    tertiary = Color(0xFF006B5C), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9BF5DF), onTertiaryContainer = Color(0xFF00201B),
    background = Color(0xFFF6FAFE), onBackground = Color(0xFF171C20),
    surface = Color(0xFFF6FAFE), onSurface = Color(0xFF171C20),
    surfaceVariant = Color(0xFFDCE3E9), onSurfaceVariant = Color(0xFF40484D),
    surfaceTint = Color(0xFF0B6687),
    outline = Color(0xFF71787E), outlineVariant = Color(0xFFC0C7CD),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF0F4F8),
    surfaceContainer = Color(0xFFEAEEF2), surfaceContainerHigh = Color(0xFFE4E9EC),
    surfaceContainerHighest = Color(0xFFDEE3E7), surfaceBright = Color(0xFFF6FAFE), surfaceDim = Color(0xFFD6DADF),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2C3135), inverseOnSurface = Color(0xFFEDF1F5), inversePrimary = Color(0xFF8ECDF2),
)

/** "Modo sol": alto contraste para leer a pleno sol. Fondo blanco, texto negro, primario profundo. */
private val Sun = Light.copy(
    primary = Color(0xFF004C6A), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF004C6A), onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF1F333D), tertiary = Color(0xFF00382F),
    background = Color(0xFFFFFFFF), onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE6E9EC), onSurfaceVariant = Color(0xFF1A1F23),
    outline = Color(0xFF30363A), outlineVariant = Color(0xFF5A6267),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF2F2F2), surfaceContainerHigh = Color(0xFFECECEC),
    surfaceContainerHighest = Color(0xFFE4E4E4), surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE0E0E0),
)

/** Modo de tema guardado en Ajustes. Por defecto sigue al sistema. */
enum class ThemeMode(val key: String) { SISTEMA("sistema"), CLARO("claro"), OSCURO("oscuro"), SOL("sol");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: SISTEMA }
}

@Composable
fun PescaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when (mode) {
        ThemeMode.SISTEMA -> if (isSystemInDarkTheme()) Dark else Light
        ThemeMode.CLARO -> Light
        ThemeMode.OSCURO -> Dark
        ThemeMode.SOL -> Sun
    }
    MaterialTheme(colorScheme = scheme, typography = PescaTypography, content = content)
}

/** Títulos y números grandes más firmes, para leer de un vistazo en el muelle. */
private val PescaTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Color de aviso (datos de ejemplo, avisos de seguridad). Ámbar con contraste suficiente en ambos temas. */
val WarnColor: Color
    @Composable @ReadOnlyComposable
    get() = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFFFC870) else Color(0xFF7A4A00)
