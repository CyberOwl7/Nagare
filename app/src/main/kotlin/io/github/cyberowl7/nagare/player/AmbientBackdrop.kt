package io.github.cyberowl7.nagare.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.cyberowl7.nagare.core.model.DebugLog
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Fills the player's black bars with a blurred copy of the picture, kept in step with the video: once per video frame
 * while [playing] (at most [MAX_FPS]), the frame shown is copied from [surface] into a small bitmap (PixelCopy scales
 * it on the GPU), blurred and lightly smoothed over time on the CPU ([AmbientBlur]), and drawn stretched over the
 * screen and dimmed. No cross-fades (they dimmed the picture between updates, so it pulsed) and no full-screen GPU blur.
 * The video's surface covers it where the picture is, so it only shows in the bars. Paused, it copies once and stops;
 * while the picture fills the screen (zoomed in, or a screen of its shape) there are no bars, and nothing is copied.
 * Nor while the player is off the screen, with only its sound playing.
 */
@Composable
fun AmbientBackdrop(surface: () -> SurfaceView?, playing: Boolean, frameRate: () -> Float, modifier: Modifier = Modifier) {
    val frames = remember { AmbientFrames() }
    DisposableEffect(Unit) { onDispose { frames.release() } }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(playing, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val view = surface()
                // Paused, also behind a picture that fills the screen: zooming out then shows bars, and nothing copies again.
                val needed = !playing || view?.fills(screen) != true
                if (needed && view != null && view.holder.surface?.isValid == true && view.width > 0) frames.capture(view)
                if (!playing) break
                delay(frameIntervalMs(frameRate()))
            }
        }
    }
    Canvas(modifier.fillMaxSize().onSizeChanged { screen = it }) {
        val bitmap = frames.front // a state: each new frame redraws (only this layer)
        if (bitmap != null) {
            drawImage(
                bitmap.asImageBitmap(),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.Low, // bilinear: smooth over an already blurred picture
            )
        }
        drawRect(Color.Black.copy(alpha = DIM))
    }
}

/** Whether this picture, centred on a [screen] and zoomed and moved by its scale and translation, leaves no bar. */
private fun View.fills(screen: IntSize): Boolean =
    fillsAxis(width * scaleX, translationX, screen.width) && fillsAxis(height * scaleY, translationY, screen.height)

/** Whether a picture [size] px long, moved by [offset] from the middle, covers [screen] px (a pixel short is no bar). */
internal fun fillsAxis(size: Float, offset: Float, screen: Int): Boolean = screen > 0 && size / 2 - abs(offset) >= screen / 2f - 1

/** Time between copies: one per video frame, between [MIN_FPS] and [MAX_FPS] (30 when the rate isn't known). */
internal fun frameIntervalMs(fps: Float): Long {
    val rate = if (fps.isNaN() || fps <= 0f) DEFAULT_FPS else fps.coerceIn(MIN_FPS, MAX_FPS)
    return (1000f / rate).roundToInt().toLong()
}

/** Two bitmaps: one drawn ([front]) while the next frame is copied into the other, so a copy never shows half done. */
private class AmbientFrames {
    private val buffers = Array(2) { Bitmap.createBitmap(AmbientBlur.WIDTH, AmbientBlur.HEIGHT, Bitmap.Config.ARGB_8888)
        // Video has no see-through parts, whatever the copy says: read as see-through, its pixels would be black.
        .apply { setHasAlpha(false) } }
    private val blur = AmbientBlur(AmbientBlur.WIDTH, AmbientBlur.HEIGHT)
    private val pixels = IntArray(AmbientBlur.WIDTH * AmbientBlur.HEIGHT)
    private val previous = IntArray(pixels.size)
    private var hasPrevious = false
    private var back = 0
    var front: Bitmap? by mutableStateOf(null, neverEqualPolicy())
        private set

    /** One capture at a time: a cancelled one's blur keeps running on [pixels] until it finishes. */
    private val busy = Mutex()

    suspend fun capture(view: SurfaceView) = busy.withLock {
        val target = buffers[back]
        val result = suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(view, target, { cont.resume(it) }, Handler(Looper.getMainLooper()))
            }.onFailure { cont.resume(PixelCopy.ERROR_UNKNOWN) }
        }
        if (result == PixelCopy.SUCCESS) target.getPixels(pixels, 0, AmbientBlur.WIDTH, 0, 0, AmbientBlur.WIDTH, AmbientBlur.HEIGHT)
        if (DebugLog.enabled) logResult(result, view)
        if (result != PixelCopy.SUCCESS) return@withLock
        // The CPU work, off the main thread. Only the arrays: the bitmaps stay on the main thread, where [release]
        // recycles them (cancelled here, it throws on the way back, before touching them).
        withContext(Dispatchers.Default) {
            blur.blur(pixels, AmbientBlur.RADIUS)
            if (hasPrevious) AmbientBlur.smooth(pixels, previous)
            pixels.copyInto(previous)
        }
        hasPrevious = true
        target.setPixels(pixels, 0, AmbientBlur.WIDTH, 0, 0, AmbientBlur.WIDTH, AmbientBlur.HEIGHT)
        front = target
        back = 1 - back
    }

    private var logged: String? = null

    /** Debug mode: why the bars are black, when they are. */
    private fun logResult(result: Int, view: SurfaceView) {
        val line = when {
            result != PixelCopy.SUCCESS -> "copy failed with $result"
            pixels.all { it and 0xFFFFFF == 0 } -> "copied a black picture"
            else -> "copied a picture"
        }
        if (line == logged) return
        logged = line
        DebugLog.log("ambient") { "$line, from ${view.width}x${view.height}" }
    }

    fun release() {
        front = null
        buffers.forEach { it.recycle() }
    }
}

/**
 * The CPU side of the fill, on a small [w] × [h] ARGB picture (plain arrays, so it's testable off the device; the
 * scratch arrays are reused, so a frame allocates nothing).
 */
internal class AmbientBlur(private val w: Int, private val h: Int) {
    private val r = IntArray(w * h)
    private val g = IntArray(w * h)
    private val b = IntArray(w * h)
    private val channels = arrayOf(r, g, b)
    private val tmp = IntArray(maxOf(w, h))

    /** Three box-blur passes each way (close to a Gaussian), edges clamped; opaque result. */
    fun blur(argb: IntArray, radius: Int) {
        for (i in argb.indices) {
            val c = argb[i]
            r[i] = c shr 16 and 0xFF
            g[i] = c shr 8 and 0xFF
            b[i] = c and 0xFF
        }
        repeat(3) {
            for (ch in channels) {
                for (y in 0 until h) boxLine(ch, y * w, 1, w, radius)
                for (x in 0 until w) boxLine(ch, x, w, h, radius)
            }
        }
        for (i in argb.indices) argb[i] = (0xFF shl 24) or (r[i] shl 16) or (g[i] shl 8) or b[i]
    }

    /** A running-sum box blur along one line of [n] values starting at [start], [step] apart. */
    private fun boxLine(ch: IntArray, start: Int, step: Int, n: Int, radius: Int) {
        for (i in 0 until n) tmp[i] = ch[start + i * step]
        val width = 2 * radius + 1
        var sum = 0
        for (k in -radius..radius) sum += tmp[k.coerceIn(0, n - 1)]
        for (i in 0 until n) {
            ch[start + i * step] = sum / width
            sum += tmp[(i + radius + 1).coerceAtMost(n - 1)] - tmp[(i - radius).coerceAtLeast(0)]
        }
    }

    companion object {
        const val WIDTH = 96
        const val HEIGHT = 54
        const val RADIUS = 4
        /** Share of the new frame when smoothing: enough of the old one to calm the shimmer of a tiny copy, little lag. */
        const val NEW_WEIGHT = 0.7f

        /** Moves [current] only part way from [previous] (per channel). */
        fun smooth(current: IntArray, previous: IntArray) {
            val k = (NEW_WEIGHT * 256).toInt()
            for (i in current.indices) {
                val c = current[i]
                val p = previous[i]
                val r = (p shr 16 and 0xFF) + (((c shr 16 and 0xFF) - (p shr 16 and 0xFF)) * k shr 8)
                val g = (p shr 8 and 0xFF) + (((c shr 8 and 0xFF) - (p shr 8 and 0xFF)) * k shr 8)
                val b = (p and 0xFF) + (((c and 0xFF) - (p and 0xFF)) * k shr 8)
                current[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
}

private const val DIM = 0.45f
private const val DEFAULT_FPS = 30f
private const val MIN_FPS = 10f
private const val MAX_FPS = 60f
