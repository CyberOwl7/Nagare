package io.github.cyberowl7.nagare.player

import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurroundLiftTest {
    private val rate = 48_000

    /** 5.1 sound of a second, every channel a sine of [level] (0 to 1) at [frame]. */
    private fun sound(frames: Int = rate, level: (frame: Int) -> Double) = ShortArray(frames * 6) { i ->
        (sin(2 * PI * 440 * (i / 6) / rate) * level(i / 6) * 32767).toInt().toShort()
    }

    private fun lifted(input: ShortArray, chunk: Int = 1000 * 6): ShortArray {
        val lift = PeakLift(6, rate)
        val parts = input.toList().chunked(chunk).map { lift.process(it.toShortArray()) } + lift.finish()
        return parts.flatMap { it.toList() }.toShortArray()
    }

    @Test
    fun `quiet surround sound is raised by the full gain, every sample of it in its place`() {
        val input = sound(rate + 77) { 0.05 }
        val out = lifted(input)
        assertEquals(input.size, out.size)
        for (i in input.indices step 97) assertEquals(input[i] * PeakLift.GAIN, out[i].toFloat(), 1f)
        assertArrayEquals(out, lifted(input, chunk = 6)) // whatever pieces it comes in
    }

    @Test
    fun `a loud moment isn't clipped, nor made quieter than it was`() {
        // Quiet, then suddenly loud in all channels, whose stereo mix is almost three times as loud.
        val input = sound(3 * rate) { if (it in rate until rate + rate / 2) 0.3 else 0.02 }
        val out = lifted(input)
        var mixed = 0f
        for (f in out.indices step 6) mixed = maxOf(mixed, abs(out[f] + 0.7071f * out[f + 2] + 0.5f * out[f + 3] + 0.7071f * out[f + 4]))
        assertTrue("the stereo mix reaches $mixed", mixed <= PeakLift.CEILING + 10)
        for (i in input.indices) assertTrue(abs(out[i].toInt()) >= abs(input[i].toInt()))
        // Back to the full gain within two seconds.
        assertEquals(input[input.size - 600] * PeakLift.GAIN, out[out.size - 600].toFloat(), 1f)
    }

    @Test
    fun `full-scale sound stays as it is`() {
        val input = sound { 1.0 }
        assertArrayEquals(input, lifted(input))
    }

    @Test
    fun `only surround sound goes through it`() {
        val p = SurroundLiftProcessor()
        p.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        p.flush()
        assertFalse(p.isActive)
        p.configure(AudioProcessor.AudioFormat(rate, 6, C.ENCODING_PCM_16BIT))
        p.flush()
        assertTrue(p.isActive)

        val input = sound(4_000) { 0.05 }
        val bytes = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        bytes.asShortBuffer().put(input)
        p.queueInput(bytes)
        assertFalse(bytes.hasRemaining())
        val out = mutableListOf<Short>()
        fun drain() = p.output.let { b -> while (b.hasRemaining()) out += b.short }
        drain()
        p.queueEndOfStream()
        drain()
        assertTrue(p.isEnded)
        assertEquals(input.size, out.size)
        assertEquals(input[3_001] * PeakLift.GAIN, out[3_001].toFloat(), 1f)
    }

    @Test
    fun `prompts leave two lines of subtitles free on a wide screen`() {
        assertEquals(74.86f, subtitleLift(411.dp, upright = false, bottomOffset = 0.08f).value, 0.1f)
        assertEquals(0.dp, subtitleLift(914.dp, upright = true, bottomOffset = 0.08f))
        assertTrue(subtitleLift(411.dp, upright = false, bottomOffset = 0.3f) > 150.dp) // plain subtitles moved up
    }
}
