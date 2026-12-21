package io.github.cyberowl7.nagare.player

import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.peerless2012.ass.media.AssHandler

/**
 * How far subtitles are shifted, for releases whose subtitles are out of sync. Positive shows them later, negative
 * earlier. Set from the UI, read on the playback thread.
 */
class SubtitleDelay {
    @Volatile var ms: Long = 0L

    val us: Long get() = ms * 1000

    companion object {
        /** Enough for any release that's merely out of sync; a bigger gap means the wrong subtitles. */
        const val LIMIT_MS = 60_000L
    }
}

/**
 * The renderers of [base], with every text renderer (Media3's subtitles: SRT, WebVTT, PGS, ASS in the Static mode)
 * and libass's clock shifted by [delay]. It replaces ass-media's `AssRenderersFactory`: its `AssRenderer` tells
 * libass the playback position, and here that position is moved by the delay first.
 */
@OptIn(UnstableApi::class)
class SubtitleDelayRenderersFactory(
    private val base: RenderersFactory,
    private val assHandler: AssHandler,
    private val delay: SubtitleDelay,
    private val lines: SubtitleLines,
) : RenderersFactory {
    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers = base.createRenderers(eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput)
        val shifted = renderers.map { if (it.trackType == C.TRACK_TYPE_TEXT) DelayedTextRenderer(it, delay, lines) else it }
        return (shifted + AssClockRenderer(assHandler, delay)).toTypedArray()
    }

    override fun createSecondaryRenderer(
        renderer: Renderer,
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Renderer? = base.createSecondaryRenderer(
        renderer, eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput,
    )
}

/**
 * A text renderer that renders the cues of [delay] earlier in the stream, so they show [delay] later. After a seek it
 * first gets the [lines] already showing there ([CatchUpStream]).
 */
@OptIn(UnstableApi::class)
internal class DelayedTextRenderer(
    renderer: Renderer,
    private val delay: SubtitleDelay,
    private val lines: SubtitleLines,
) : ForwardingRenderer(renderer) {
    private var stream: CatchUpStream? = null
    private var offsetUs = 0L

    private fun wrap(formats: Array<Format>, stream: SampleStream, positionUs: Long, offsetUs: Long): SampleStream {
        this.offsetUs = offsetUs
        this.stream = formats.firstOrNull()?.id?.let { id ->
            CatchUpStream(stream, SubtitleLines.trackKey(id), lines) { delay.us }.apply { startAt(positionUs - offsetUs) }
        }
        return this.stream ?: stream
    }

    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) = super.enable(
        configuration, formats, wrap(formats, stream, positionUs, offsetUs), positionUs, joining, mayRenderStartOfStream,
        startPositionUs, offsetUs, mediaPeriodId,
    )

    override fun replaceStream(
        formats: Array<Format>,
        stream: SampleStream,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) = super.replaceStream(formats, wrap(formats, stream, startPositionUs, offsetUs), startPositionUs, offsetUs, mediaPeriodId)

    /** The player compares this with the stream it gave. */
    override fun getStream(): SampleStream? = super.getStream().let { if (it is CatchUpStream) it.stream else it }

    override fun resetPosition(positionUs: Long) {
        stream?.startAt(positionUs - offsetUs)
        super.resetPosition(positionUs)
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - delay.us, elapsedRealtimeUs)
    }
}

/**
 * ass-media's `AssRenderer`, shifted: libass draws the events of [delay] earlier. It also draws again after a seek and
 * while the position stands still. ass-media draws only on every third change of the position, so a seek while paused could
 * leave the old line up, and a line loaded (or a screen turned back on) while paused didn't show until playback went on.
 */
@OptIn(UnstableApi::class)
internal class AssClockRenderer(
    private val handler: AssHandler,
    private val delay: SubtitleDelay,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : NoSampleRenderer() {
    private var moved = true
    private var lastUs = -1L
    private var lastDrawMs = 0L

    override fun getName() = "AssRenderer"

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        moved = true
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        // ass-media's own renderer takes off Media3's renderer offset (10^12 µs) this way.
        val timeUs = (positionUs - RENDERER_OFFSET_US - delay.us).coerceAtLeast(0)
        val still = timeUs == lastUs
        handler.videoTime = timeUs
        // Unchanged pictures cost little: libass says so, and nothing is drawn.
        if (moved || (still && now() - lastDrawMs >= STILL_REDRAW_MS)) handler.videoTimeCallback?.invoke(timeUs)
        if (moved || !still || now() - lastDrawMs >= STILL_REDRAW_MS) lastDrawMs = now()
        moved = false
        lastUs = timeUs
    }

    private companion object {
        const val RENDERER_OFFSET_US = 1_000_000_000_000L
        const val STILL_REDRAW_MS = 100L
    }
}
