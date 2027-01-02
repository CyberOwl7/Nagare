package io.github.cyberowl7.nagare.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Follows the load of a subtitle file added to the episode (from the phone or online): [onLoaded] once it's there,
 * [onBroken] when it can't be loaded. Media3 says neither: it lists the file's track before loading it, and when that
 * fails turns it off, still listed as the one playing. Both are called on the player's thread, once for each file
 * [added]; what goes wrong after it loaded (read again after a dropped connection) isn't the file's fault.
 */
@OptIn(UnstableApi::class)
internal class ExternalSubtitleLoads(private val onLoaded: () -> Unit, private val onBroken: () -> Unit) : AnalyticsListener {
    /** These are also used by the player's loading threads, through [giveUp]. */
    @Volatile private var loading: Uri? = null
    private val failures = AtomicInteger()
    @Volatile private var gaveUp = false

    /** The file at [uri] was added. */
    fun added(uri: Uri) {
        failures.set(0)
        gaveUp = false
        loading = uri
    }

    /**
     * A load of [uri] failed: whether not to try again, which is so for the added file after [MAX_TRIES], or at once
     * if trying again can't help ([fatal]). Counted here, as Media3 starts such a load afresh each time: its own count
     * stays at 1, and a host that's down was asked for as long as the episode played.
     */
    fun giveUp(uri: Uri, fatal: Boolean): Boolean {
        if (!isLoading(uri)) return fatal
        gaveUp = fatal || failures.incrementAndGet() >= MAX_TRIES
        return gaveUp
    }

    /** Whether [uri] is the added file, not loaded yet. */
    private fun isLoading(uri: Uri): Boolean = uri == loading

    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) =
        finish(loadEventInfo, onLoaded)

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        // Not wasCanceled: that's also set when it's tried again later.
        if (gaveUp) finish(loadEventInfo, onBroken)
    }

    private fun finish(load: LoadEventInfo, tell: () -> Unit) {
        if (!isLoading(load.dataSpec.uri)) return
        loading = null
        tell()
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}
