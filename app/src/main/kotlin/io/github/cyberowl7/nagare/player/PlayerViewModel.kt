package io.github.cyberowl7.nagare.player

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.FaithfulSubtitleRepository
import io.github.cyberowl7.nagare.core.data.repo.PlayingSubtitles
import io.github.cyberowl7.nagare.core.data.repo.TranslationResults
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.data.SkipMode
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Chapters
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.EpisodeSitting
import io.github.cyberowl7.nagare.core.model.Secrets
import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.sources.AniSkipClient
import io.github.cyberowl7.nagare.core.sources.ChapterReader
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.Refresher
import io.github.cyberowl7.nagare.core.model.Scene
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamParser
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.StreamTag
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.model.ShowPlayback
import io.github.cyberowl7.nagare.core.model.TrackMemory
import io.github.cyberowl7.nagare.core.model.TrackPick
import io.github.cyberowl7.nagare.core.model.UsualOpening
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.torrent.LocalStreamServer
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.core.torrent.Swarm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlinx.coroutines.withTimeoutOrNull

/** What the player remembers for the show of media [generation], and the release that media is ([PlayerViewModel.releaseOf]). */
data class Remembered(val generation: Int, val playback: ShowPlayback, val release: String?)

/** A URL to load, with a counter so the same URL can be reloaded. */
data class MediaToPlay(
    val url: String,
    val headers: Map<String, String>,
    val startPositionMs: Long,
    val generation: Int,
    /** The stream that played before, opened again after errors ([PlayerViewModel.reconnect]): it carries on as it was. */
    val reconnected: Boolean = false,
)

/** The refresher playing: [scenes] of [episode] (empty until its length and markers are known), then episode [then]. */
data class RefresherState(val episode: Int, val then: Int, val scenes: List<Scene> = emptyList())

data class PlayerUiState(
    val title: String = "",
    val resolving: Boolean = true,
    /** What the player is doing while [resolving]: "Finding streams…", "Starting 1080p · SubsPlease…". */
    val resolvingText: String? = null,
    val error: String? = null,
    val media: MediaToPlay? = null,
    val isTorrent: Boolean = false,
    val hasNextEpisode: Boolean = false,
    /** The episode playing or being looked for. */
    val episode: Int = 0,
    /** The show has other episodes to go to ([PlayerViewModel.episodes]). */
    val hasEpisodes: Boolean = false,
    val loadingNext: Boolean = false,
    /** Every stream found for this episode, best first (empty when the episode was started from a picked stream). */
    val candidates: List<Stream> = emptyList(),
    val currentKey: String? = null,
    /** Streams that failed or were left for being slow, so "next best" skips them. */
    val tried: Set<String> = emptySet(),
    /** The stream loads too slowly to play smoothly: offer the others. */
    val slow: Boolean = false,
    /** Something to tell the user over the episode, which plays on ([PlayerViewModel.consumeNotice]). */
    val notice: String? = null,
    /** The file's chapters, each with its end filled in; empty when it has none (or isn't Matroska). */
    val chapters: List<Chapter> = emptyList(),
    /** Openings, endings, recaps and previews: from the chapters, else from AniSkip. */
    val skips: List<SkipSegment> = emptyList(),
    /** The episode is one that usually has an opening, and there was time to find it marked: "Skip opening" may guess ([UsualOpening]). */
    val usualOpening: Boolean = false,
    /** The episode has played past the completion threshold, and its ending has started if it has one: it counts as watched. Stays so when seeking back. */
    val completed: Boolean = false,
    /** Says so once, just after it happened ([PlayerViewModel.consumeCompletedNotice]). */
    val completedNotice: String? = null,
    /** The file is far too short to be the episode ([ProgressRules.isWholeEpisode]): nothing counts for it. */
    val notTheEpisode: Boolean = false,
    /** The previous episode, when it was watched long enough ago to offer a refresher of it. */
    val refresherOffer: Int? = null,
    /** Set while a refresher plays instead of the episode asked for ([PlayerViewModel.startRefresher]). */
    val refresher: RefresherState? = null,
) {
    val current: Stream? get() = candidates.firstOrNull { it.key == currentKey }

    /** The best stream not tried yet. */
    val nextBest: Stream? get() = StreamRanker.pickBest(candidates, exclude = tried + setOfNotNull(currentKey))
}

/** An episode in the player's list: [progress] is how far it was watched (0 to 1), when it was left partway. */
data class EpisodeChoice(val number: Int, val title: String?, val watched: Boolean, val progress: Float? = null)

/** A show's pictures in the player: [backdropUrl] behind the loading screen, [logoUrl] its title in its own lettering. */
data class ShowArt(val backdropUrl: String? = null, val logoUrl: String? = null, val coverUrl: String? = null)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val coordinator: PlaybackCoordinator,
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    private val streams: StreamRepository,
    private val addons: AddonRepository,
    private val settings: SettingsRepository,
    private val chapterReader: ChapterReader,
    private val aniSkip: AniSkipClient,
    private val history: io.github.cyberowl7.nagare.core.data.repo.HistoryRepository,
    private val metadata: io.github.cyberowl7.nagare.core.data.repo.MetadataRepository,
    private val showPlayback: ShowPlaybackStore,
    private val faithful: FaithfulSubtitleRepository,
    @param:ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private var request: PlaybackRequest = PlaybackRequest.decode(requireNotNull(savedState.get<String>(PlayerActivity.EXTRA_REQUEST)))
    private var anime: Anime? = null
    private var generation = 0
    private var prepareJob: Job? = null
    private var nextJob: Job? = null
    private var lastSavedAt = 0L

    /** Where the player last reported being, in [episode] of show [anilistId], played as the media [generation]. */
    private data class LastPosition(val generation: Int, val anilistId: Int, val episode: Int, val ms: Long)

    /** The latest position the player reported; a source switch of the same episode resumes there. */
    private var lastPosition: LastPosition? = null

    /**
     * The same for a file too short to be the episode, which is played from [ClipPosition.streamKey]: only that stream
     * goes on there when it's opened again, as it says nothing about the episode's own place.
     */
    private data class ClipPosition(val at: LastPosition, val streamKey: String)

    private var clipPosition: ClipPosition? = null

    /** Where [r]'s stream goes on, if it's the short file that was playing. */
    private fun clipPlace(r: PlaybackRequest): Long? =
        clipPosition?.takeIf { it.at.anilistId == r.anilistId && it.at.episode == r.episode && it.streamKey == r.streamKey }?.at?.ms

    /** The media handed to the player as [generation], the request it plays, and what was done for it once. */
    private class Published(val generation: Int, val request: PlaybackRequest, val isRefresher: Boolean) {
        /** Its chapters and skip times were asked for. */
        var markersRequested = false

        /** How long it has played, and whether History knows it started. */
        val sitting = EpisodeSitting()
        var startRecorded = false

        /** [PlayerUiState.completed]. */
        var completed = false

        /** The parts found so far, and how many places (its chapters, AniSkip) are still being asked. */
        var skips = emptyList<SkipSegment>()
        var asking = 0

        /**
         * How much of it counts as watched. Until it's known whether there's an ending, only all of it does: resumed
         * past the threshold, the episode would otherwise complete just before its ending is found. One that was
         * completed already doesn't wait: opened again, it isn't partway.
         */
        fun completionShare(threshold: Float, durationMs: Long): Float =
            if (asking > 0 && !completed) 1f else ProgressRules.completionShare(threshold, skips, durationMs)
    }

    /**
     * The media handed to the player. Progress, the end and errors count for it only: while the next episode (or
     * another source) is being prepared, the player still reports the previous one.
     */
    private var published: Published? = null

    /** [published], if the player's report about [generation] is about it; null for an older media's report. */
    private fun publishedAs(generation: Int): Published? = published?.takeIf { it.generation == generation }

    // What the player reports, for slow-stream detection.
    private var playerBuffering = true
    private var bufferingSince = System.currentTimeMillis()
    private var durationMs = 0L
    private var slowDismissed = false

    /** Whether [PlayerUiState.candidates] lists every addon's streams, or only those that answered first. */
    private var candidatesComplete = true

    /** The media that played to its end. */
    private var endedGeneration = -1

    /** The episode whose next episode was already preloaded. */
    private var preloadedAfter = -1

    /** The next episode being downloaded ahead ([preloadNext]); given up when something else plays instead. */
    private var preloaded: PlaybackRequest? = null

    /** A refresher of [episode], which leads to [then]; [positionMs] is where it is, kept apart from the episode's own place. */
    private class RefresherRun(val episode: Int, val then: PlaybackRequest) {
        var positionMs = 0L

        fun plays(r: PlaybackRequest) = r.anilistId == then.anilistId && r.episode == episode
    }

    /** The refresher playing or being prepared. */
    private var refresher: RefresherRun? = null

    /** The episode whose refresher was taken or declined: not offered again when its source changes. */
    private var refresherSettledFor: Pair<Int, Int>? = null

    private val _state = MutableStateFlow(PlayerUiState(title = request.title))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    val stats: StateFlow<StreamStats?> = coordinator.stats

    // Followed rather than read each second: every read maps the whole settings file again.
    private val completionThreshold = settings.settings.map { it.completionThreshold }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, ProgressRules.DEFAULT_COMPLETION_THRESHOLD)

    private val _art = MutableStateFlow(ShowArt())

    /** The show's pictures, for the loading screen and the media notification. */
    val art: StateFlow<ShowArt> = _art.asStateFlow()
    private var artFor = -1

    private val showId = MutableStateFlow(request.anilistId)

    /** The show's episodes that are out, for the player's list; looked up while the list is open. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val episodes: StateFlow<List<EpisodeChoice>> = showId.flatMapLatest { id ->
        // By number at once; the names follow (they're mostly on the device, from the show's page).
        val known = channelFlow {
            send(emptyList())
            attempt { metadata.metadata(id) { stored -> trySend(stored.episodes) }.episodes }.onSuccess { send(it) }
        }
        combine(catalog.observe(id), known, library.entry(id), library.episodeProgress(id)) { a, names, entry, progress ->
            a?.listed(names).orEmpty().map { e ->
                val p = progress[e.number]
                val watched = p?.watched == true || (entry?.progress ?: 0) >= e.number
                EpisodeChoice(e.number, e.title, watched, p?.fraction?.takeIf { !watched && p.positionMs > 0 })
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        loadArt(request.anilistId)
        start(request)
        watchForSlowStreams()
    }

    /** The show's banner at once (cached), then its fan art and logo (the mapping, usually cached by the show page). */
    private fun loadArt(anilistId: Int) {
        if (artFor == anilistId) return
        artFor = anilistId
        viewModelScope.launch {
            val a = catalog.cached(anilistId)
            _art.value = ShowArt(a?.bannerUrl ?: a?.coverUrl, null, a?.coverUrl)
            val meta = attempt { metadata.metadata(anilistId) }.getOrNull()
            _art.value = ShowArt(meta?.fanartUrl ?: a?.bannerUrl ?: a?.coverUrl, meta?.logoUrl, a?.coverUrl)
        }
    }

    /** Starts [r]; [candidates] are the episode's other streams when already known, [tried] the ones to skip. */
    private fun start(
        r: PlaybackRequest,
        candidates: List<Stream> = emptyList(),
        tried: Set<String> = emptySet(),
        reconnecting: Boolean = false,
    ) {
        // Another source of the same episode, or a retry, goes on with the refresher; another episode ends it.
        if (refresher?.plays(r) != true) refresher = null
        val run = refresher
        dropPreloadUnless(r)
        setRequest(r)
        // A next-episode lookup still running would otherwise replace what was just chosen.
        nextJob?.cancel()
        nextJob = null
        prepareJob?.cancel()
        playerBuffering = true
        bufferingSince = System.currentTimeMillis()
        slowDismissed = false
        val key = r.streamKey.takeIf { it.isNotEmpty() }
        _state.value = PlayerUiState(
            title = r.title,
            episode = r.episode,
            hasEpisodes = anime?.takeIf { it.id == r.anilistId }?.hasOtherEpisodes == true,
            candidates = candidates,
            tried = tried,
            currentKey = key,
            refresher = run?.let { RefresherState(it.episode, it.then.episode) },
            resolvingText = when {
                reconnecting -> "Reconnecting…"
                r.isAuto -> "Finding streams…"
                else -> candidates.firstOrNull { it.key == key }?.let { "Starting ${describe(it)}…" }
            },
        )
        prepareJob = viewModelScope.launch {
            attempt {
                val a = anime?.takeIf { it.id == r.anilistId } ?: catalog.cached(r.anilistId) ?: catalog.refresh(r.anilistId)
                anime = a
                _state.update { it.copy(hasEpisodes = a.hasOtherEpisodes) }
                if (run == null) attempt { offerRefresher(a, r) }
                val concrete = if (r.isAuto) resolve(r) ?: return@launch else r
                if (r.isAuto) settlePreload(concrete)
                setRequest(concrete)
                if (_state.value.candidates.isEmpty() || !candidatesComplete) loadCandidatesQuietly(concrete)
                val threshold = settings.current().completionThreshold
                val saved = library.progressFor(concrete.anilistId, concrete.episode)
                val clipAt = if (run == null) clipPlace(concrete) else null
                val resumeAt = run?.positionMs ?: placeOf(concrete, saved, threshold)
                // Where in the file that is, as a share of the play time: a torrent fetches it with the file's start.
                val duration = saved?.durationMs?.takeIf { it > 0 && clipAt == null } ?: durationMs
                val resumeShare = if (resumeAt > 0 && duration > 0) resumeAt.toDouble() / duration else null
                val prepared = coordinator.prepare(concrete, owner = this@PlayerViewModel, resumeAt = resumeShare)
                // Its torrent was the preload's (another episode of a batch): the stream has it now.
                if (preloaded?.sameDownload(concrete) == true) preloaded = null
                generation++
                // Another source of an episode that was already completed, going on where it was: no second notice.
                val stillCompleted = run == null && resumeAt > 0 && published?.let { it.completed && it.request.sameEpisode(concrete) } == true
                published = Published(generation, concrete, isRefresher = run != null).apply { completed = stillCompleted }
                bufferingSince = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        resolving = false,
                        resolvingText = null,
                        media = MediaToPlay(prepared.url, prepared.headers, resumeAt, generation, reconnected = reconnecting),
                        isTorrent = prepared.isTorrent,
                        completed = stillCompleted,
                        hasNextEpisode = ProgressRules.nextEpisode(concrete.episode, a.availableEpisodes) != null && !a.isMovie,
                    )
                }
                // The episode it leads to is made ready meanwhile, as far as the refresher's own torrent leaves room.
                if (run != null && run.then.infoHash != null && !run.then.sameDownload(concrete)) {
                    preloaded = run.then
                    attempt { coordinator.preload(run.then, whole = true) }
                }
            }.onFailure { e ->
                if (leaveRefresher(e.message ?: "it couldn't be started")) return@onFailure
                _state.update { it.copy(resolving = false, resolvingText = null, error = e.message ?: "Couldn't start playback") }
            }
        }
    }

    /** Where [r] goes on: where it was a moment ago, else where [saved] left it. */
    private fun placeOf(r: PlaybackRequest, saved: EpisodeProgress?, threshold: Float): Long =
        clipPlace(r)
            // Of this show: the player reports the one it's leaving once more after this one was asked for.
            ?: lastPosition?.takeIf { it.anilistId == r.anilistId && it.episode == r.episode }?.ms
            ?: saved?.let { savedPlace(it, threshold) }
            ?: 0

    /**
     * Where an episode left at [saved] goes on. Not watched yet, from anywhere: past the threshold, its ending hadn't
     * started. Watched before (a rewatch), from anywhere before its ending.
     */
    private fun savedPlace(saved: EpisodeProgress, threshold: Float): Long =
        ProgressRules.resumePosition(saved.positionMs, saved.durationMs, if (saved.watched) maxOf(threshold, saved.completionShare ?: 0f) else 1f)

    /** Offers a refresher when [r] starts from its beginning long enough after the episode before it was watched. */
    private suspend fun offerRefresher(a: Anime, r: PlaybackRequest) {
        if (a.isMovie || r.episode <= 1 || refresherSettledFor == r.anilistId to r.episode) return
        val s = settings.current()
        if (placeOf(r, library.progressFor(r.anilistId, r.episode), s.completionThreshold) >= Refresher.OFFER_UNTIL_MS) return
        val ago = Refresher.due(library.progressFor(r.anilistId, r.episode - 1), s.refresherAfterHours, System.currentTimeMillis()) ?: return
        DebugLog.log("player") { "episode ${r.episode - 1} was watched ${ago / 3_600_000} h ago: offering a refresher" }
        _state.update { it.copy(refresherOffer = r.episode - 1) }
    }

    /** The offer was swiped away. */
    fun dismissRefresher() {
        refresherSettledFor = request.anilistId to request.episode
        _state.update { it.copy(refresherOffer = null) }
    }

    /**
     * Plays scenes from all through the previous episode ([Refresher]), then the episode it was offered for. Nothing of
     * it counts: neither the episode's place and watched mark, nor History.
     */
    fun startRefresher() {
        val episode = _state.value.refresherOffer ?: return
        val then = request
        dismissRefresher()
        refresher = RefresherRun(episode, then)
        candidatesComplete = true
        start(PlaybackRequest.auto(then.anilistId, episode, PlaybackRequest.retitle(then.title, episode, isMovie = false)).copy(bingeGroup = then.bingeGroup))
    }

    /** The refresher's last scene is over, or enough of it was seen: on to the episode it was for. */
    fun finishRefresher() {
        val run = refresher ?: return
        refresher = null
        candidatesComplete = true
        start(run.then)
    }

    /** A refresher that can't play isn't worth an error: its episode starts, saying [why]. False when none was playing. */
    private fun leaveRefresher(why: String): Boolean {
        val episode = refresher?.episode ?: return false
        DebugLog.log("player") { "refresher of episode $episode given up: $why" }
        finishRefresher()
        _state.update { it.copy(notice = "No refresher of episode $episode: $why") }
        return true
    }

    /** Subtitles online for the episode playing: the stream's own, then every addon's (Find subtitles online). */
    suspend fun findSubtitles(): Result<List<SubtitleLink>> {
        val r = published?.request ?: request
        val own = _state.value.current?.subtitles.orEmpty()
        return attempt { streams.subtitles(r.anilistId, r.episode, own) }
    }

    /**
     * English subtitles for the episode playing that stay closer to the Japanese than the track showing, labelled
     * [trackLabel] in the file ([FaithfulSubtitleRepository]). The addons' subtitles are looked through too.
     */
    suspend fun findTranslation(trackLabel: String?): Result<TranslationResults> {
        val r = published?.request ?: request
        val stream = _state.value.current
        val name = r.fileNameHint ?: stream?.fileName ?: stream?.torrentName
        val playing = PlayingSubtitles(
            infoHash = r.infoHash,
            fileName = name,
            releaseGroup = r.releaseGroup ?: StreamParser.parseReleaseGroup(name),
            trackLabel = trackLabel,
            // A file's name seldom says so inside a whole season's torrent; the stream's other texts do.
            bluray = listOfNotNull(name?.let(StreamParser::parseTags), stream?.tags).takeIf { it.isNotEmpty() }?.any { StreamTag.BLURAY in it },
        )
        return attempt { faithful.find(r.anilistId, r.episode, playing, findSubtitles().getOrDefault(emptyList())) }
    }

    /** Finds the streams for an auto request and picks the best; null (with the error shown) when there's none. */
    private suspend fun resolve(r: PlaybackRequest): PlaybackRequest? {
        // A downloaded episode plays from disk: at once, and offline too.
        val kept = attempt { coordinator.downloaded(r.anilistId, r.episode, r.title) }.getOrNull()
        if (kept?.preferred == true) return playKept(kept.request)
        return if (kept == null) search(r) else attempt { search(r, quiet = true) }.getOrNull() ?: playKept(kept.request)
    }

    private fun playKept(r: PlaybackRequest): PlaybackRequest {
        DebugLog.log("player") { "episode ${r.episode} is downloaded: playing it from disk" }
        // The other sources are still looked up, for the source list.
        candidatesComplete = false
        _state.update { it.copy(currentKey = r.streamKey, resolvingText = "Starting your download…") }
        return r
    }

    /** With [quiet], finding none isn't an error: there's something else to play. */
    private suspend fun search(r: PlaybackRequest, quiet: Boolean = false): PlaybackRequest? {
        if (!addons.hasStreamSource()) {
            if (quiet) return null
            if (leaveRefresher("there are no stream sources")) return null
            _state.update { it.copy(resolving = false, error = "No stream sources yet. Add a Stremio addon in Settings → Streams.") }
            return null
        }
        val (found, pick) = streams.autoPick(r.anilistId, r.episode, r.bingeGroup)
        candidatesComplete = found.complete
        if (pick == null) {
            if (quiet) return null
            if (leaveRefresher("no streams found")) return null
            val why = found.failures.joinToString("\n", prefix = "\n\n") { "${it.addonName}: ${it.message}" }.takeIf { found.failures.isNotEmpty() }
            _state.update { it.copy(resolving = false, error = "No streams found for this episode." + why.orEmpty()) }
            return null
        }
        DebugLog.log("player") { "episode ${r.episode}: ${found.streams.size} streams, playing ${describe(pick)} [${Secrets.redactUrl(pick.key)}]" }
        _state.update { it.copy(candidates = found.streams, currentKey = pick.key, resolvingText = "Starting ${describe(pick)}…") }
        return PlaybackRequest.from(r.anilistId, r.episode, r.title, pick)
    }

    /** The other streams of this episode, for the source list; from the recent cache, else fetched in the background. */
    private fun loadCandidatesQuietly(r: PlaybackRequest) {
        streams.cached(r.anilistId, r.episode)?.takeIf { it.complete }?.let { cached ->
            candidatesComplete = true
            _state.update { it.copy(candidates = cached.streams) }
            return
        }
        viewModelScope.launch {
            attempt { streams.streams(r.anilistId, r.episode) }.getOrNull()?.let { found ->
                if (request.sameEpisode(r)) {
                    candidatesComplete = found.complete
                    _state.update { it.copy(candidates = found.streams) }
                }
            }
        }
    }

    /**
     * From the player, once [generation]'s media is ready and its length known: reads the file's chapters and asks
     * AniSkip for opening and ending times, once per media.
     */
    fun onReady(generation: Int, durationMs: Long) {
        val p = publishedAs(generation) ?: return
        val r = p.request
        val media = _state.value.media ?: return
        if (p.markersRequested || media.generation != generation || durationMs <= 0) return
        p.markersRequested = true
        val a = anime
        if (!ProgressRules.isWholeEpisode(durationMs, a?.durationMinutes)) {
            if (p.isRefresher && leaveRefresher("the file is only ${formatClock(durationMs)} long")) return
            DebugLog.log("player") { "episode ${r.episode}: the file is $durationMs ms long, not the episode (${a?.durationMinutes ?: "?"} min)" }
            // One that's over in a moment is explained at its end ([onEnded]).
            val notice = if (durationMs > SHORT_FILE_NOTICE_MS) "This file is only ${formatClock(durationMs)} long, so it won't count as watched" else null
            _state.update { it.copy(notTheEpisode = true, notice = notice ?: it.notice) }
        }
        var fromChapters = emptyList<SkipSegment>()
        var fromAniSkip = emptyList<SkipSegment>()
        fun publish(chapters: List<Chapter>? = null) {
            if (publishedAs(generation) == null) return
            p.skips = Chapters.merge(fromChapters, fromAniSkip)
            _state.update { s -> s.copy(chapters = chapters ?: s.chapters, skips = p.skips) }
        }
        fun ask(block: suspend () -> Unit): Job {
            p.asking++
            return viewModelScope.launch { try { block() } finally { p.asking-- } }
        }
        val chapterRead = ask {
            // Straight to the file where the player was led to it (not with headers: they're the link's, not the file's).
            val url = StreamRedirects.shared[media.url].takeIf { media.headers.isEmpty() } ?: media.url
            val chapters = attempt { withTimeoutOrNull(MARKERS_TIMEOUT_MS) { chapterReader.read(url, markerHeaders(media)) } }.getOrNull().orEmpty()
            if (chapters.isEmpty()) return@ask
            fromChapters = Chapters.skipSegments(chapters, durationMs)
            publish(Chapters.withEnds(chapters, durationMs))
        }
        val malId = a?.malId
        val timesAsked = if (a != null && malId != null && !a.isMovie) {
            ask {
                if (settings.current().skipMode == SkipMode.OFF && !p.isRefresher) return@ask
                fromAniSkip = attempt { withTimeoutOrNull(MARKERS_TIMEOUT_MS) { aniSkip.skipTimes(malId, r.episode, durationMs) } }.getOrNull().orEmpty()
                if (fromAniSkip.isNotEmpty()) publish()
            }
        } else null
        if (!p.isRefresher && a != null && !_state.value.notTheEpisode && UsualOpening.fits(durationMs, a.isMovie)) viewModelScope.launch {
            // Not before the marks had their chance: they'd take its place a moment later.
            withTimeoutOrNull(OPENING_MARK_MS) { listOfNotNull(chapterRead, timesAsked).joinAll() }
            _state.update { if (it.media?.generation == generation) it.copy(usualOpening = true) else it }
        }
        if (p.isRefresher) viewModelScope.launch {
            // Set once, so no scene is cut short: it plays from the start until then, which is its first scene anyway.
            withTimeoutOrNull(REFRESHER_MARKERS_MS) { listOfNotNull(chapterRead, timesAsked).joinAll() }
            if (publishedAs(generation) == null) return@launch
            _state.update { s -> s.copy(refresher = s.refresher?.copy(scenes = Refresher.scenes(durationMs, s.skips))) }
        }
    }

    /** A torrent's chapter reads mustn't move the player's read position, or each read would look like a seek. */
    private fun markerHeaders(media: MediaToPlay): Map<String, String> =
        if (_state.value.isTorrent) media.headers + (LocalStreamServer.PASSIVE_HEADER to "1") else media.headers

    /** Switches to [stream] for the current episode, resuming where playback was. */
    fun switchTo(stream: Stream) {
        val s = _state.value
        DebugLog.log("player") { "switch to ${describe(stream)} [${Secrets.redactUrl(stream.key)}] from [${s.currentKey?.let(Secrets::redactUrl)}]" }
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
        // Followed rather than read each second: every read maps the whole settings file again.
        val prompt = settings.settings.map { it.slowStreamPrompt }.distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, true)
        viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                val s = _state.value
                if (slowDismissed || s.slow || s.error != null || !playerBuffering) continue
                val st = stats.value ?: continue
                if (!prompt.value) continue
                val waited = System.currentTimeMillis() - bufferingSince
                val bitrate = if (durationMs > 0 && st.fileSizeBytes > 0) st.fileSizeBytes * 1000 / durationMs else null
                val slow = when (st.state) {
                    StreamStats.State.FETCHING_METADATA -> st.elapsedMs > 20_000
                    StreamStats.State.BUFFERING -> Swarm.looksSlow(waited, st.downloadRate, bitrate)
                    else -> false
                }
                if (slow) {
                    DebugLog.log("player") { "stream looks slow: $st, buffering for $waited ms, needs ${bitrate ?: "?"} B/s" }
                    _state.update { it.copy(slow = true) }
                }
            }
        }
    }

    /** Plays [r] instead of what's playing (the player was asked for another episode while open, e.g. from PiP). */
    fun play(r: PlaybackRequest) {
        lastPosition = null
        clipPosition = null
        refresher = null
        refresherSettledFor = null
        candidatesComplete = true
        preloadedAfter = -1
        loadArt(r.anilistId)
        start(r)
    }

    /**
     * Where the player should start [media]: its start position, or, when the player was recreated (a configuration
     * change) while playing it, where it had got to.
     */
    fun startPosition(media: MediaToPlay): Long =
        refresher?.positionMs?.takeIf { publishedAs(media.generation)?.isRefresher == true }
            ?: listOfNotNull(clipPosition?.at, lastPosition).firstOrNull { it.generation == media.generation }?.ms ?: media.startPositionMs

    /** From the player: [generation]'s media plays, or stopped (paused, buffering, ended). */
    fun onPlayingChanged(generation: Int, playing: Boolean) {
        publishedAs(generation)?.sitting?.onPlaying(playing, SystemClock.elapsedRealtime())
    }

    /**
     * Called by the player regularly and on pause, for the media of [generation]; writes at most every few seconds
     * unless [force]. Nothing counts until the episode has played for a few seconds, nor ever for a file that can't be
     * the episode: its place, its watched mark and the stream offered first stay as they were. Such a file only goes on
     * where it was when it's opened again ([clipPosition]).
     */
    fun onProgress(generation: Int, positionMs: Long, durationMs: Long, force: Boolean = false) {
        val a = anime ?: return
        val p = publishedAs(generation) ?: return
        if (p.isRefresher) {
            refresher?.positionMs = positionMs
            return
        }
        val r = p.request
        if (durationMs <= 0) return
        if (!ProgressRules.isWholeEpisode(durationMs, a.durationMinutes)) {
            if (endedGeneration != generation) clipPosition = ClipPosition(LastPosition(generation, r.anilistId, r.episode, positionMs), r.streamKey)
            return
        }
        lastPosition = LastPosition(generation, r.anilistId, r.episode, positionMs)
        if (!p.sitting.hasStarted(SystemClock.elapsedRealtime())) return
        if (!p.startRecorded) {
            p.startRecorded = true
            appScope.launch { runCatching { history.recordStart(a, r.episode) } }
        }
        if (positionMs >= preloadAtMs(durationMs)) preloadNext(r)
        val now = System.currentTimeMillis()
        val share = p.completionShare(completionThreshold.value, durationMs)
        val justCompleted = !p.completed && ProgressRules.isFinished(positionMs, durationMs, share)
        if (justCompleted) {
            p.completed = true
            // Not on what's being prepared instead: leaving an episode reports it once more.
            _state.update {
                if (it.media?.generation != generation) it
                else it.copy(completed = true, completedNotice = if (a.isMovie) "Completed" else "Episode ${r.episode} completed")
            }
        }
        // Saved at once when completed, so that what's said is so.
        if (!force && !justCompleted && now - lastSavedAt < 5_000) return
        lastSavedAt = now
        appScope.launch { library.savePlayback(a, r.episode, positionMs, durationMs, r.streamKey.ifEmpty { null }, at = now, completionShare = share) }
    }

    /**
     * [generation]'s media played to its end; the next episode starts if set so, unless [autoNext] is false (sleep
     * timer). The end of a file that can't be the episode is an error instead, which offers the other streams.
     */
    fun onEnded(generation: Int, durationMs: Long, autoNext: Boolean = true) {
        val p = publishedAs(generation) ?: return
        if (p.isRefresher) return finishRefresher()
        val r = p.request
        val a = anime ?: return
        endedGeneration = generation
        if (!ProgressRules.isWholeEpisode(durationMs, a.durationMinutes)) {
            clipPosition = null // a retry plays it from the start
            // With another episode on its way, that one shows instead.
            if (!_state.value.loadingNext) onPlayerError(generation, notTheEpisodeMessage(durationMs, a.durationMinutes))
            return
        }
        onProgress(generation, durationMs, durationMs, force = true)
        if (p.sitting.hasStarted(SystemClock.elapsedRealtime())) {
            appScope.launch { runCatching { history.record(a, WatchEventType.ENDED, r.episode) } }
        }
        viewModelScope.launch {
            if (autoNext && settings.current().autoPlayNext && _state.value.hasNextEpisode) playNext()
        }
    }

    fun onPlayerError(generation: Int, message: String) {
        DebugLog.log("player") { "player error (media $generation, current ${published?.generation}): $message" }
        // The previous media failing while another is prepared (its stream was just closed) isn't this one's error.
        val p = publishedAs(generation) ?: return
        if (_state.value.resolving) return
        if (p.isRefresher && leaveRefresher("it couldn't be played")) return
        _state.update { it.copy(error = message, tried = it.tried + setOfNotNull(it.currentKey)) }
    }

    fun retry() {
        val s = _state.value
        start(request, candidates = s.candidates, tried = s.tried - setOfNotNull(s.currentKey))
    }

    /** Whether the player's report about [generation] is about the media playing now (not one being replaced). */
    fun isCurrent(generation: Int): Boolean = publishedAs(generation) != null && !_state.value.resolving

    /**
     * The player couldn't recover [generation]'s stream by preparing it again: opens it again, as Retry does, without
     * showing an error. It resumes where the player was. False when something else is on its way instead (the next
     * episode being looked up, say), which a reconnect mustn't cancel.
     */
    fun reconnect(generation: Int): Boolean {
        if (!isCurrent(generation) || _state.value.loadingNext || nextJob?.isActive == true) return false
        val s = _state.value
        start(request, candidates = s.candidates, tried = s.tried, reconnecting = true)
        return true
    }

    /**
     * From half-way through an episode, finds the next one's stream and downloads all of it, so "Next episode" (or
     * auto-play) starts at once and plays without waiting on peers; of a cached debrid link, its start and end. Picks
     * exactly what [playNext] will.
     */
    private fun preloadNext(r: PlaybackRequest) {
        val a = anime ?: return
        if (preloadedAfter == r.episode || !_state.value.hasNextEpisode || r.isAuto) return
        preloadedAfter = r.episode
        viewModelScope.launch {
            attempt {
                val next = r.episode + 1
                val title = PlaybackRequest.retitle(r.title, next, a.isMovie)
                if (coordinator.downloaded(a.id, next, title)?.preferred == true) return@attempt // it's all here
                val pick = streams.autoPick(a.id, next, r.bingeGroup).stream ?: return@attempt
                // A direct link that isn't marked as cached may lead to a clip saying it's being downloaded, not the episode.
                if (pick.source is StreamSource.Http && StreamTag.CACHED !in pick.tags) return@attempt
                val ahead = PlaybackRequest.from(a.id, next, title, pick)
                if (!request.sameEpisode(r)) return@attempt // another episode plays now
                preloaded?.takeIf { !it.sameDownload(ahead) }?.let(coordinator::cancelPreload)
                preloaded = ahead
                coordinator.preload(ahead, whole = true)
            }
        }
    }

    /**
     * Gives up the next episode's download unless [r] is what it was for: another episode (or another source of it)
     * plays instead. An auto request for its episode waits for [settlePreload]: until it's resolved, which stream it
     * plays isn't known. The same episode again (a retry, another source) keeps it. A complete one stays on disk; the
     * engine only drops an incomplete one's data. One of the same torrent (another episode of the batch) isn't given up
     * yet: opening the torrent takes it over, with its metadata and peers ([start]).
     */
    private fun dropPreloadUnless(r: PlaybackRequest) {
        val p = preloaded ?: return
        if (r.sameEpisode(request) || p.sameEpisode(r)) {
            // For the same episode too: a preload left for it by an auto request that never resolved.
            if (!r.isAuto) settlePreload(r)
            return
        }
        preloadedAfter = -1 // back on the episode it was for, it's fetched again
        if (!r.isAuto && p.sameDownload(r)) return
        coordinator.cancelPreload(p)
        preloaded = null
    }

    /** Once an auto request is resolved to [r]: the preload for its episode is used if it's the same torrent, else given up. */
    private fun settlePreload(r: PlaybackRequest) {
        val p = preloaded?.takeIf { it.sameEpisode(r) } ?: return
        if (!p.sameDownload(r)) coordinator.cancelPreload(p)
        preloaded = null
    }

    /**
     * Also saved, so after process death the player comes back to this episode, not the one it was opened with; from a
     * refresher, to the episode it was for.
     */
    private fun setRequest(r: PlaybackRequest) {
        request = r
        showId.value = r.anilistId
        savedState[PlayerActivity.EXTRA_REQUEST] = (refresher?.then ?: r).encode()
    }

    /** Finds the next episode's stream, preferring the same release (binge group, e.g. the same batch torrent). */
    fun playNext() {
        if (refresher != null) return finishRefresher()
        playEpisode(request.episode + 1)
    }

    /** The episode before this one (same preference as [playNext]): null if it's starting, else why not. */
    fun playPrevious(): String? {
        val a = anime ?: return "Still loading the show"
        if (a.isMovie || request.episode <= 1) return "No previous episode"
        return if (playEpisode(request.episode - 1)) null else "Already loading an episode"
    }

    /** Plays [episode], picked from the list: also in place of one still being looked for. Null if it's starting, else why not. */
    fun playPicked(episode: Int): String? {
        val run = refresher
        if (run != null) {
            if (episode == run.then.episode) {
                finishRefresher()
                return null
            }
            // Asked for itself, the refresher's episode is no longer one.
            refresher = null
        }
        nextJob?.cancel()
        _state.update { it.copy(loadingNext = false) }
        return if (playEpisode(episode)) null else "Still loading the show"
    }

    private val Anime.hasOtherEpisodes get() = !isMovie && availableEpisodes != 1

    /** Another episode couldn't be started: said over the one playing, which goes on; in its place once that has ended. */
    private fun nextFailed(why: String) = _state.update {
        val playing = it.error == null && it.media != null && it.media.generation != endedGeneration
        if (playing) it.copy(loadingNext = false, notice = why) else it.copy(loadingNext = false, error = why)
    }

    /** The notice was shown. */
    fun consumeNotice() = _state.update { it.copy(notice = null) }

    /** The reminder that the episode is completed was shown. */
    fun consumeCompletedNotice() = _state.update { it.copy(completedNotice = null) }

    /** False if it didn't start: the show isn't loaded yet, or another episode is already loading. */
    private fun playEpisode(next: Int): Boolean {
        val a = anime ?: return false
        if (_state.value.loadingNext) return false
        _state.update { it.copy(loadingNext = true) }
        nextJob = viewModelScope.launch {
            attempt {
                val title = PlaybackRequest.retitle(request.title, next, a.isMovie)
                val kept = attempt { coordinator.downloaded(a.id, next, title) }.getOrNull()
                val search = if (kept?.preferred == true) null else attempt { streams.autoPick(a.id, next, request.bingeGroup) }
                if (kept != null && search?.getOrNull()?.stream == null) {
                    lastPosition = null
                    candidatesComplete = false
                    start(kept.request)
                    return@launch
                }
                val (found, pick) = checkNotNull(search).getOrThrow()
                if (pick == null) {
                    nextFailed("No streams found for episode $next")
                    return@launch
                }
                lastPosition = null
                candidatesComplete = found.complete
                start(PlaybackRequest.from(a.id, next, title, pick), candidates = found.streams)
            }.onFailure { e -> nextFailed(e.message ?: "Couldn't load episode $next") }
        }
        return true
    }

    /** What the player remembers for [generation]'s show, and which release that media is; null for an older media. */
    suspend fun remembered(generation: Int): Remembered? {
        val r = publishedAs(generation)?.request ?: return null
        val saved = attempt { showPlayback.get(r.anilistId) }.getOrNull() ?: ShowPlayback()
        return Remembered(generation, saved, releaseOf(r))
    }

    /** The user picked an audio track: this show plays that one from now on, where a release has it. */
    fun rememberAudio(pick: TrackPick) = rememberForShow { it.copy(audio = pick) }

    /** The user picked a subtitle track. */
    fun rememberSubtitle(pick: TrackPick) = rememberForShow { it.copy(subtitle = pick, subtitlesOff = false) }

    /** The user turned subtitles off. */
    fun rememberSubtitlesOff() = rememberForShow { it.copy(subtitlesOff = true) }

    /** The user set [generation]'s subtitle delay: kept for its release only. */
    fun rememberDelay(generation: Int, ms: Long) {
        val r = publishedAs(generation)?.request ?: return
        val release = releaseOf(r) ?: return
        appScope.launch { attempt { showPlayback.update(r.anilistId) { it.withDelay(release, ms) } } }
    }

    private fun rememberForShow(edit: (ShowPlayback) -> ShowPlayback) {
        val id = published?.request?.anilistId ?: return
        appScope.launch { attempt { showPlayback.update(id, edit) } }
    }

    override fun onCleared() {
        // Only this player's stream: an episode opened in an external player since then keeps streaming.
        appScope.launch { coordinator.release(owner = this@PlayerViewModel) }
        // The next episode won't be played here: an incomplete download of it goes, unless files are kept.
        preloaded?.let(coordinator::cancelPreload)
    }

    companion object {
        /**
         * Which release [r] is, for its subtitle delay: its release group (from the addon, else the file name), else its
         * torrent. Null for a direct link that names no group.
         */
        fun releaseOf(r: PlaybackRequest): String? =
            TrackMemory.releaseId(r.releaseGroup ?: StreamParser.parseReleaseGroup(r.fileNameHint), r.infoHash)

        /** How long reading chapters or asking AniSkip may take; a torrent may still be fetching the file's start. */
        const val MARKERS_TIMEOUT_MS = 90_000L

        /** How long a refresher waits for them to choose its scenes: less than its first scene lasts. */
        private const val REFRESHER_MARKERS_MS = 6_000L

        /** How long "Skip opening" waits for them before it guesses; marks that come later still replace it. */
        private const val OPENING_MARK_MS = 5_000L

        /** A file that can't be the episode says so when it starts, if it lasts longer than this. */
        private const val SHORT_FILE_NOTICE_MS = 10_000L

        /** Why a file that ended after [durationMs] didn't count, for an episode of usually [expectedMinutes]. */
        fun notTheEpisodeMessage(durationMs: Long, expectedMinutes: Int?): String {
            val expected = expectedMinutes?.takeIf { it > 0 }?.let { " instead of about $it min" }.orEmpty()
            return "This file is only ${formatClock(durationMs)} long$expected. It may be broken, the wrong file, or a clip " +
                "saying the episode is still being downloaded. It wasn't counted as watched."
        }

        /** Where in an episode the next one starts downloading whole: half-way through. */
        fun preloadAtMs(durationMs: Long): Long = durationMs / 2

        /** "1080p · SubsPlease · 120 seeders" */
        fun describe(stream: Stream): String = listOfNotNull(
            stream.quality.label.takeIf { it != "?" },
            stream.releaseGroup ?: stream.provider ?: stream.addonName,
            stream.seeders?.let { "$it seeders" },
        ).joinToString(" · ")
    }
}
