package io.github.cyberowl7.nagare.player

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Fills the player's black bars with a blurred copy of the picture. About once a second while [playing], the frame
 * is copied from [surface] into a tiny bitmap (PixelCopy scales it on the GPU) and drawn stretched over the screen,
 * blurred and dimmed. The video's own surface covers it where the picture is, so it only shows in the bars. Nothing
 * runs while paused, and the cost is one 96 × 54 copy a second.
 */
@Composable
fun AmbientBackdrop(surface: () -> SurfaceView?, playing: Boolean, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(playing) {
        while (playing) {
            val view = surface()
            if (view != null && view.holder.surface?.isValid == true && view.width > 0) {
                copyFrame(view)?.let { frame = it }
            }
            delay(FRAME_INTERVAL_MS)
        }
    }
    Box(modifier.fillMaxSize()) {
        Crossfade(frame, animationSpec = tween(600), label = "ambient") { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    // Android 12+ blurs on the GPU; before, the tiny bitmap stretched is soft enough.
                    modifier = Modifier.fillMaxSize().then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(48.dp) else Modifier),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
    }
}

private suspend fun copyFrame(view: SurfaceView): Bitmap? {
    val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val result = suspendCancellableCoroutine { cont ->
        runCatching {
            PixelCopy.request(view, bitmap, { cont.resume(it) }, Handler(Looper.getMainLooper()))
        }.onFailure { cont.resume(PixelCopy.ERROR_UNKNOWN) }
    }
    return bitmap.takeIf { result == PixelCopy.SUCCESS }
}

private const val WIDTH = 96
private const val HEIGHT = 54
private const val FRAME_INTERVAL_MS = 1_000L
