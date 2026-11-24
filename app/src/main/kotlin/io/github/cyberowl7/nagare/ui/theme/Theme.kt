package io.github.cyberowl7.nagare.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Dark = darkColorScheme(
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF0B1A33),
    secondary = Color(0xFFC9A7FF),
    tertiary = Color(0xFFFFB4D2),
    background = Color(0xFF12111A),
    surface = Color(0xFF12111A),
    surfaceContainer = Color(0xFF1C1B25),
    surfaceContainerHigh = Color(0xFF25242F),
)

private val Light = lightColorScheme(
    primary = Color(0xFF2F5DB8),
    secondary = Color(0xFF6B4FA8),
    tertiary = Color(0xFF9C3F6B),
)

@Composable
fun NagareTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
