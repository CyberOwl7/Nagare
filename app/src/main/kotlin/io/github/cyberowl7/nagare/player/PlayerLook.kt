package io.github.cyberowl7.nagare.player

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import kotlin.math.roundToInt

/** How long the controls take to show and to go. Compose's own fades are springs that take about half a second. */
internal const val SHOW_MS = 120
internal const val HIDE_MS = 90

internal val QuickShow = fadeIn(tween(SHOW_MS, easing = LinearOutSlowInEasing))
internal val QuickHide = fadeOut(tween(HIDE_MS))

/** For what pops up from below: prompts and messages. */
internal val QuickRise = QuickShow + slideInVertically(tween(SHOW_MS, easing = LinearOutSlowInEasing)) { it / 2 }

/** How long a tap waits for a second one before it shows the controls; Android's own wait is 300 ms. */
internal const val DOUBLE_TAP_MS = 200L

/** The touch area over the video ([playerGestures]). */
@Composable
fun PlayerTouchArea(actions: PlayerActions, gestures: PlayerGestures, modifier: Modifier = Modifier) {
    val system = LocalViewConfiguration.current
    val quick = remember(system) {
        object : ViewConfiguration by system {
            override val doubleTapTimeoutMillis get() = minOf(system.doubleTapTimeoutMillis, DOUBLE_TAP_MS)
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides quick) { Box(modifier.playerGestures(actions, gestures)) }
}

/**
 * Keeps clear of the camera cut-out and the system bars by the same amount on both sides, so what's centred is in the
 * middle of the screen, where the picture is. With the plain insets, a cut-out on one side pushed it to the other.
 * [vertical]: the same for top and bottom.
 */
@Composable
fun Modifier.evenSafePadding(vertical: Boolean = false): Modifier {
    val safe = WindowInsets.safeDrawing
    return windowInsetsPadding(remember(safe, vertical) { EvenInsets(safe, vertical) })
}

internal class EvenInsets(private val of: WindowInsets, private val vertical: Boolean) : WindowInsets {
    private fun side(density: Density, direction: LayoutDirection) = maxOf(of.getLeft(density, direction), of.getRight(density, direction))
    private fun edge(density: Density) = maxOf(of.getTop(density), of.getBottom(density))

    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = side(density, layoutDirection)
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = side(density, layoutDirection)
    override fun getTop(density: Density) = if (vertical) edge(density) else of.getTop(density)
    override fun getBottom(density: Density) = if (vertical) edge(density) else of.getBottom(density)
}

/**
 * Up to clear the bottom bar, as far as it has come up ([up], 0 to 1), and by [atLeast] in any case. Read while placing:
 * nothing recomposes for it.
 */
internal fun Modifier.aboveBar(up: State<Float>, atLeast: Dp = 0.dp): Modifier =
    offset { IntOffset(0, -maxOf(BAR_LIFT.toPx() * up.value, atLeast.toPx()).roundToInt()) }

/** How far up from the screen's bottom the prompts ("Skip opening") sit. */
internal val PROMPT_BOTTOM = 32.dp

/**
 * How much higher a prompt goes to leave two lines of subtitles free: it covered the end of a wide line (phone test,
 * 2027-01-01). [bottomOffset] is where plain subtitles start, as a share of the height. None on an upright screen,
 * where the picture is in the middle and the prompt below it.
 */
@Composable
internal fun aboveSubtitles(bottomOffset: Float): Dp {
    val screen = LocalWindowInfo.current.containerSize
    val height = with(LocalDensity.current) { screen.height.toDp() }
    return subtitleLift(height, upright = screen.height > screen.width, bottomOffset)
}

internal fun subtitleLift(height: Dp, upright: Boolean, bottomOffset: Float): Dp =
    if (upright) 0.dp else (height * (bottomOffset + TWO_LINES).coerceIn(0.26f, 0.5f) - PROMPT_BOTTOM).coerceAtLeast(0.dp)

/** Two lines of subtitles, as a share of the picture's height. */
private const val TWO_LINES = 0.18f

private val BAR_LIFT = 84.dp
