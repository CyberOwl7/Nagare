package io.github.cyberowl7.nagare.ui.details

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.ArtworkRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.MetadataRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeDetails
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.NetworkOutlook
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.SeasonChain
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.AddonFailure
import io.github.cyberowl7.nagare.downloads.DownloadIndex
import io.github.cyberowl7.nagare.downloads.ShowDownloads
import io.github.cyberowl7.nagare.net.NetworkSpeedTracker
import io.github.cyberowl7.nagare.notify.DownloadWorker
import io.github.cyberowl7.nagare.player.PlaybackCoordinator
import io.github.cyberowl7.nagare.player.PlaybackRequest
import io.github.cyberowl7.nagare.ui.DetailsRoute
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.github.cyberowl7.nagare.ui.saving
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class StreamSheet(
    val episode: Int,
    val loading: Boolean = true,
    val streams: List<Stream> = emptyList(),
    val failures: List<AddonFailure> = emptyList(),
    val noAddons: Boolean = false,
    val error: String? = null,
    val lastStreamKey: String? = null,
)

data class DetailsState(
    val anime: Anime? = null,
    val loadError: String? = null,
    val episodes: List<Episode> = emptyList(),
    val progress: Map<Int, EpisodeProgress> = emptyMap(),
    val entry: LibraryEntry? = null,
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val sheet: StreamSheet? = null,
    /** Related anime, recommendations and studios (null until loaded, or offline). */
    val details: AnimeDetails? = null,
    /** The show's seasons and extras, built from [details] in the background. */
    val seasons: SeasonChain? = null,
    /** A TMDB backdrop when the user set a TMDB key and TMDB knows the show. */
    val backdrop: String? = null,
    /** Tapping an episode starts the best stream; a long press shows the list. */
    val autoPick: Boolean = true,
    /** Release notifications are off for this show. */
    val alertsMuted: Boolean = false,
    /** How much of an episode counts as watched (Settings). */
    val completionThreshold: Float = ProgressRules.DEFAULT_COMPLETION_THRESHOLD,
    /** The "Rate it?" card was closed for this show. */
    val ratePromptDismissed: Boolean = false,
) {
    /** A finished show without a score asks for one, until rated or closed. */
    val askToRate: Boolean get() = entry?.status == ListStatus.COMPLETED && entry.rating == null && !ratePromptDismissed

    /** The episode the big play button starts. */
    val nextEpisode: Int?
        get() {
            val a = anime ?: return null
            // The same rule as Continue watching: an abandoned episode behind the list's progress isn't resumed.
            val watched = ProgressRules.watchedUpTo(entry, progress.values)
            ProgressRules.inProgress(entry, progress.values, watched, completionThreshold)?.let { return it.episode }
            return ProgressRules.nextEpisode(watched, a.availableEpisodes) ?: if (watched > 0) 1 else null
        }

    /**
     * The episode a long show's list opens at: [nextEpisode], or the newest one when every episode out so far is watched
     * and more are coming (the play button then offers a rewatch from the start).
     */
    val openAtEpisode: Int?
        get() {
            val a = anime ?: return null
            val newest = a.availableEpisodes
            val ended = a.status == AiringStatus.FINISHED || a.status == AiringStatus.CANCELLED
            return if (newest != null && !ended && ProgressRules.watchedUpTo(entry, progress.values) >= newest) newest else nextEpisode
        }

    /** Whether [episode] shows as watched: marked so, or within the list's progress. */
    fun isWatched(episode: Int): Boolean = progress[episode]?.watched == true || (entry?.progress ?: 0) >= episode
}

sealed interface DetailsEvent {
    data class Play(val request: PlaybackRequest, val external: Boolean) : DetailsEvent
    data class Message(val text: String) : DetailsEvent
}

@HiltViewModel
class DetailsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val metadata: MetadataRepository,
    private val library: LibraryRepository,
    private val streams: StreamRepository,
    private val addons: AddonRepository,
    private val artwork: ArtworkRepository,
    private val settings: SettingsRepository,
    private val coordinator: PlaybackCoordinator,
    networks: NetworkSpeedTracker,
    private val ratingPrompts: RatingPrompts,
    downloadIndex: DownloadIndex,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    private val route = savedState.toRoute<DetailsRoute>()
    val animeId = route.id

    /** The network in use, to tell how each torrent in the stream list would play on it. */
    val networkOutlook: StateFlow<NetworkOutlook> = networks.outlook

    // The card stays hidden until the dismissed list is read (off the main thread), so it never flashes up.
    private val local = MutableStateFlow(DetailsState(ratePromptDismissed = true))
    private val events = Channel<DetailsEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()
    private var streamJob: Job? = null

    val state: StateFlow<DetailsState> = combine(
        local,
        catalog.observe(animeId),
        library.entry(animeId),
        library.episodeProgress(animeId),
        combine(settings.settings, settings.mutedAlerts) { s, muted -> s to (route.id in muted) },
    ) { l, anime, entry, progress, (s, muted) ->
        l.copy(
            anime = anime ?: l.anime, entry = entry, progress = progress, titleLanguage = s.titleLanguage,
            autoPick = s.autoPickStream, alertsMuted = muted, completionThreshold = s.completionThreshold,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsState())

    /** The show's downloads, so that the page says one has started and how far it is. */
    val downloads: StateFlow<ShowDownloads> = combine(
        ShowDownloads.queued(context, animeId),
        downloadIndex.entries.map { list -> list.filter { it.anilistId == animeId }.map { it.episode }.toSet() },
    ) { queued, onDisk -> queued to onDisk }
        .runningFold(ShowDownloads()) { before, (queued, onDisk) -> before.next(queued, onDisk) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShowDownloads())

    init {
        viewModelScope.launch {
            val dismissed = ratingPrompts.dismissed(animeId)
            local.update { it.copy(ratePromptDismissed = dismissed) }
        }
        // Start the torrent session now, so DHT knows peers by the time an episode is picked.
        viewModelScope.launch { attempt { coordinator.warmUp() } }
        load()
        // Asked to play (Continue watching, a notification): at once, from the cached show, not after the requests
        // above. And once: the route is restored after process death, and the episode mustn't start again then.
        val play = route.playEpisode?.takeIf { savedState.get<Boolean>(KEY_AUTOPLAYED) != true }
        if (play != null) {
            savedState[KEY_AUTOPLAYED] = true
            if (route.chooseSource) openStreams(play) else playEpisode(play)
        }
    }

    /** Loads the page: from the start, and again when it couldn't be (nothing cached either). */
    fun load() {
        local.update { it.copy(loadError = null) }
        viewModelScope.launch {
            // A show already cached has the row the episode metadata is keyed to: ask for both at once rather
            // than one after the other. A new show's metadata waits for its row (details() writes it).
            val episodes = if (catalog.cached(animeId) != null) async { loadEpisodes() } else null
            // Related shows, recommendations and seasons as they were last time, until AniList answers (or offline).
            val saved = attempt { catalog.savedDetails(animeId) }.getOrNull()
            val savedSeasons = saved?.let { d ->
                local.update { it.copy(details = d) }
                launch { loadSeasons(d) }
            }
            val fresh = attempt { catalog.details(animeId) }
            if (fresh.isFailure && catalog.cached(animeId) == null) {
                local.update { it.copy(loadError = fresh.exceptionOrNull()?.message ?: "Couldn't load this anime") }
                return@launch
            }
            fresh.getOrNull()?.let { details ->
                if (details == saved) return@let
                local.update { it.copy(details = details) }
                // Seasons take a few requests the first time (one per season); the page doesn't wait for them.
                launch {
                    savedSeasons?.join()
                    loadSeasons(details)
                }
            }
            if (episodes != null) episodes.await() else loadEpisodes()
            if (route.playEpisode == null) preloadNextUp()
        }
    }

    private suspend fun loadSeasons(details: AnimeDetails) {
        attempt { catalog.seasons(details) }.getOrNull()?.let { chain -> local.update { it.copy(seasons = chain) } }
    }

    private suspend fun loadEpisodes() {
        val meta = attempt {
            metadata.metadata(animeId, onStored = { old -> local.update { it.copy(episodes = old.episodes) } })
        }.getOrNull()
        local.update { it.copy(episodes = meta?.episodes ?: emptyList()) }
        artwork.backdrop(meta?.mapping)?.let { url -> local.update { it.copy(backdrop = url) } }
    }

    /**
     * Finds the stream the play button would start and fetches its first megabytes, so that playback starts as
     * soon as it's tapped. Picks exactly what the player's auto-pick will (same results, same rule).
     */
    private fun preloadNextUp() = viewModelScope.launch {
        attempt {
            if (!settings.current().autoPickStream || !addons.hasStreamSource()) return@attempt
            val s = state.first { it.anime != null }
            val anime = s.anime ?: return@attempt
            val episode = s.nextEpisode ?: return@attempt
            val title = s.playbackTitle(anime, episode)
            if (coordinator.downloaded(animeId, episode, title)?.preferred == true) return@attempt // plays from disk
            val pick = streams.autoPick(animeId, episode).stream ?: return@attempt
            coordinator.preload(PlaybackRequest.from(anime.id, episode, title, pick))
        }
    }

    /** Episodes to list: metadata where known, else numbered placeholders up to what has aired. */
    fun episodeList(s: DetailsState): List<Episode> {
        val anime = s.anime ?: return emptyList()
        val available = anime.availableEpisodes ?: s.episodes.maxOfOrNull { it.number } ?: 0
        val byNumber = s.episodes.associateBy { it.number }
        val count = maxOf(available, if (anime.availableEpisodes == null) s.episodes.size else 0)
        return (1..count).map { byNumber[it] ?: Episode(it) }
    }

    /**
     * A tap on an episode: starts the best stream at once, or shows the list when auto-pick is off. A downloaded one
     * starts from disk either way.
     */
    fun playEpisode(episode: Int) {
        viewModelScope.launch {
            val anime = state.map { it.anime }.filterNotNull().first()
            val title = state.value.playbackTitle(anime, episode)
            if (!settings.current().autoPickStream) {
                val kept = attempt { coordinator.downloaded(anime.id, episode, title) }.getOrNull() ?: return@launch openStreams(episode)
                events.trySend(DetailsEvent.Play(kept.request, external = false))
                return@launch
            }
            events.trySend(DetailsEvent.Play(PlaybackRequest.auto(anime.id, episode, title), external = false))
        }
    }

    /** Episodes from [from] on that are out and not watched yet: what "Download the episodes left" fetches. */
    fun episodesLeft(s: DetailsState, from: Int): List<Int> =
        episodeList(s).map { it.number }.filter { it >= from && !s.isWatched(it) }.take(MAX_DOWNLOAD_BATCH)

    /** Queues downloads of [episodes] (see Settings → Storage → Downloads); each picks its stream when it starts. */
    fun download(episodes: List<Int>) = withAnime { anime ->
        if (episodes.isEmpty()) return@withAnime
        val s = state.value
        val wifiOnly = settings.current().wifiOnly
        episodes.forEach { DownloadWorker.enqueueManual(context, anime.id, it, s.playbackTitle(anime, it), wifiOnly) }
        val what = if (episodes.size == 1) (if (anime.isMovie) "the movie" else "episode ${episodes[0]}") else "${episodes.size} episodes"
        events.trySend(DetailsEvent.Message("Downloading $what. See Downloads, at the top of the Library"))
    }

    fun toggleAlerts() = saving { settings.setAlertsMuted(animeId, !state.value.alertsMuted) }

    /** Lists the streams for [episode] to pick from (a long press, or with auto-pick off). */
    fun openStreams(episode: Int) {
        streamJob?.cancel()
        local.update { it.copy(sheet = StreamSheet(episode)) }
        streamJob = viewModelScope.launch {
            val last = library.lastStreamKey(animeId, episode)
            val sheet = attempt {
                if (!addons.hasStreamSource()) {
                    StreamSheet(episode, loading = false, noAddons = true)
                } else {
                    val r = streams.streams(animeId, episode)
                    // Put the stream used last time for this episode first.
                    val ordered = r.streams.sortedByDescending { it.key == last }
                    StreamSheet(episode, loading = false, streams = ordered, failures = r.failures, lastStreamKey = last)
                }
            }.getOrElse { StreamSheet(episode, loading = false, error = it.message ?: "Couldn't load streams") }
            local.update { if (it.sheet?.episode == episode) it.copy(sheet = sheet) else it }
        }
    }

    fun closeStreams() {
        streamJob?.cancel()
        local.update { it.copy(sheet = null) }
    }

    fun play(stream: Stream, external: Boolean) {
        val s = state.value
        val anime = s.anime ?: return
        val episode = s.sheet?.episode ?: return
        val title = s.playbackTitle(anime, episode)
        events.trySend(DetailsEvent.Play(PlaybackRequest.from(anime.id, episode, title, stream), external))
        closeStreams()
    }

    fun setStatus(status: ListStatus) = withAnime { library.setStatus(it, status) }

    fun setProgress(progress: Int) = withAnime { library.setProgress(it, progress) }

    fun removeFromList() = withAnime { library.remove(it.id) }

    /** The user's score out of 10; null clears it. Rating also retires the "Rate it?" card. */
    fun setScore(score: Double?) = withAnime { library.setScore(it, score) }

    fun dismissRatePrompt() {
        local.update { it.copy(ratePromptDismissed = true) }
        saving { ratingPrompts.dismiss(animeId) }
    }

    private val _staged = MutableStateFlow<Map<Int, Boolean>>(emptyMap())

    /**
     * Episode marks waiting for Save (episode → watched): tapping an episode's mark, or swiping it, stages the change
     * instead of making it at once.
     */
    val staged: StateFlow<Map<Int, Boolean>> = _staged.asStateFlow()

    /** Flips [episode]'s mark, as it will be after Save; flipping it back drops the change. */
    fun stage(episode: Int) {
        val actual = state.value.isWatched(episode)
        _staged.update { m ->
            val target = !(m[episode] ?: actual)
            if (target == actual) m - episode else m + (episode to target)
        }
    }

    /** Stages every episode up to [episode] as watched (a long press on its mark). */
    fun stageUpTo(episode: Int) {
        val s = state.value
        _staged.update { m -> m + episodeList(s).map { it.number }.filter { it <= episode && !s.isWatched(it) }.associateWith { true } }
    }

    fun discardStaged() = _staged.update { emptyMap() }

    /** Applies the staged marks; [sync] false keeps them off AniList. */
    fun saveStaged(sync: Boolean) {
        val changes = _staged.value
        _staged.update { emptyMap() }
        withAnime { library.mark(it, changes, sync) }
    }

    private fun DetailsState.playbackTitle(anime: Anime, episode: Int) =
        PlaybackRequest.title(anime.title.preferred(titleLanguage), episode, anime.isMovie)

    private fun withAnime(block: suspend (Anime) -> Unit) {
        viewModelScope.launch {
            val anime = state.map { it.anime }.filterNotNull().first()
            // To its end even when the page closes right after: leaving at once mustn't lose the change.
            attempt { withContext(NonCancellable) { block(anime) } }.onFailure { events.trySend(DetailsEvent.Message(it.message ?: "Failed")) }
        }
    }

    private companion object {
        const val KEY_AUTOPLAYED = "autoPlayed"

        /** At most this many episodes are queued by one "Download the episodes left". */
        const val MAX_DOWNLOAD_BATCH = 26
    }
}
