package io.github.cyberowl7.nagare.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.core.torrent.Swarm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A URL to load, with a counter so the same URL can be reloaded. */
data class MediaToPlay(val url: String, val headers: Map<String, String>, val startPositionMs: Long, val generation: Int)

data class PlayerUiState(
    val title: String = "",
    val resolving: Boolean = true,
    /** What the player is doing while [resolving]: "Finding streams…", "Starting 1080p · SubsPlease…". */
    val resolvingText: String? = null,
    val error: String? = null,
    val media: MediaToPlay? = null,
    val isTorrent: Boolean = false,
    val hasNextEpisode: Boolean = false,
    val loadingNext: Boolean = false,
    /** Every stream found for this episode, best first (empty when the episode was started from a picked stream). */
    val candidates: List<Stream> = emptyList(),
    val currentKey: String? = null,
    /** Streams that failed or were left for being slow, so "next best" skips them. */
    val tried: Set<String> = emptySet(),
    /** The stream loads too slowly to play smoothly: offer the others. */
    val slow: Boolean = false,
) {
    val current: Stream? get() = candidates.firstOrNull { it.key == currentKey }

    /** The best stream not tried yet. */
    val nextBest: Stream? get() = StreamRanker.pickBest(candidates, exclude = tried + setOfNotNull(currentKey))
        ?.takeIf { it.key != currentKey && it.key !in tried }
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val coordinator: PlaybackCoordinator,
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    private val streams: StreamRepository,
    private val addons: AddonRepository,
    private val settings: SettingsRepository,
    @param:ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private var request: PlaybackRequest = PlaybackRequest.decode(requireNotNull(savedState.get<String>(PlayerActivity.EXTRA_REQUEST)))
    private var anime: Anime? = null
    private var generation = 0
    private var prepareJob: Job? = null
    private var lastSavedAt = 0L

    /** The latest position the player reported for the current episode; a source switch resumes there. */
    private var lastPosition: Pair<Int, Long>? = null

    // What the player reports, for slow-stream detection.
    private var playerBuffering = true
    private var bufferingSince = System.currentTimeMillis()
    private var durationMs = 0L
    private var slowDismissed = false

    private val _state = MutableStateFlow(PlayerUiState(title = request.title))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    val stats: StateFlow<StreamStats?> = coordinator.stats

    init {
        start(request)
        watchForSlowStreams()
    }

    /** Starts [r]; [candidates] are the episode's other streams when already known, [tried] the ones to skip. */
    private fun start(r: PlaybackRequest, candidates: List<Stream> = emptyList(), tried: Set<String> = emptySet()) {
        request = r
        prepareJob?.cancel()
        playerBuffering = true
        bufferingSince = System.currentTimeMillis()
        slowDismissed = false
        val key = r.streamKey.takeIf { it.isNotEmpty() }
        _state.value = PlayerUiState(
            title = r.title,
            candidates = candidates,
            tried = tried,
            currentKey = key,
            resolvingText = if (r.isAuto) "Finding streams…" else candidates.firstOrNull { it.key == key }?.let { "Starting ${describe(it)}…" },
        )
        prepareJob = viewModelScope.launch {
            try {
                val a = anime?.takeIf { it.id == r.anilistId } ?: catalog.cached(r.anilistId) ?: catalog.refresh(r.anilistId)
                anime = a
                val concrete = if (r.isAuto) resolve(r) ?: return@launch else r
                request = concrete
                if (_state.value.candidates.isEmpty()) loadCandidatesQuietly(concrete)
                val threshold = settings.current().completionThreshold
                val resumeAt = lastPosition?.takeIf { it.first == concrete.episode }?.second
                    ?: library.progressFor(concrete.anilistId, concrete.episode)
                        ?.let { ProgressRules.resumePosition(it.positionMs, it.durationMs, threshold) }
                    ?: 0
                val prepared = coordinator.prepare(concrete)
                generation++
                bufferingSince = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        resolving = false,
                        resolvingText = null,
                        media = MediaToPlay(prepared.url, prepared.headers, resumeAt, generation),
                        isTorrent = prepared.isTorrent,
                        hasNextEpisode = ProgressRules.nextEpisode(concrete.episode, a.availableEpisodes) != null && !a.isMovie,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(resolving = false, resolvingText = null, error = e.message ?: "Couldn't start playback") }
            }
        }
    }

    /** Finds the streams for an auto request and picks the best; null (with the error shown) when there's none. */
    private suspend fun resolve(r: PlaybackRequest): PlaybackRequest? {
        if (addons.enabledAddons().isEmpty()) {
            _state.update { it.copy(resolving = false, error = "No stream sources yet. Add a Stremio addon in Settings → Stream sources.") }
            return null
        }
        val found = streams.streams(r.anilistId, r.episode)
        val last = library.lastStreamKey(r.anilistId, r.episode)
        val pick = StreamRanker.pickBest(found.streams, last)
        if (pick == null) {
            val why = found.failures.joinToString("\n", prefix = "\n\n") { "${it.addonName}: ${it.message}" }.takeIf { found.failures.isNotEmpty() }
            _state.update { it.copy(resolving = false, error = "No streams found for this episode." + why.orEmpty()) }
            return null
        }
        _state.update { it.copy(candidates = found.streams, currentKey = pick.key, resolvingText = "Starting ${describe(pick)}…") }
        return PlaybackRequest.from(r.anilistId, r.episode, r.title, pick)
    }

    /** The other streams of this episode, for the source list; from the recent cache, else fetched in the background. */
    private fun loadCandidatesQuietly(r: PlaybackRequest) {
        streams.cached(r.anilistId, r.episode)?.let { cached -> _state.update { it.copy(candidates = cached.streams) }; return }
        viewModelScope.launch {
            runCatching { streams.streams(r.anilistId, r.episode) }.getOrNull()?.let { found ->
                if (request.episode == r.episode) _state.update { it.copy(candidates = found.streams) }
            }
        }
    }

    /** Switches to [stream] for the current episode, resuming where playback was. */
    fun switchTo(stream: Stream) {
        val s = _state.value
        start(
            PlaybackRequest.from(request.anilistId, request.episode, request.title, stream),
            candidates = s.candidates,
            tried = s.tried + setOfNotNull(s.currentKey?.takeIf { it != stream.key }),
        )
    }

    /** Leaves the current stream for the best one not tried yet. */
    fun tryNextBest() {
        _state.value.nextBest?.let(::switchTo)
    }

    fun dismissSlow() {
        slowDismissed = true
        _state.update { it.copy(slow = false) }
    }

    /** From the player: whether it's waiting for data, and the episode's length once known. */
    fun onBufferingChanged(buffering: Boolean, durationMs: Long) {
        if (buffering && !playerBuffering) bufferingSince = System.currentTimeMillis()
        playerBuffering = buffering
        if (durationMs > 0) this.durationMs = durationMs
        if (!buffering) _state.update { it.copy(slow = false) }
    }

    /**
     * Flags the stream as slow when the torrent can't keep up while the player waits: no metadata after a while,
     * or a download rate under what the video needs (its size over its length, when known).
     */
    private fun watchForSlowStreams() {
        viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                val s = _state.value
                if (slowDismissed || s.slow || s.error != null || !playerBuffering) continue
                val st = stats.value ?: continue
                if (!settings.current().slowStreamPrompt) continue
                val waited = System.currentTimeMillis() - bufferingSince
                val bitrate = if (durationMs > 0 && st.fileSizeBytes > 0) st.fileSizeBytes * 1000 / durationMs else null
                val slow = when (st.state) {
                    StreamStats.State.FETCHING_METADATA -> st.elapsedMs > 20_000
                    StreamStats.State.BUFFERING -> Swarm.looksSlow(waited, st.downloadRate, bitrate)
                    else -> false
                }
                if (slow) _state.update { it.copy(slow = true) }
            }
        }
    }

    /** Called by the player regularly and on pause; writes at most every few seconds unless [force]. */
    fun onProgress(positionMs: Long, durationMs: Long, force: Boolean = false) {
        val a = anime ?: return
        if (durationMs <= 0) return
        val r = request
        lastPosition = r.episode to positionMs
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedAt < 5_000) return
        lastSavedAt = now
        appScope.launch { library.savePlayback(a, r.episode, positionMs, durationMs, r.streamKey.ifEmpty { null }) }
    }

    fun onEnded(durationMs: Long) {
        onProgress(durationMs, durationMs, force = true)
        viewModelScope.launch {
            if (settings.current().autoPlayNext && _state.value.hasNextEpisode) playNext()
        }
    }

    fun onPlayerError(message: String) {
        _state.update { it.copy(error = message, tried = it.tried + setOfNotNull(it.currentKey)) }
    }

    fun retry() {
        val s = _state.value
        start(request, candidates = s.candidates, tried = s.tried - setOfNotNull(s.currentKey))
    }

    /** Finds the next episode's stream, preferring the same release (binge group, e.g. the same batch torrent). */
    fun playNext() {
        val a = anime ?: return
        val next = request.episode + 1
        if (_state.value.loadingNext) return
        _state.update { it.copy(loadingNext = true) }
        viewModelScope.launch {
            try {
                val found = streams.streams(a.id, next)
                val results = found.streams
                val pick = results.firstOrNull { request.bingeGroup != null && it.bingeGroup == request.bingeGroup }
                    ?: StreamRanker.pickBest(results, library.lastStreamKey(a.id, next))
                if (pick == null) {
                    _state.update { it.copy(loadingNext = false, error = "No streams found for episode $next") }
                    return@launch
                }
                val title = PlaybackRequest.title(request.title.substringBeforeLast(" · "), next, a.isMovie)
                lastPosition = null
                start(PlaybackRequest.from(a.id, next, title, pick), candidates = results)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingNext = false, error = e.message ?: "Couldn't load the next episode") }
            }
        }
    }

    override fun onCleared() {
        appScope.launch { coordinator.release() }
    }

    companion object {
        /** "1080p · SubsPlease · 120 seeders" */
        fun describe(stream: Stream): String = listOfNotNull(
            stream.quality.label.takeIf { it != "?" },
            stream.releaseGroup ?: stream.provider ?: stream.addonName,
            stream.seeders?.let { "$it seeders" },
        ).joinToString(" · ")
    }
}
