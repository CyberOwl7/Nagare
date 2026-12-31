package io.github.cyberowl7.nagare.player

import android.content.Context
import android.net.ConnectivityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.core.torrent.TorrentStream
import io.github.cyberowl7.nagare.downloads.Downloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A stream ready to hand to a player. */
data class PreparedStream(val url: String, val headers: Map<String, String>, val isTorrent: Boolean)

/**
 * Turns a [PlaybackRequest] into a playable URL: direct links as they are, torrents through [TorrentEngine].
 * Keeps the torrent session in a foreground service while a torrent streams.
 *
 * Each stream belongs to whoever prepared it (the in-app player, or [EXTERNAL]), so one closing doesn't stop the
 * other's stream.
 */
@Singleton
class PlaybackCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val engine: TorrentEngine,
    private val settings: SettingsRepository,
    private val direct: DirectPreload,
    private val downloads: Downloads,
) {
    private val mutex = Mutex()
    private var current: TorrentStream? = null
    private var currentOwner: Any? = null

    /** The torrent being opened, and for whom: stopping cancels it instead of waiting for its peers under [mutex]. */
    @Volatile
    private var opening: Pair<Any, Job>? = null

    val stats: StateFlow<StreamStats?> = engine.stats

    /**
     * Prepares [request] for [owner], replacing whatever streamed before. [resumeAt]: where playback will start as a
     * share of the play time, when it resumes partway.
     */
    suspend fun prepare(request: PlaybackRequest, owner: Any, resumeAt: Double? = null): PreparedStream = mutex.withLock {
        // The service stays up from one torrent to the next: stopping it here would also cancel an external open
        // running in it.
        val wasStreaming = closeCurrent()
        when (val source = request.source) {
            is StreamSource.Http -> {
                if (wasStreaming) StreamingService.stop(context)
                direct.handOver(source.url)
                PreparedStream(source.url, source.headers, isTorrent = false)
            }
            is StreamSource.Torrent -> {
                val s = settings.current()
                // An episode that's all on disk needs no network, so it plays offline (which counts as metered) and on
                // mobile data with torrents set to Wi-Fi only.
                val allowed = torrentsAllowed(s, ahead = false)
                if (!allowed && !withContext(Dispatchers.IO) { engine.isOnDisk(source, request.episode) }) {
                    if (wasStreaming) StreamingService.stop(context)
                    throw IOException("Torrent streaming is set to Wi-Fi only, and this connection is metered")
                }
                // Loads the native library and starts the session the first time: not on the main thread.
                withContext(Dispatchers.IO) { engine.start(s.torrent) }
                StreamingService.keepAlive(context, request.title)
                try {
                    val stream = open(source, request, owner, resumeAt, diskOnly = !allowed)
                    current = stream
                    currentOwner = owner
                    PreparedStream(stream.url, emptyMap(), isTorrent = true)
                } catch (e: Exception) {
                    StreamingService.stop(context)
                    throw e
                }
            }
        }
    }

    private suspend fun open(
        source: StreamSource.Torrent,
        request: PlaybackRequest,
        owner: Any,
        resumeAt: Double?,
        diskOnly: Boolean,
    ): TorrentStream =
        coroutineScope {
            val job = async { engine.open(source, request.episode, request.title, resumeAt = resumeAt, diskOnly = diskOnly) }
            opening = owner to job
            try {
                job.await()
            } catch (e: CancellationException) {
                ensureActive() // the caller itself was cancelled: stay cancelled
                throw IOException("Streaming was stopped", e)
            } finally {
                opening = null
            }
        }

    /** The downloaded copy of [episode], which plays without looking for streams; null when there's none. */
    suspend fun downloaded(anilistId: Int, episode: Int, title: String): Downloads.Found? = downloads.find(anilistId, episode, title)

    /** Stops [owner]'s stream, if it's still the one streaming; a torrent it's still opening is given up. */
    suspend fun release(owner: Any) {
        opening?.takeIf { it.first === owner }?.second?.cancel()
        mutex.withLock { if (currentOwner === owner) releaseLocked() }
    }

    /** Stops whatever streams (the notification's Stop), without waiting for a torrent still finding peers. */
    suspend fun stopAll() {
        opening?.second?.cancel()
        mutex.withLock { releaseLocked() }
    }

    /** Starts the torrent session early (on a show page), so DHT already knows peers when playback starts. */
    suspend fun warmUp() {
        val s = settings.current()
        if (!torrentsAllowed(s, ahead = false)) return
        engine.warmUp(s.torrent)
    }

    /**
     * Fetches the start of [request]'s torrent ahead of time (the episode a show page would play next), or with
     * [whole] all of its file (the next episode, from half-way through this one), so it starts at once when played.
     * Unmetered networks only (a whole one holds back if the network turns metered meanwhile); the engine checks the
     * Preload setting itself. Of a direct link only the next episode, and only its ends ([DirectPreload]); not on a show
     * page, where opening it would start something at the debrid service for a show that was merely looked at.
     */
    suspend fun preload(request: PlaybackRequest, whole: Boolean = false) {
        val s = settings.current()
        if (!torrentsAllowed(s, ahead = true)) return
        val source = when (val source = request.source) {
            is StreamSource.Torrent -> source
            is StreamSource.Http -> {
                if (whole && s.torrent.preload) direct.start(source.url, source.headers, allowed = { !isMetered() })
                return
            }
        }
        withContext(Dispatchers.IO) { engine.start(s.torrent) }
        engine.preload(source, request.episode, request.title, whole = whole, allowed = { !isMetered() })
    }

    /** Gives up a [preload] of [request] that won't be played; one already playing is left alone. */
    fun cancelPreload(request: PlaybackRequest) {
        when (val source = request.source) {
            is StreamSource.Torrent -> engine.cancelPreload(source)
            is StreamSource.Http -> direct.giveUp(source.url)
        }
    }

    /**
     * Whether torrents may use this network: on a metered one only when the Wi-Fi-only setting is off, and never
     * for downloading [ahead] of time (preloads), which nobody asked for yet.
     */
    private fun torrentsAllowed(s: AppSettings, ahead: Boolean): Boolean = !isMetered() || (!ahead && !s.wifiOnly)

    /** Closes the current torrent stream, if any; true if there was one. */
    private fun closeCurrent(): Boolean {
        val stream = current ?: return false
        engine.close(stream)
        current = null
        currentOwner = null
        return true
    }

    private fun releaseLocked() {
        if (closeCurrent()) StreamingService.stop(context)
    }

    private fun isMetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    companion object {
        /** The owner of streams opened in an external player. */
        val EXTERNAL = Any()
    }
}
