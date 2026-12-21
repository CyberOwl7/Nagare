package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.google.common.truth.Truth.assertThat
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AssClockRendererTest {
    private var nowMs = 0L
    private val drawn = mutableListOf<Long>()
    private val handler = AssHandler(AssRenderType.OVERLAY_OPEN_GL).apply { videoTimeCallback = { drawn += it } }
    private val delay = SubtitleDelay()
    private val renderer = AssClockRenderer(handler, delay) { nowMs }

    private fun render(ms: Long) = renderer.render(1_000_000_000_000L + ms * 1000, 0)

    @Test
    fun `every seek draws, also while paused`() {
        for (ms in listOf(5_000L, 9_000L, 2_000L, 7_000L, 1_000L)) {
            drawn.clear()
            renderer.resetPosition(1_000_000_000_000L + ms * 1000)
            render(ms)
            assertThat(drawn).contains(ms * 1000)
        }
    }

    @Test
    fun `a paused picture is drawn again now and then`() {
        render(5_000)
        drawn.clear()
        render(5_000)
        assertThat(drawn).isEmpty()
        nowMs += 1_000
        render(5_000)
        assertThat(drawn).containsExactly(5_000_000L)
    }

    @Test
    fun `the delay moves the clock back`() {
        delay.ms = 1_500
        render(5_000)
        assertThat(drawn).contains(3_500_000L)
    }
}
