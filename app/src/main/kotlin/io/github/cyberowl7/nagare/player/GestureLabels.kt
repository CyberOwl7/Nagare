package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.data.HOLD_SPEEDS
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SideDoubleTap
import io.github.cyberowl7.nagare.core.data.SideSwipe
import io.github.cyberowl7.nagare.core.data.UpDownSwipe

/** One gesture with several choices: its title, its options and their names, and where it sits in [PlayerGestures]. */
class GestureChoice<T>(
    val title: String,
    val options: List<T>,
    val name: (T) -> String,
    val get: (PlayerGestures) -> T,
    val set: (PlayerGestures, T) -> PlayerGestures,
)

/** The gesture choices and their names, shared by Settings → Player gestures and the player's own Gestures page. */
object GestureLabels {
    /** Each one's choices, in the order both pages show them (the swipes only while [PlayerGestures.swipes] is on). */
    fun choices(g: PlayerGestures): List<GestureChoice<*>> = listOfNotNull(
        GestureChoice("Swipe sideways", SideSwipe.entries, ::side, { it.sideSwipe }, { p, v -> p.copy(sideSwipe = v) }).takeIf { g.swipes },
        GestureChoice("Swipe up or down, left half", UpDownSwipe.entries, ::upDown, { it.leftSwipe }, { p, v -> p.copy(leftSwipe = v) }).takeIf { g.swipes },
        GestureChoice("Swipe up or down, right half", UpDownSwipe.entries, ::upDown, { it.rightSwipe }, { p, v -> p.copy(rightSwipe = v) }).takeIf { g.swipes },
        GestureChoice("Double tap left or right", SideDoubleTap.entries, ::doubleTap, { it.sideDoubleTap }, { p, v -> p.copy(sideDoubleTap = v) }),
        GestureChoice("Touch and hold", HOLD_SPEEDS, ::hold, { it.holdSpeed }, { p, v -> p.copy(holdSpeed = v) }),
    )

    const val SWIPES = "Swipe gestures"
    const val MIDDLE_DOUBLE_TAP = "Double tap the middle to play or pause"
    const val PINCH = "Pinch to zoom"

    fun side(v: SideSwipe) = when (v) {
        SideSwipe.OFF -> "Off"
        SideSwipe.SEEK -> "Seek"
        SideSwipe.EPISODES -> "Change episode (right: next, left: previous)"
    }

    fun upDown(v: UpDownSwipe) = when (v) {
        UpDownSwipe.OFF -> "Off"
        UpDownSwipe.BRIGHTNESS -> "Brightness"
        UpDownSwipe.VOLUME -> "Volume"
        UpDownSwipe.CLOSE -> "Swipe down to close the player"
    }

    fun doubleTap(v: SideDoubleTap) = when (v) {
        SideDoubleTap.OFF -> "Off"
        SideDoubleTap.SEEK -> "Back or forward 5 s"
        SideDoubleTap.SEEK_10 -> "Back or forward 10 s"
        SideDoubleTap.EPISODES -> "Previous or next episode"
    }

    fun hold(speed: Float) = if (speed <= 0f) "Off" else "Play at ${speedLabel(speed)} while held"
}
