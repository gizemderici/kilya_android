package app.kilya.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Tasarım yalnızca açık tema içeriyor; koyu tema ve Android 12'nin duvar
 * kağıdından renk alma (dynamic color) bilerek kapalı, marka renkleri sabit.
 */
private val KilyaColors = lightColorScheme(
    primary = KilyaBlue,
    onPrimary = Color.White,
    primaryContainer = SurfaceTint,
    onPrimaryContainer = KilyaBlue,
    secondary = KilyaGreen,
    onSecondary = Color.White,
    secondaryContainer = SuccessContainer,
    onSecondaryContainer = Success,
    tertiary = Warning,
    onTertiary = Color.White,
    background = Background,
    onBackground = Ink,
    surface = Surface,
    onSurface = Ink,
    surfaceVariant = SurfaceTint,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Surface,
    surfaceContainerLow = Surface,
    surfaceContainer = Surface,
    outline = Outline,
    outlineVariant = OutlineBlue,
    error = Error,
    onError = Color.White,
    errorContainer = ErrorContainer,
    onErrorContainer = Error,
)

@Composable
fun KilyaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KilyaColors,
        typography = Typography,
        shapes = Shapes,
        content = content,
    )
}
