package io.github.cyberowl7.nagare.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
    /** Little room for words (large text, a small screen): what usually sits side by side goes underneath. */
    val tight: Boolean = false,
) {
    /** These sizes on a screen [width] wide (0 while it isn't known), leaving room beside thumbnails for text at [fontScale]. */
    fun fitting(width: Dp, fontScale: Float): UiDims {
        if (width <= 0.dp) return this
        val room = width / fontScale.coerceAtLeast(1f)
        return copy(episodeThumb = minOf(episodeThumb, room * THUMB_SHARE), tight = room < TIGHT_WIDTH)
    }

    companion object {
        private const val THUMB_SHARE = 0.46f
        private val TIGHT_WIDTH = 300.dp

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
    val density = Density(base.density * size.scale, base.fontScale)
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    CompositionLocalProvider(
        LocalDensity provides density,
        LocalUiDims provides UiDims.of(size).fitting(width, base.fontScale),
        content = content,
    )
}

/** What to leave on each side so that a page of text and rows is no wider than [max] (a tablet); 0 on a phone. */
@Composable
fun readableInset(max: Dp = READABLE_WIDTH): Dp {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return ((width - max) / 2).coerceAtLeast(0.dp)
}

private val READABLE_WIDTH = 640.dp

/** The height of a picture across the top of a page: [max], but never most of a low screen (a phone on its side). */
@Composable
fun heroHeight(max: Dp): Dp {
    val screen = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return minOf(max, maxOf(screen * 0.6f, HERO_MIN_HEIGHT))
}

/** Room for a show's poster and title. */
private val HERO_MIN_HEIGHT = 210.dp
