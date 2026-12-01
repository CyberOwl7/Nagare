package io.github.cyberowl7.nagare.ui.components

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Blur unwatched episodes' thumbnails and descriptions (Settings → Appearance); set by MainActivity. */
val LocalSpoilerBlur = staticCompositionLocalOf { true }

/**
 * Hides what an unwatched episode shows when [hidden] and spoiler blur is on: blurred on Android 12 and later, which
 * can blur; covered on older versions, which can't.
 */
@Composable
fun Modifier.spoiler(hidden: Boolean, radius: Dp = 16.dp): Modifier {
    if (!hidden || !LocalSpoilerBlur.current) return this
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return blur(radius, BlurredEdgeTreatment.Rectangle)
    val cover = MaterialTheme.colorScheme.surfaceContainerHighest
    return drawWithContent {
        drawContent()
        drawRect(cover)
    }
}
