package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * The size of the picture playing. Media3 1.8 never reports one while the video goes through effects (the "Video effect,
 * GPU" subtitle mode), so it's read from the video's format then.
 */
@OptIn(UnstableApi::class)
internal fun pictureSize(player: ExoPlayer): VideoSize =
    player.videoSize.takeIf { it.width > 0 && it.height > 0 } ?: player.videoFormat?.let(::shownSize) ?: VideoSize.UNKNOWN

/** The size a video of this [format] shows at: turned, for one filmed upright. */
@OptIn(UnstableApi::class)
internal fun shownSize(format: Format): VideoSize = when {
    format.width <= 0 || format.height <= 0 -> VideoSize.UNKNOWN
    format.rotationDegrees % 180 == 0 -> VideoSize(format.width, format.height, format.pixelWidthHeightRatio)
    else -> VideoSize(format.height, format.width, 1 / format.pixelWidthHeightRatio)
}

/** Width to height as shown; 0 when unknown, which is what the player view takes for "no shape yet". */
@get:OptIn(UnstableApi::class)
internal val VideoSize.ratio: Float get() = if (width > 0 && height > 0) width * pixelWidthHeightRatio / height else 0f
