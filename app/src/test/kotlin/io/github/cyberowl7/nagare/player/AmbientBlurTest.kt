package io.github.cyberowl7.nagare.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientBlurTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `a flat picture stays the same`() {
        val px = IntArray(20 * 10) { rgb(40, 120, 200) }
        AmbientBlur(20, 10).blur(px, 3)
        assertTrue(px.all { it == rgb(40, 120, 200) })
    }

    @Test
    fun `a bright spot spreads out and keeps about its light`() {
        val w = 21
        val h = 21
        val px = IntArray(w * h) { rgb(0, 0, 0) }
        px[10 * w + 10] = rgb(255, 255, 255)
        AmbientBlur(w, h).blur(px, 2)
        val red = px.map { it shr 16 and 0xFF }
        assertTrue("spread to its neighbours", red[10 * w + 12] > 0)
        assertTrue("no longer a single bright pixel", red[10 * w + 10] < 255)
        // Integer division loses a little at each pass, never more light than there was.
        assertTrue(red.sum() in 1..255)
    }

    @Test
    fun `smoothing moves most of the way to the new frame`() {
        val current = intArrayOf(rgb(200, 100, 0))
        AmbientBlur.smooth(current, intArrayOf(rgb(0, 0, 100)))
        val c = current[0]
        // 70% of the way (179/256), rounded down.
        assertEquals(139, c shr 16 and 0xFF)
        assertEquals(69, c shr 8 and 0xFF)
        assertEquals(30, c and 0xFF)
    }

    @Test
    fun `one copy per video frame, within limits`() {
        assertEquals(42L, frameIntervalMs(23.976f))
        assertEquals(33L, frameIntervalMs(-1f))
        assertEquals(17L, frameIntervalMs(120f))
        assertEquals(100L, frameIntervalMs(2f))
    }

    @Test
    fun `there are bars until the picture covers the screen on both sides`() {
        // A 16:9 picture (1920 wide) on a 2400 px wide screen.
        assertFalse(fillsAxis(1920f, 0f, 2400))
        assertTrue(fillsAxis(1920f * 1.25f, 0f, 2400))
        // Zoomed past the edges, then dragged aside: a bar shows on one side.
        assertTrue(fillsAxis(2496f, 40f, 2400))
        assertFalse(fillsAxis(2496f, -288f, 2400))
        assertTrue(fillsAxis(1079.4f, 0f, 1080)) // rounding, not a bar
        assertFalse(fillsAxis(1920f, 0f, 0)) // the screen isn't measured yet
    }
}
