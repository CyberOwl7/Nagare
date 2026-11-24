package io.github.cyberowl7.nagare.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A URL to load, with a counter so the same URL can be reloaded. */
data class MediaToPlay(val url: String, val headers: Map<String, String>, val startPositionMs: Long, val generation: Int)

data class PlayerUiState(
    val title: String = "",
    val resolving: Boolean = true,
    val error: String? = null,
    val media: MediaToPlay? = null,
    val isTorrent: Boolean = false,
    val hasNextEpisode: Boolean = false,
    val loadingNext: Boolean = false,
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val coordinator: PlaybackCoordinator,
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    private val streams: StreamRepository,
    private val settings: SettingsRepository,
    @param:ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private var request: PlaybackRequest = PlaybackRequest.decode(requireNotNull(savedState.get<String>(PlayerActivity.EXTRA_REQUEST)))
    private var anime: Anime? = null
    private var generation = 0
    private var prepareJob: Job? = null
    private var lastSavedAt = 0L

    private val _state = MutableStateFlow(PlayerUiState(title = request.title))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    val stats: StateFlow<StreamStats?> = coordinator.stats

    init {
        start(request)
    }

    private fun start(r: PlaybackRequest) {
        request = r
        prepareJob?.cancel()
        _state.value = PlayerUiState(title = r.title)
        prepareJob = viewModelScope.launch {
            try {
                val a = anime?.takeIf { it.id == r.anilistId } ?: catalog.cached(r.anilistId) ?: catalog.refresh(r.anilistId)
                anime = a
                val threshold = settings.current().completionThreshold
                val saved = library.progressFor(r.anilistId, r.episode)
                val start = saved?.let { ProgressRules.resumePosition(it.positionMs, it.durationMs, threshold) } ?: 0
                val prepared = coordinator.prepare(r)
                generation++
                _state.update {
                    it.copy(
                        resolving = false,
                        media = MediaToPlay(prepared.url, prepared.headers, start, generation),
                        isTorrent = prepared.isTorrent,
                        hasNextEpisode = ProgressRules.nextEpisode(r.episode, a.availableEpisodes) != null && !a.isMovie,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(resolving = false, error = e.message ?: "Couldn't start playback") }
            }
        }
    }

    /** Called by the player regularly and on pause; writes at most every few seconds unless [force]. */
    fun onProgress(positionMs: Long, durationMs: Long, force: Boolean = false) {
        val a = anime ?: return
        if (durationMs <= 0) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedAt < 5_000) return
        lastSavedAt = now
        val r = request
        appScope.launch { library.savePlayback(a, r.episode, positionMs, durationMs, r.streamKey) }
    }

    fun onEnded(durationMs: Long) {
        onProgress(durationMs, durationMs, force = true)
        viewModelScope.launch {
            if (settings.current().autoPlayNext && _state.value.hasNextEpisode) playNext()
        }
    }

    fun onPlayerError(message: String) {
        _state.update { it.copy(error = message) }
    }

    fun retry() = start(request)

    /** Finds the next episode's stream, preferring the same release (binge group, e.g. the same batch torrent). */
    fun playNext() {
        val a = anime ?: return
        val next = request.episode + 1
        if (_state.value.loadingNext) return
        _state.update { it.copy(loadingNext = true) }
        viewModelScope.launch {
            try {
                val results = streams.streams(a.id, next).streams
                val pick = results.firstOrNull { request.bingeGroup != null && it.bingeGroup == request.bingeGroup }
                    ?: results.firstOrNull()
                if (pick == null) {
                    _state.update { it.copy(loadingNext = false, error = "No streams found for episode $next") }
                    return@launch
                }
                val title = request.title.substringBeforeLast(" · ") + " · Episode $next"
                start(PlaybackRequest.from(a.id, next, title, pick))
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
}
