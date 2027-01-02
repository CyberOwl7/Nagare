package io.github.cyberowl7.nagare.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Media3's renderers with the FFmpeg decoder for the sound the phone can't decode (DTS, TrueHD) on an audio sink of its
 * own, which lifts surround sound ([SurroundLiftProcessor]).
 */
@OptIn(UnstableApi::class)
class NagareRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
        val lifted = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf<AudioProcessor>(SurroundLiftProcessor())).build()
        out += FfmpegAudioRenderer(eventHandler, eventListener, lifted)
    }
}

/**
 * Brings surround sound from FFmpeg up to the level of the phone's Dolby decoder. That one raises AC-3 and E-AC-3 the
 * way TVs do (dialogue from −31 to −20 dB, less where the file says its dialogue is louder), and FFmpeg plays what's in
 * the file: DTS and TrueHD were 10 dB quieter than the AC-3 track of the same sound (phone test, 2027-01-01). Stereo is
 * mixed louder to begin with and stays as it is.
 */
@OptIn(UnstableApi::class)
class SurroundLiftProcessor : BaseAudioProcessor() {
    private var lift: PeakLift? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount > 2) inputAudioFormat
        else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() {
        lift = if (inputAudioFormat.channelCount > 2) PeakLift(inputAudioFormat.channelCount, inputAudioFormat.sampleRate) else null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val samples = ShortArray(inputBuffer.remaining() / 2)
        inputBuffer.asShortBuffer().get(samples)
        inputBuffer.position(inputBuffer.limit())
        put(lift?.process(samples) ?: samples)
    }

    override fun onQueueEndOfStream() {
        lift?.finish()?.let(::put)
    }

    private fun put(samples: ShortArray) {
        if (samples.isEmpty()) return
        val out = replaceOutputBuffer(samples.size * 2)
        out.asShortBuffer().put(samples)
        out.position(0).limit(samples.size * 2)
    }

    override fun onReset() {
        lift = null
    }
}

/**
 * Raises interleaved 16-bit sound by [gain] and holds loud moments back so that it doesn't clip, neither in a channel
 * nor in the stereo the phone mixes 5.1 and 7.1 down to. It looks one [BLOCK_MS] block ahead, so the gain is down before
 * a peak comes; what was loud enough without it is left as it was, never made quieter.
 */
internal class PeakLift(private val channels: Int, sampleRate: Int, private val gain: Float = GAIN) {
    private val blockSize = max(1, sampleRate * BLOCK_MS / 1000) * channels
    private var current = ShortArray(blockSize)
    private var hasCurrent = false
    private var next = ShortArray(blockSize)
    private var filled = 0

    /** The most gain [current] bears, and the gain where it starts. */
    private var limit = gain
    private var start = gain

    /** [input]'s sound raised, a block or so late: what comes out is what's certain by now. */
    fun process(input: ShortArray): ShortArray {
        val out = ShortArray((filled + input.size) / blockSize * blockSize)
        var written = 0
        var read = 0
        while (read < input.size) {
            val n = min(input.size - read, blockSize - filled)
            input.copyInto(next, filled, read, read + n)
            filled += n
            read += n
            if (filled == blockSize) written += advance(out, written)
        }
        return if (written == out.size) out else out.copyOf(written)
    }

    /** What's left at the end of the sound. */
    fun finish(): ShortArray {
        val rest = filled
        next.fill(0, rest)
        val out = ShortArray((if (hasCurrent) blockSize else 0) + rest)
        val written = advance(out, 0)
        if (rest > 0) for (i in 0 until rest) out[written + i] = raise(current[i], start)
        hasCurrent = false
        filled = 0
        limit = gain
        start = gain
        return out
    }

    /** Writes [current] to [out] at [at], now that the block after it is known, which takes its place. */
    private fun advance(out: ShortArray, at: Int): Int {
        val most = (CEILING / max(1f, peak(next, filled))).coerceIn(1f, gain)
        val nextLimit = if (hasCurrent) min(most, limit * RELEASE) else most
        var written = 0
        if (hasCurrent) {
            val end = min(limit, nextLimit)
            for (i in 0 until blockSize) out[at + i] = raise(current[i], start + (end - start) * (i / channels) * channels / blockSize)
            start = end
            written = blockSize
        } else {
            start = nextLimit
        }
        limit = nextLimit
        val free = current
        current = next
        next = free
        hasCurrent = true
        filled = 0
        return written
    }

    private fun raise(sample: Short, by: Float): Short = (sample * by).roundToInt().coerceIn(-32768, 32767).toShort()

    private fun peak(block: ShortArray, size: Int): Float {
        var most = 0f
        for (i in 0 until size) most = max(most, abs(block[i].toFloat()))
        // Front left, front right, centre, LFE, then the left and right of each pair behind.
        if (channels == 6 || channels == 8) {
            for (f in 0 until size step channels) {
                val middle = block[f + 2] * MINUS_3_DB + block[f + 3] * 0.5f
                var left = block[f] + middle
                var right = block[f + 1] + middle
                for (c in 4 until channels step 2) {
                    left += block[f + c] * MINUS_3_DB
                    right += block[f + c + 1] * MINUS_3_DB
                }
                most = max(most, max(abs(left), abs(right)))
            }
        }
        return most
    }

    companion object {
        /**
         * The Dolby decoder adds 11 dB to a file marked as having its dialogue at −31 dB (ffmpeg's default), 7 dB at
         * −27 dB (most films): between the two.
         */
        const val GAIN_DB = 9f
        val GAIN = 10f.pow(GAIN_DB / 20)
        const val BLOCK_MS = 5
        private const val MINUS_3_DB = 0.7071f

        /** −1 dB. */
        const val CEILING = 29_200f

        /** Per block, about 10 dB a second. */
        private const val RELEASE = 1.0058f
    }
}
