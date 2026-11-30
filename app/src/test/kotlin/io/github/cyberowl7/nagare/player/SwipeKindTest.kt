package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SideSwipe
import io.github.cyberowl7.nagare.core.data.UpDownSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeKindTest {
    private val w = 1000f

    @Test
    fun `the defaults are what the player always did`() {
        val g = PlayerGestures()
        assertEquals(GestureKind.SEEK, swipeKind(g, dx = 40f, dy = 5f, startX = 500f, width = w))
        assertEquals(GestureKind.BRIGHTNESS, swipeKind(g, dx = 2f, dy = -40f, startX = 100f, width = w))
        assertEquals(GestureKind.VOLUME, swipeKind(g, dx = 2f, dy = 40f, startX = 900f, width = w))
    }

    @Test
    fun `sideways can change episode or be off`() {
        assertEquals(GestureKind.EPISODE, swipeKind(PlayerGestures(sideSwipe = SideSwipe.EPISODES), -40f, 3f, 500f, w))
        assertNull(swipeKind(PlayerGestures(sideSwipe = SideSwipe.OFF), 40f, 3f, 500f, w))
    }

    @Test
    fun `each half is set on its own, and close only goes down`() {
        val g = PlayerGestures(leftSwipe = UpDownSwipe.OFF, rightSwipe = UpDownSwipe.CLOSE)
        assertNull(swipeKind(g, 0f, 40f, 100f, w))
        assertEquals(GestureKind.CLOSE, swipeKind(g, 0f, 40f, 900f, w))
        assertNull(swipeKind(g, 0f, -40f, 900f, w))
    }
}
