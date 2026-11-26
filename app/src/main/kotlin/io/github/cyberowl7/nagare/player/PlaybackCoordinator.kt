package io.github.cyberowl7.nagare.player

import android.content.Context
import android.net.ConnectivityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.core.torrent.TorrentStream
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A stream ready to hand to a player. */
data class PreparedStream(val url: String, val headers: Map<String, String>, val isTorrent: Boolean)

/**
 * Turns a [PlaybackRequest] into a playable URL: direct links as they are, torrents through [TorrentEngine].
 * Keeps the torrent session in a foreground service while a torrent streams.
 */
@Singleton
class PlaybackCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val engine: TorrentEngine,
    private val settings: SettingsRepository,
) {
    private val mutex = Mutex()
    private var current: TorrentStream? = null

    val stats: StateFlow<StreamStats?> = engine.stats

    suspend fun prepare(request: PlaybackRequest): PreparedStream = mutex.withLock {
        releaseLocked()
        when (val source = request.source) {
            is StreamSource.Http -> PreparedStream(source.url, source.headers, isTorrent = false)
            is StreamSource.Torrent -> {
                val s = settings.current()
                if (s.wifiOnly && isMetered()) {
                    throw IOException("Torrent streaming is set to Wi-Fi only, and this connection is metered")
                }
                engine.start(s.torrent)
                StreamingService.keepAlive(context, request.title)
                try {
                    val stream = engine.open(source, request.episode, request.title)
                    current = stream
                    PreparedStream(stream.url, emptyMap(), isTorrent = true)
                } catch (e: Exception) {
                    StreamingService.stop(context)
                    throw e
                }
            }
        }
    }

    suspend fun release() = mutex.withLock { releaseLocked() }

    /** Starts the torrent session early (on a show page), so DHT already knows peers when playback starts. */
    suspend fun warmUp() {
        val s = settings.current()
        if (s.wifiOnly && isMetered()) return
        engine.warmUp(s.torrent)
    }

    /**
     * Fetches the start of [request]'s torrent ahead of time (the episode a show page would play next, or the next
     * episode near the end of this one), so it starts at once when played. Unmetered networks only.
     */
    suspend fun preload(request: PlaybackRequest) {
        val source = request.source as? StreamSource.Torrent ?: return
        val s = settings.current()
        if (!s.torrent.preload || isMetered()) return
        engine.start(s.torrent)
        engine.preload(source, request.episode, request.title)
    }

    private fun releaseLocked() {
        current?.let { engine.close(it) }
        if (current != null) StreamingService.stop(context)
        current = null
    }

    private fun isMetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }
}
