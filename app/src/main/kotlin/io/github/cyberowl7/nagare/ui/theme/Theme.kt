package io.github.cyberowl7.nagare.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cyberowl7.nagare.core.data.ThemeMode

// Nagare's own palette: near-black surfaces so artwork carries the colour, with a sakura-pink accent.
private val Dark = darkColorScheme(
    primary = Color(0xFFFF6F91),
    onPrimary = Color(0xFF3A0614),
    primaryContainer = Color(0xFF5C1A2E),
    onPrimaryContainer = Color(0xFFFFD9E1),
    secondary = Color(0xFFB9A9FF),
    onSecondary = Color(0xFF1E1250),
    secondaryContainer = Color(0xFF2F2660),
    onSecondaryContainer = Color(0xFFE5DEFF),
    tertiary = Color(0xFF63D6C4),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF00504A),
    onTertiaryContainer = Color(0xFFA6F4E6),
    background = Color(0xFF0C0C10),
    onBackground = Color(0xFFECEAF2),
    surface = Color(0xFF0C0C10),
    onSurface = Color(0xFFECEAF2),
    surfaceVariant = Color(0xFF24232B),
    onSurfaceVariant = Color(0xFFA9A7B5),
    surfaceDim = Color(0xFF08080B),
    surfaceBright = Color(0xFF2A2A33),
    surfaceContainerLowest = Color(0xFF070709),
    surfaceContainerLow = Color(0xFF121217),
    surfaceContainer = Color(0xFF17171D),
    surfaceContainerHigh = Color(0xFF1F1F27),
    surfaceContainerHighest = Color(0xFF292932),
    outline = Color(0xFF4A4855),
    outlineVariant = Color(0xFF2C2B33),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF410002),
    inverseSurface = Color(0xFFECEAF2),
    inverseOnSurface = Color(0xFF1B1B21),
)

private val Light = lightColorScheme(
    primary = Color(0xFFB4234B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E1),
    onPrimaryContainer = Color(0xFF3F0016),
    secondary = Color(0xFF5B4BB0),
    secondaryContainer = Color(0xFFE5DEFF),
    tertiary = Color(0xFF006B5F),
    background = Color(0xFFFBF8FA),
    surface = Color(0xFFFBF8FA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F2F5),
    surfaceContainer = Color(0xFFEFECF0),
    surfaceContainerHigh = Color(0xFFE9E6EA),
    surfaceContainerHighest = Color(0xFFE3E0E5),
)

private val Base = Typography()
private val NagareTypography = Typography(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.Bold),
    headlineLarge = Base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
)

private val NagareShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isAppInDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun NagareTheme(
    mode: ThemeMode = ThemeMode.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = isAppInDarkTheme(mode)
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, typography = NagareTypography, shapes = NagareShapes, content = content)
}
