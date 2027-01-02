package io.github.cyberowl7.nagare.player

import androidx.media3.common.Format
import androidx.media3.common.VideoSize
import org.junit.Assert.assertEquals
import org.junit.Test

class PictureSizeTest {
    private fun format(width: Int, height: Int, pixel: Float = 1f, turned: Int = 0) =
        Format.Builder().setWidth(width).setHeight(height).setPixelWidthHeightRatio(pixel).setRotationDegrees(turned).build()

    @Test
    fun `a video's shape is known from its format`() {
        assertEquals(16 / 9f, shownSize(format(1920, 1080)).ratio, 0.001f)
        assertEquals(16 / 9f, shownSize(format(720, 480, pixel = 32 / 27f)).ratio, 0.001f) // a DVD's wide pixels
        assertEquals(9 / 16f, shownSize(format(1920, 1080, turned = 90)).ratio, 0.001f)
        assertEquals(VideoSize.UNKNOWN, shownSize(Format.Builder().build()))
        assertEquals(0f, VideoSize.UNKNOWN.ratio, 0f)
    }
}
