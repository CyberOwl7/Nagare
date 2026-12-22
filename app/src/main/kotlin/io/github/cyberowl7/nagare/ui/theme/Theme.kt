package io.github.cyberowl7.nagare.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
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
import io.github.cyberowl7.nagare.core.data.AppFont
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import io.github.cyberowl7.nagare.core.data.ThemeMode
import java.util.Calendar

// Nagare's own palette: near-black surfaces so artwork carries the colour, with a sakura-pink accent.
private val Dark = darkColorScheme(
    primary = Color(0xFFFF6F91),
    onPrimary = Color(0xFF3A0614),
    primaryContainer = Color(0xFF5C1A2E),
    onPrimaryContainer = Color(0xFFFFD9E1),
    // The accent toned down, as the colour themes have it: chips and secondary buttons stay out of the way.
    secondary = Color(0xFFE3BDC7),
    onSecondary = Color(0xFF422931),
    secondaryContainer = Color(0xFF3B2A31),
    onSecondaryContainer = Color(0xFFFFD9E1),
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
    secondary = Color(0xFF7A5660),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6DCE2),
    onSecondaryContainer = Color(0xFF2E151C),
    tertiary = Color(0xFF006B5F),
    onTertiary = Color.White,
    // Set, or Material's default pink takes its place, which looks like primaryContainer.
    tertiaryContainer = Color(0xFFB5EFE4),
    onTertiaryContainer = Color(0xFF00201B),
    background = Color(0xFFFBF8FA),
    surface = Color(0xFFFBF8FA),
    surfaceVariant = Color(0xFFEBE4E7),
    onSurfaceVariant = Color(0xFF5A5257),
    outline = Color(0xFF857A7E),
    outlineVariant = Color(0xFFDDD5D9),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F2F5),
    surfaceContainer = Color(0xFFEFECF0),
    surfaceContainerHigh = Color(0xFFE9E6EA),
    surfaceContainerHighest = Color(0xFFE3E0E5),
)

private val Base = Typography()
// Text sits a little tighter than Material's defaults, whose wide letter spacing looks loose in lists.
private val NagareTypography = Typography(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.Bold),
    headlineLarge = Base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = Base.bodyLarge.copy(letterSpacing = 0.sp),
    bodyMedium = Base.bodyMedium.copy(letterSpacing = 0.sp),
    bodySmall = Base.bodySmall.copy(letterSpacing = 0.1.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelMedium = Base.labelMedium.copy(letterSpacing = 0.1.sp),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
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

/**
 * Light or dark ([AppSettings.themeMode]), then the colours: Nagare's own, Material You (Android 12+; Nagare's before
 * that), or one of Slimstream's colour themes ([PALETTES]; Seasonal picks the season's). With "black background"
 * on, a colour theme's dark mode uses near-black surfaces faintly tinted with its accent ([deepDark]); Nagare's own
 * is near-black already. The font and text size apply on top of the phone's own.
 */
@Composable
fun NagareTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val dark = isAppInDarkTheme(settings.themeMode)
    val context = LocalContext.current
    val scheme = remember(settings.colourTheme, settings.hemisphere, settings.blackDark, dark) {
        colourScheme(settings.colourTheme, settings.hemisphere, settings.blackDark, dark, context)
    }
    val type = remember(settings.font) { NagareTypography.withFont(fontFamilyOf(settings.font)) }
    val density = LocalDensity.current
    val scaled = remember(density, settings.textScale) { Density(density.density, density.fontScale * settings.textScale / 100f) }
    CompositionLocalProvider(LocalDensity provides scaled) {
        MaterialTheme(colorScheme = scheme, typography = type, shapes = NagareShapes, content = content)
    }
}

/** The theme [colour] stands for: Seasonal resolved to [month]'s season, Material You without Android 12 to Nagare's. */
fun resolvedColour(
    colour: ColourTheme,
    hemisphere: Hemisphere,
    month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    sdk: Int = Build.VERSION.SDK_INT,
): ColourTheme = when {
    colour == ColourTheme.SEASONAL -> Seasons.of(month, Seasons.isSouth(hemisphere))
    colour == ColourTheme.DYNAMIC && sdk < Build.VERSION_CODES.S -> ColourTheme.NAGARE
    else -> colour
}

private fun colourScheme(colour: ColourTheme, hemisphere: Hemisphere, blackDark: Boolean, dark: Boolean, context: Context): ColorScheme {
    val resolved = resolvedColour(colour, hemisphere)
    val palette = PALETTES[resolved]
    val scheme = when {
        palette != null -> palette.scheme(dark)
        resolved == ColourTheme.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    // Nagare's own dark is near-black already; e-ink's is pure black, without tints.
    return if (dark && blackDark && resolved != ColourTheme.NAGARE && palette?.eink != true) scheme.deepDark() else scheme
}

/** The swatch colour of [colour] in Settings (Dynamic: Material You's primary where there is one). */
fun swatchOf(colour: ColourTheme, hemisphere: Hemisphere, dark: Boolean, context: Context): Color {
    val resolved = resolvedColour(colour, hemisphere)
    val palette = PALETTES[resolved]
    return when {
        palette != null -> if (dark) palette.dark.accent else palette.light.accent
        resolved == ColourTheme.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
        dark -> Dark.primary
        else -> Light.primary
    }
}

/** Dark mode on near-black surfaces faintly tinted with the accent, stepping up evenly to the highest container. */
private fun ColorScheme.deepDark(): ColorScheme {
    val tint = primary
    fun tone(base: Long, amount: Float) = tint.copy(alpha = amount).compositeOver(Color(base))
    return copy(
        background = tone(0xFF09080C, 0.02f),
        surface = tone(0xFF09080C, 0.02f),
        surfaceDim = tone(0xFF09080C, 0.02f),
        surfaceContainerLowest = tone(0xFF050407, 0.02f),
        surfaceContainerLow = tone(0xFF100F14, 0.03f),
        surfaceContainer = tone(0xFF15141A, 0.04f),
        surfaceContainerHigh = tone(0xFF1C1B22, 0.05f),
        surfaceContainerHighest = tone(0xFF25232C, 0.06f),
        surfaceBright = tone(0xFF2C2A33, 0.06f),
        outlineVariant = tone(0xFF2E2C35, 0.05f),
    )
}

private fun fontFamilyOf(font: AppFont): FontFamily? = when (font) {
    AppFont.SYSTEM -> null
    AppFont.SANS_SERIF -> FontFamily.SansSerif
    AppFont.SERIF -> FontFamily.Serif
    AppFont.MONOSPACE -> FontFamily.Monospace
    AppFont.CURSIVE -> FontFamily.Cursive
}

/** Every style of the scale in [family] (null: as it is, Android's own typeface). */
private fun Typography.withFont(family: FontFamily?): Typography {
    if (family == null) return this
    fun TextStyle.f() = copy(fontFamily = family)
    return Typography(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}
