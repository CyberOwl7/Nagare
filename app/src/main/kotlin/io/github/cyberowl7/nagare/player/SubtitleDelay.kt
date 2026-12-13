package io.github.cyberowl7.nagare.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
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
) : RenderersFactory {
    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers = base.createRenderers(eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput)
        val shifted = renderers.map { if (it.trackType == C.TRACK_TYPE_TEXT) DelayedTextRenderer(it, delay) else it }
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

/** A text renderer that renders the cues of [delay] earlier in the stream, so they show [delay] later. */
@OptIn(UnstableApi::class)
private class DelayedTextRenderer(renderer: Renderer, private val delay: SubtitleDelay) : ForwardingRenderer(renderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - delay.us, elapsedRealtimeUs)
    }
}

/** ass-media's `AssRenderer`, shifted: libass draws the events of [delay] earlier. */
@OptIn(UnstableApi::class)
private class AssClockRenderer(private val handler: AssHandler, private val delay: SubtitleDelay) : NoSampleRenderer() {
    override fun getName() = "AssRenderer"

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        // ass-media's own renderer takes off Media3's renderer offset (10^12 µs) this way.
        handler.videoTime = (positionUs - RENDERER_OFFSET_US - delay.us).coerceAtLeast(0)
    }

    private companion object {
        const val RENDERER_OFFSET_US = 1_000_000_000_000L
    }
}
