package io.github.cyberowl7.nagare.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.UiSize

/** Sizes that change with Settings → Appearance → Size, besides the overall scale. */
data class UiDims(
    /** Vertical padding of list rows (episodes, history). */
    val rowPadding: Dp,
    /** Width of episode thumbnails. */
    val episodeThumb: Dp,
    /** Width of posters in rails. */
    val posterWidth: Dp,
    /** Smallest poster width in grids (more columns when smaller). */
    val gridMin: Dp,
) {
    companion object {
        fun of(size: UiSize) = when (size) {
            UiSize.COMPACT -> UiDims(rowPadding = 4.dp, episodeThumb = 132.dp, posterWidth = 104.dp, gridMin = 92.dp)
            UiSize.STANDARD -> UiDims(rowPadding = 8.dp, episodeThumb = 156.dp, posterWidth = 124.dp, gridMin = 112.dp)
            UiSize.COMFY -> UiDims(rowPadding = 12.dp, episodeThumb = 172.dp, posterWidth = 140.dp, gridMin = 132.dp)
        }
    }
}

val LocalUiDims = staticCompositionLocalOf { UiDims.of(UiSize.STANDARD) }

/**
 * Applies [size] below: scales everything (text, icons, spacing) by its factor, the way Android's display size
 * setting does but for Nagare only, and provides the matching [UiDims].
 */
@Composable
fun ProvideUiSize(size: UiSize, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * size.scale, base.fontScale),
        LocalUiDims provides UiDims.of(size),
        content = content,
    )
}
