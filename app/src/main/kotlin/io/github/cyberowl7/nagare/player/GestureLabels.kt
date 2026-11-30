package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.data.SideDoubleTap
import io.github.cyberowl7.nagare.core.data.SideSwipe
import io.github.cyberowl7.nagare.core.data.UpDownSwipe

/** Names of the gesture choices, shared by Settings → Player gestures and the player's own Gestures page. */
object GestureLabels {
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
        SideDoubleTap.SEEK -> "Back or forward 10 s"
        SideDoubleTap.EPISODES -> "Previous or next episode"
    }

    fun hold(speed: Float) = if (speed <= 0f) "Off" else "Play at ${speedLabel(speed)} while held"
}
