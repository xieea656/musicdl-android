package top.xieea.musicdl.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

// Warm, low-noise palette: cream surface + orange accent (matches the owner's
// preference for warm orange/cream interfaces). The neutral container tones are
// filled in explicitly so Material3 defaults never leak the purple baseline.
private val LightColors = lightColorScheme(
    primary = Color(0xFFD9480F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE8CC),
    onPrimaryContainer = Color(0xFF3D1A00),
    inversePrimary = Color(0xFFFFB77C),
    secondary = Color(0xFF8A5A2B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE3C8),
    onSecondaryContainer = Color(0xFF2B1600),
    tertiary = Color(0xFF5F6E3C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE4EBCF),
    onTertiaryContainer = Color(0xFF1A2410),
    background = Color(0xFFFFF7F2),
    onBackground = Color(0xFF211A16),
    surface = Color(0xFFFFF7F2),
    onSurface = Color(0xFF211A16),
    surfaceVariant = Color(0xFFF4E4D8),
    onSurfaceVariant = Color(0xFF51443C),
    surfaceTint = Color(0xFFD9480F),
    inverseSurface = Color(0xFF3A2D25),
    inverseOnSurface = Color(0xFFFFEDE0),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF8A7A6E),
    outlineVariant = Color(0xFFE0CFC2),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFF7F2),
    surfaceDim = Color(0xFFE7D8CC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFBF7),
    surfaceContainer = Color(0xFFFBEFE6),
    surfaceContainerHigh = Color(0xFFF6E8DC),
    surfaceContainerHighest = Color(0xFFF0E1D5),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB77C),
    onPrimary = Color(0xFF4A1D00),
    primaryContainer = Color(0xFF6A2C00),
    onPrimaryContainer = Color(0xFFFFDCC2),
    inversePrimary = Color(0xFFD9480F),
    secondary = Color(0xFFE9C29B),
    onSecondary = Color(0xFF442B12),
    secondaryContainer = Color(0xFF5C4126),
    onSecondaryContainer = Color(0xFFFBE3C8),
    tertiary = Color(0xFFC3D3A3),
    onTertiary = Color(0xFF2B3616),
    tertiaryContainer = Color(0xFF414D2A),
    onTertiaryContainer = Color(0xFFE4EBCF),
    background = Color(0xFF18120E),
    onBackground = Color(0xFFF0E0D6),
    surface = Color(0xFF18120E),
    onSurface = Color(0xFFF0E0D6),
    surfaceVariant = Color(0xFF3A2E26),
    onSurfaceVariant = Color(0xFFD8C3B5),
    surfaceTint = Color(0xFFFFB77C),
    inverseSurface = Color(0xFFF0E0D6),
    inverseOnSurface = Color(0xFF382E27),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFFA08D80),
    outlineVariant = Color(0xFF4E4037),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3E332B),
    surfaceDim = Color(0xFF18120E),
    surfaceContainerLowest = Color(0xFF120D0A),
    surfaceContainerLow = Color(0xFF201812),
    surfaceContainer = Color(0xFF241C16),
    surfaceContainerHigh = Color(0xFF2F251E),
    surfaceContainerHighest = Color(0xFF3A2F27),
)

// Softly rounded, friendly geometry for cards, chips and dialogs.
private val MusicDlShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MusicDlTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                window.navigationBarColor = Color.Transparent.toArgb()
            }
        }
    }
    MaterialTheme(colorScheme = colors, shapes = MusicDlShapes, content = content)
}
