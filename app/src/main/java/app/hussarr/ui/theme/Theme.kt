package app.hussarr.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8A3D),
    onPrimary = Color(0xFF2B1100),
    primaryContainer = Color(0xFF4A2712),
    onPrimaryContainer = Color(0xFFFFDCC7),
    secondary = Color(0xFFE3BFA9),
    onSecondary = Color(0xFF402A1B),
    secondaryContainer = Color(0xFF3A2C23),
    onSecondaryContainer = Color(0xFFFFDCC7),
    tertiary = Color(0xFF8AB8FF),
    onTertiary = Color(0xFF00305F),
    background = Color(0xFF101113),
    onBackground = Color(0xFFE9E7E4),
    surface = Color(0xFF101113),
    onSurface = Color(0xFFE9E7E4),
    surfaceVariant = Color(0xFF2A2D32),
    onSurfaceVariant = Color(0xFFB0B2B8),
    surfaceContainerLowest = Color(0xFF0B0C0D),
    surfaceContainerLow = Color(0xFF17191C),
    surfaceContainer = Color(0xFF1B1D21),
    surfaceContainerHigh = Color(0xFF24272C),
    surfaceContainerHighest = Color(0xFF2E3238),
    outline = Color(0xFF7D8087),
    outlineVariant = Color(0xFF3A3D43),
    error = Color(0xFFFF8078),
    onError = Color(0xFF4A0705),
    errorContainer = Color(0xFF4B1D1B),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF9A4600),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC7),
    onPrimaryContainer = Color(0xFF321300),
    secondary = Color(0xFF755846),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC7),
    onSecondaryContainer = Color(0xFF2B1709),
    tertiary = Color(0xFF1F5FA8),
    onTertiary = Color.White,
    background = Color(0xFFFFFBF8),
    onBackground = Color(0xFF211A16),
    surface = Color(0xFFFFFBF8),
    onSurface = Color(0xFF211A16),
    surfaceVariant = Color(0xFFF0E3DB),
    onSurfaceVariant = Color(0xFF5E534C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBF3EE),
    surfaceContainer = Color(0xFFF6EDE7),
    surfaceContainerHigh = Color(0xFFF0E6DF),
    surfaceContainerHighest = Color(0xFFE9DED7),
    outline = Color(0xFF85766D),
    outlineVariant = Color(0xFFD9CBC2),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val LocalDark = staticCompositionLocalOf { true }

/** Whether the dark theme is shown. */
@Composable
fun isDark(): Boolean = LocalDark.current

/** Meaning that the Material roles do not cover. */
object StatusColors {
    val ok: Color @Composable get() = if (LocalDark.current) Color(0xFF63D1A2) else Color(0xFF0E6B47)
    val warning: Color @Composable get() = if (LocalDark.current) Color(0xFFF5C451) else Color(0xFF7A5700)

    /** For text on top of artwork, which is dimmed in both themes. */
    val star = Color(0xFFF5C451)
    val onArtworkAccent = Color(0xFFFFB27D)
}

private val Type = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
    )
}

@Composable
fun HussarrTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = Type,
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp)),
    ) {
        CompositionLocalProvider(LocalDark provides dark, content = content)
    }
}
