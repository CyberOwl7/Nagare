package io.github.cyberowl7.nagare.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.MetadataRepository
import io.github.cyberowl7.nagare.core.model.ActivityFeed
import io.github.cyberowl7.nagare.core.model.TimelineEvent
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import io.github.cyberowl7.nagare.core.model.UpcomingEpisode
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.net.background
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.FastScrollbar
import io.github.cyberowl7.nagare.ui.components.InfoCard
import io.github.cyberowl7.nagare.ui.components.ListHeading
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.LocalUiDims
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.POSTER_GAP
import io.github.cyberowl7.nagare.ui.components.Pill
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.RowTime
import io.github.cyberowl7.nagare.ui.components.SectionHeader
import io.github.cyberowl7.nagare.ui.components.ShowRow
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.behindLabel
import io.github.cyberowl7.nagare.ui.components.episodeCount
import io.github.cyberowl7.nagare.ui.components.episodeRange
import io.github.cyberowl7.nagare.ui.components.nextEpisodeLine
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.readableInset
import io.github.cyberowl7.nagare.ui.components.spoiler
import io.github.cyberowl7.nagare.ui.select.selectableShow
import io.github.cyberowl7.nagare.ui.select.selectionStripes
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActivityState(
    val feed: ActivityFeed = ActivityFeed(),
    /** Next-episode thumbnails (from cached ani.zip metadata) by anime id. */
    val thumbnails: Map<Int, String> = emptyMap(),
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** Some addon that's on gives streams; without one no episode plays. */
    val hasAddons: Boolean = true,
    val needsReauth: Boolean = false,
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    /** Shows listed under "Continue watching" before "Show all"; 0 lists every one. */
    val continueLimit: Int = 7,
    val fastScrollbar: Boolean = true,
)

/** The feed without the shows marked "Ignore" (the action card). */
private fun ActivityFeed.without(ignored: Set<Int>): ActivityFeed =
    if (ignored.isEmpty()) this else copy(unfinished = unfinished.filter { it.anime.id !in ignored }, upcoming = upcoming.filter { it.anime.id !in ignored })

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val activity: ActivityRepository,
    metadata: MetadataRepository,
    addons: AddonRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val refreshing = MutableStateFlow(false)

    private val feedWithThumbs = activity.feed.mapLatest { feed ->
        // One query for every show, not one per show.
        feed to metadata.cachedThumbnails(feed.unfinished.associate { it.anime.id to it.nextEpisode })
    }

    val state: StateFlow<ActivityState> = combine(
        combine(feedWithThumbs, settings.showFlags) { (feed, thumbs), flags -> feed.without(flags.ignored) to thumbs },
        refreshing,
        addons.addons.map { list -> list.any { it.enabled && it.providesAnime } },
        accounts.account.map { it?.needsReauth == true },
        settings.settings.map { Triple(it.titleLanguage, it.continueLimit, it.fastScrollbar) },
    ) { (feed, thumbs), busy, hasAddons, reauth, (lang, limit, scrollbar) ->
        ActivityState(
            feed, thumbs, loaded = true, refreshing = busy, hasAddons = hasAddons, needsReauth = reauth, titleLanguage = lang,
            continueLimit = limit, fastScrollbar = scrollbar,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityState())

    init {
        // The feed is already on screen from the library: this only freshens airing times, so it gives way to
        // whatever the user opens next, and skips shows refreshed a few minutes ago.
        viewModelScope.launch { attempt { background { activity.refresh() } } }
    }

    /** Fresh airing times and episode counts (a pull to refresh); the feed itself is local and always current. */
    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            try {
                attempt { activity.refresh(force = true) } // offline: the cached schedule is still shown
            } finally {
                refreshing.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    onOpen: (Int) -> Unit,
    onPlay: (Int, Int) -> Unit,
    onAddSources: () -> Unit,
    onDiscover: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSchedule: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onChooseSource: (Int, Int) -> Unit = { _, _ -> },
    contentPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    vm: ActivityViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val feed = state.feed
    val list = rememberLazyListState()
    var showAllUnfinished by rememberSaveable { mutableStateOf(false) }
    // A tablet has room for two shows side by side.
    val columns = if (readableInset(TWO_COLUMNS) > 0.dp) 2 else 1
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
            if (!state.hasAddons) {
                item {
                    InfoCard(
                        "Episodes can't play yet",
                        "Nagare comes without streams. To watch, find a compatible Stremio addon and add its link.",
                        "Add source",
                        onAddSources,
                    )
                }
            }
            if (state.needsReauth) {
                item { InfoCard("Log in to AniList again", "Your progress is saved and syncs after you log in.", "Settings", onOpenSettings) }
            }

            // Unfinished shows always come first.
            if (feed.unfinished.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Continue watching",
                        subtitle = feed.unfinished.sumOf { it.behind }.let { if (it > 0) "${episodeCount(it)} waiting" else null },
                    )
                }
                val limit = state.continueLimit
                val capped = limit > 0 && feed.unfinished.size > limit
                val shown = if (capped && !showAllUnfinished) feed.unfinished.take(limit) else feed.unfinished
                // The one watched last stands out; on a tablet it shares its line with the next.
                item(key = "u${shown[0].anime.id}") {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(POSTER_GAP)) {
                        shown.take(columns).forEach { show ->
                            FeaturedShow(
                                show,
                                thumbnail = state.thumbnails[show.anime.id],
                                lang = state.titleLanguage,
                                onPlay = { onPlay(show.anime.id, show.nextEpisode) },
                                onChooseSource = { onChooseSource(show.anime.id, show.nextEpisode) },
                                onOpen = { onOpen(show.anime.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - shown.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                items(shown.drop(columns).chunked(columns), key = { "u${it[0].anime.id}" }, contentType = { "unfinished" }) { line ->
                    Row {
                        line.forEach { show ->
                            UnfinishedRow(
                                show,
                                thumbnail = state.thumbnails[show.anime.id],
                                lang = state.titleLanguage,
                                onPlay = { onPlay(show.anime.id, show.nextEpisode) },
                                onChooseSource = { onChooseSource(show.anime.id, show.nextEpisode) },
                                onOpen = { onOpen(show.anime.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (capped) {
                    item(key = "u-more") {
                        TextButton(onClick = { showAllUnfinished = !showAllUnfinished }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(if (showAllUnfinished) "Show fewer" else "Show all (${feed.unfinished.size - limit} more)")
                        }
                    }
                }
            }

            if (feed.upcoming.isNotEmpty()) {
                item { SectionHeader("Upcoming", action = "Schedule", onAction = onOpenSchedule) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(POSTER_GAP)) {
                        items(feed.upcoming, key = { "c${it.anime.id}" }) { up -> UpcomingCard(up, state.titleLanguage) { onOpen(up.anime.id) } }
                    }
                }
            }

            if (feed.timeline.isNotEmpty()) {
                item { SectionHeader("History", action = "See all", onAction = onOpenHistory) }
                feed.timeline.forEach { day ->
                    item(key = "d${day.day}", contentType = "day") {
                        ListHeading(LocalFormats.current.day(day.day))
                    }
                    items(
                        day.events,
                        key = { "e${day.day}-${it.anime.id}-${it.at}-${it is TimelineEvent.Finished}" },
                        contentType = { "event" },
                    ) { event ->
                        TimelineRow(event, state.titleLanguage) { onOpen(event.anime.id) }
                    }
                }
            }

            if (state.loaded && feed.unfinished.isEmpty() && feed.upcoming.isEmpty() && feed.timeline.isEmpty()) {
                item {
                    MessageBox(
                        "Shows you're watching, new episodes and what you've finished show up here.",
                        Modifier.padding(top = 40.dp),
                        "Find something to watch",
                        onDiscover,
                        icon = Icons.Outlined.Explore,
                        title = "Nothing here yet",
                    )
                }
            }
        }
        if (state.fastScrollbar) FastScrollbar(list, Modifier.align(Alignment.TopEnd).padding(contentPadding))
    }
}

/** The show to go on with, large: tap its picture to play the next episode, or the text to open the show. */
@Composable
private fun FeaturedShow(
    show: UnfinishedShow,
    thumbnail: String?,
    lang: TitleLanguage,
    onPlay: () -> Unit,
    onChooseSource: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = if (colors.surfaceContainer == colors.background) BorderStroke(1.dp, colors.outlineVariant) else null,
        modifier = modifier,
    ) {
        Column(Modifier.selectableShow(show.anime, onOpen)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(FEATURED_ASPECT).selectionStripes(show.anime)
                    .combinedClickable(onClick = onPlay, onLongClick = onChooseSource, onLongClickLabel = "Choose a source"),
            ) {
                val art = show.anime.bannerUrl ?: thumbnail
                Artwork(
                    art ?: show.anime.coverUrl,
                    // The banner gives nothing away; the next episode's own thumbnail could.
                    Modifier.fillMaxSize().spoiler(art != null && art == thumbnail),
                    show.anime.placeholderColor(colors.surfaceContainerHigh),
                )
                PlayMark(show, 52.dp, Modifier.align(Alignment.Center))
                show.progress?.let { WatchProgress(it.fraction, Modifier.align(Alignment.BottomCenter)) }
            }
            val behind: @Composable (Modifier) -> Unit = { place ->
                if (show.behind > 0) Pill(behindLabel(show.behind), place, container = colors.primaryContainer, content = colors.onPrimaryContainer)
            }
            // Large text needs the whole width for the title.
            val tight = LocalUiDims.current.tight
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(show.anime.title.preferred(lang), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    QuietText(nextEpisodeLine(show), Modifier.padding(top = 2.dp))
                    if (tight) behind(Modifier.padding(top = 6.dp))
                }
                if (!tight) behind(Modifier.padding(start = 12.dp))
            }
        }
    }
}

/** The play button in the middle of a show's picture. */
@Composable
private fun PlayMark(show: UnfinishedShow, size: Dp, modifier: Modifier = Modifier) {
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = CircleShape, modifier = modifier.size(size)) {
        Icon(Icons.Filled.PlayArrow, contentDescription = "Play episode ${show.nextEpisode}", tint = Color.White, modifier = Modifier.padding(size / 6))
    }
}

/** One show with episodes waiting: tap to play the next one, or the text to open the show. */
@Composable
private fun UnfinishedRow(
    show: UnfinishedShow,
    thumbnail: String?,
    lang: TitleLanguage,
    onPlay: () -> Unit,
    onChooseSource: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().selectableShow(show.anime, onOpen).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(LocalUiDims.current.episodeThumb).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
                .selectionStripes(show.anime)
                .combinedClickable(onClick = onPlay, onLongClick = onChooseSource, onLongClickLabel = "Choose a source"),
        ) {
            Artwork(
                thumbnail ?: show.anime.bannerUrl ?: show.anime.coverUrl,
                // The next episode isn't watched yet: its own thumbnail could spoil it.
                Modifier.fillMaxSize().spoiler(thumbnail != null),
                show.anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            PlayMark(show, 36.dp, Modifier.align(Alignment.Center))
            show.progress?.let { WatchProgress(it.fraction, Modifier.align(Alignment.BottomCenter)) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(show.anime.title.preferred(lang), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            QuietText(nextEpisodeLine(show), Modifier.padding(top = 2.dp))
            if (show.behind > 0) {
                Text(
                    behindLabel(show.behind),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun UpcomingCard(up: UpcomingEpisode, lang: TitleLanguage, onClick: () -> Unit) {
    PosterCard(
        up.anime,
        lang,
        onClick,
        modifier = Modifier.width(LocalUiDims.current.posterWidth),
        // Side by side they don't fit under a poster ("Tomorrow 4:07 PM"); the third line is for large text.
        subtitle = "Episode ${up.episode}\n${LocalFormats.current.airing(up.airingAtEpochSec).replaceFirstChar(Char::uppercase)}",
        subtitleLines = 3,
    )
}

@Composable
private fun TimelineRow(event: TimelineEvent, lang: TitleLanguage, onClick: () -> Unit) {
    ShowRow(
        event.anime,
        event.anime.title.preferred(lang),
        Modifier.selectableShow(event.anime, onClick),
        trailing = { RowTime(event.at) },
    ) {
        when (event) {
            is TimelineEvent.Watched -> QuietText("Watched ${episodeRange(event.from, event.to).replaceFirstChar { it.lowercase() }}")
            is TimelineEvent.Finished -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
                QuietText("Finished the show", Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

/** AniList's banners are wide and low: cut to this, most of one still shows. */
private const val FEATURED_ASPECT = 2.2f
private val TWO_COLUMNS = 720.dp
