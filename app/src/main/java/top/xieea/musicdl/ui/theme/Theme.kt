package top.xieea.musicdl.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

// Warm, low-noise palette: cream surface + orange accent (matches the owner's
// preference for warm orange/cream interfaces).
private val LightColors = lightColorScheme(
    primary = Color(0xFFD9480F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE8CC),
    onPrimaryContainer = Color(0xFF3D1A00),
    secondary = Color(0xFF8A5A2B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE3C8),
    onSecondaryContainer = Color(0xFF2B1600),
    tertiary = Color(0xFF5F6E3C),
    background = Color(0xFFFFF7F2),
    onBackground = Color(0xFF211A16),
    surface = Color(0xFFFFF7F2),
    onSurface = Color(0xFF211A16),
    surfaceVariant = Color(0xFFF4E4D8),
    onSurfaceVariant = Color(0xFF51443C),
    outline = Color(0xFF8A7A6E),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB77C),
    onPrimary = Color(0xFF4A1D00),
    primaryContainer = Color(0xFF6A2C00),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFE9C29B),
    background = Color(0xFF18120E),
    onBackground = Color(0xFFF0E0D6),
    surface = Color(0xFF18120E),
    onSurface = Color(0xFFF0E0D6),
    surfaceVariant = Color(0xFF3A2E26),
    onSurfaceVariant = Color(0xFFD8C3B5),
    outline = Color(0xFFA08D80),
    error = Color(0xFFF2B8B5),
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
    MaterialTheme(colorScheme = colors, content = content)
}
