package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.github.cyberowl7.nagare.core.model.DebugLog

/**
 * Media3's load error policy with [LoadRetry]'s patience: a load that fails is retried quietly (the player buffers)
 * many times before its error stops playback. Errors that retrying can't help (a parse error, a missing file) stay
 * fatal at once, as in Media3; [PlaybackRecovery] deals with those.
 */
@OptIn(UnstableApi::class)
internal class StreamLoadErrorPolicy(
    /** Whether the media has played: until then (a dead link, a host that's down) Media3's default count applies. */
    private val started: () -> Boolean,
    private val subtitles: ExternalSubtitleLoads,
) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val count = loadErrorInfo.errorCount
        val code = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val fatal = super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET || !LoadRetry.retries(code, count)
        if (subtitles.giveUp(loadErrorInfo.loadEventInfo.dataSpec.uri, fatal)) return C.TIME_UNSET
        DebugLog.log("player") { "load failed (${count}x), retrying: ${loadErrorInfo.exception}" }
        return LoadRetry.delayMs(count)
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (started()) LoadRetry.MAX_RETRIES else super.getMinimumLoadableRetryCount(dataType)
}
