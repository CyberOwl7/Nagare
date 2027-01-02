package io.github.cyberowl7.nagare.ui.details

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.NetworkOutlook
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamOutlook
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.player.PlayerActivity
import io.github.cyberowl7.nagare.player.StreamingService
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.Badge
import io.github.cyberowl7.nagare.ui.components.DismissBack
import io.github.cyberowl7.nagare.ui.components.Hint
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.LoadError
import io.github.cyberowl7.nagare.ui.components.LoadingBox
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.LocalUiDims
import io.github.cyberowl7.nagare.ui.components.MenuItem
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.Pill
import io.github.cyberowl7.nagare.ui.components.PosterRail
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SectionHeader
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.dismissDrag
import io.github.cyberowl7.nagare.ui.components.episodeCount
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import io.github.cyberowl7.nagare.ui.components.formatTenths
import io.github.cyberowl7.nagare.ui.components.heroHeight
import io.github.cyberowl7.nagare.ui.components.icon
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.spoiler
import io.github.cyberowl7.nagare.ui.components.starScore
import io.github.cyberowl7.nagare.ui.components.stripHtml
import io.github.cyberowl7.nagare.ui.components.timeLeftLabel
import io.github.cyberowl7.nagare.ui.select.RemoveShowsDialog
import io.github.cyberowl7.nagare.ui.select.ShowActionSheet
import io.github.cyberowl7.nagare.ui.select.ShowActionsViewModel
import io.github.cyberowl7.nagare.ui.select.SyncSwitch
import java.time.LocalDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(
    onBack: () -> Unit,
    onAddSources: () -> Unit,
    onOpen: (Int) -> Unit,
    onSwitchSeason: (Int) -> Unit,
    onGenre: (String) -> Unit = {},
    vm: DetailsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        vm.eventFlow.collect { e ->
            when (e) {
                is DetailsEvent.Play -> if (e.external) {
                    StreamingService.startExternal(context, e.request)
                } else {
                    context.startActivity(PlayerActivity.intent(context, e.request), PlayerActivity.openAnimation(context))
                }
                is DetailsEvent.Message -> Toast.makeText(context, e.text, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val anime = state.anime
    val staged by vm.staged.collectAsStateWithLifecycle()
    var actionsOpen by remember { mutableStateOf(false) }
    // A selection of marks to save: Back first drops it (its card slides down with the gesture; swiping it down too).
    val marksDrag = io.github.cyberowl7.nagare.ui.components.rememberDismissDrag { vm.discardStaged(); true }
    LaunchedEffect(staged.isNotEmpty()) { if (staged.isNotEmpty()) marksDrag.reset() }
    DismissBack(marksDrag, enabled = staged.isNotEmpty())
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            anime == null && state.loadError != null -> LoadError(state.loadError!!, { vm.load() })
            anime == null -> LoadingBox()
            else -> DetailsContent(state, anime, vm, staged, onOpen, onSwitchSeason, onGenre, onMore = { actionsOpen = true })
        }
        // No back arrow: pull the page down, or use Back.
        AnimatedVisibility(
            staged.isNotEmpty(),
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
            enter = androidx.compose.animation.slideInVertically { it },
            exit = androidx.compose.animation.slideOutVertically { it },
        ) {
            Box(
                Modifier.graphicsLayer { translationY = marksDrag.offset }.dismissDrag(marksDrag),
            ) {
                SaveMarksCard(staged, onSave = vm::saveStaged, onCancel = vm::discardStaged)
            }
        }
    }
    ShowActionSheet(anime, anime?.title?.preferred(state.titleLanguage).orEmpty(), actionsOpen, onDone = { actionsOpen = false })
    val network by vm.networkOutlook.collectAsStateWithLifecycle()
    StreamsSheet(
        state.sheet,
        title = { episode -> if (anime?.isMovie == true) anime.title.preferred(state.titleLanguage) else "Episode $episode" },
        network,
        durationSec = anime?.durationMinutes?.times(60),
        onDismiss = vm::closeStreams,
        onPlay = { vm.play(it, external = false) },
        onExternal = { vm.play(it, external = true) },
        onAddSources = {
            vm.closeStreams()
            onAddSources()
        },
        onRetry = { state.sheet?.let { vm.openStreams(it.episode) } },
    )
}

@Composable
private fun DetailsContent(
    state: DetailsState,
    anime: Anime,
    vm: DetailsViewModel,
    staged: Map<Int, Boolean>,
    onOpen: (Int) -> Unit,
    onSwitchSeason: (Int) -> Unit,
    onGenre: (String) -> Unit,
    onMore: () -> Unit,
) {
    // Remembered: a long show has a thousand episodes, and this recomposes on every state change (the stream sheet).
    val episodes = remember(state.anime, state.episodes) { vm.episodeList(state) }
    val watchedCount = remember(episodes, state.progress, state.entry?.progress) {
        episodes.count { state.isWatched(it.number) }
    }
    val onDisk by hiltViewModel<DownloadedMarksViewModel>().of(anime.id).collectAsStateWithLifecycle(emptySet())
    val lang = state.titleLanguage
    val chain = state.seasons
    // A long show's episodes come fifty at a time, from the ones the user is up to.
    val ranges = remember(episodes) { episodeRanges(episodes) }
    var pickedRange by rememberSaveable(anime.id) { mutableStateOf<Int?>(null) }
    // Remembered: working it out goes through the progress of every episode.
    val upTo = remember(ranges, state.anime, state.entry, state.progress, state.completionThreshold) { rangeAt(ranges, state.openAtEpisode) }
    val range = (pickedRange ?: upTo).coerceIn(0, ranges.lastIndex.coerceAtLeast(0))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (staged.isEmpty()) 32.dp else 160.dp)) {
        item { Hero(anime, state) }
        item { Actions(state, anime, vm, onMore) }
        if (state.askToRate) {
            item(key = "rate") {
                RatePromptCard(
                    onRate = { vm.setScore(it.toDouble()) },
                    onDismiss = vm::dismissRatePrompt,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (anime.genres.isNotEmpty()) {
            item {
                FlowRow(
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    anime.genres.forEach { GenrePill(it) { onGenre(it) } }
                }
            }
        }
        item { Description(anime.description) }

        if (chain != null && (chain.seasons.size > 1 || chain.extras.isNotEmpty())) {
            item { SectionHeader("Seasons") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(chain.seasons, key = { _, s -> s.id }) { i, season ->
                        FilterChip(
                            selected = season.id == anime.id,
                            onClick = { if (season.id != anime.id) onSwitchSeason(season.id) },
                            label = { Text(listOfNotNull("Season ${i + 1}", season.seasonYear?.toString()).joinToString(" · ")) },
                        )
                    }
                    items(chain.extras, key = { "x${it.id}" }) { extra ->
                        FilterChip(
                            selected = extra.id == anime.id,
                            onClick = { if (extra.id != anime.id) onOpen(extra.id) },
                            label = {
                                Text(
                                    "${extra.format.label}: ${extra.title.preferred(lang)}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 220.dp),
                                )
                            },
                        )
                    }
                }
            }
        }

        item {
            val counted = state.entry != null && !anime.isMovie
            SectionHeader(
                if (anime.isMovie) "Movie" else "Episodes",
                // The counter already says how many are watched.
                subtitle = if (anime.isMovie || episodes.isEmpty()) null else episodesOut(episodes.size, anime.episodes) +
                    if (!counted && watchedCount > 0) " · $watchedCount watched" else "",
                trailing = { if (counted) EpisodeCounter(state.entry.progress, anime.episodes, vm::setProgress) },
            )
        }
        if (ranges.size > 1) {
            item(key = "ranges") {
                LazyRow(
                    state = rememberLazyListState((range - 1).coerceAtLeast(0)),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(ranges) { i, r ->
                        FilterChip(selected = i == range, onClick = { pickedRange = i }, label = { Text("${r.first().number}–${r.last().number}") })
                    }
                }
            }
        }
        if (episodes.isEmpty()) {
            item {
                Text(
                    if (anime.status == AiringStatus.NOT_YET_RELEASED) "Not aired yet" else "No episode information",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        items(ranges.getOrElse(range) { emptyList() }, key = { it.number }, contentType = { "episode" }) { ep ->
            val pending = staged[ep.number]
            val watched = pending ?: state.isWatched(ep.number)
            // A side swipe stages the episode watched (or unwatched) and springs back; Save makes it so.
            val swipe = rememberSwipeToDismissBoxState()
            val swipeScope = rememberCoroutineScope()
            SwipeToDismissBox(
                swipe,
                backgroundContent = { SwipeBackground(watched) },
                onDismiss = {
                    vm.stage(ep.number)
                    swipeScope.launch { swipe.reset() }
                },
            ) {
                EpisodeCard(
                    ep,
                    // A movie is its one episode: its own name and length say more than "Episode 1".
                    title = if (anime.isMovie) anime.title.preferred(lang) else ep.title?.let { "${ep.number}. $it" } ?: "Episode ${ep.number}",
                    minutes = ep.runtimeMinutes ?: anime.durationMinutes.takeIf { anime.isMovie },
                    numbered = !anime.isMovie,
                    state.progress[ep.number],
                    watched = watched,
                    pending = pending != null,
                    downloaded = ep.number in onDisk,
                    fallbackImage = anime.bannerUrl ?: anime.coverUrl,
                    // While marks are being picked, a tap picks another one instead of playing.
                    onClick = { if (staged.isNotEmpty()) vm.stage(ep.number) else vm.playEpisode(ep.number) },
                    onLongClick = { vm.openStreams(ep.number) },
                    onToggleWatched = { vm.stage(ep.number) },
                    onMarkUpTo = { vm.stageUpTo(ep.number) },
                )
            }
        }
        val next = anime.nextAiringEpisode
        val nextAt = anime.nextAiringAtEpochSec
        if (next != null && nextAt != null && range == ranges.lastIndex.coerceAtLeast(0)) {
            item { UpcomingEpisodeRow(next, nextAt) }
        }

        val details = state.details
        val seasonIds = chain?.let { c -> (c.seasons + c.extras).map { it.id }.toSet() } ?: emptySet()
        val related = details?.relations.orEmpty().map { it.anime }.filter { it.id != anime.id && it.id !in seasonIds }.distinctBy { it.id }
        if (related.isNotEmpty()) {
            item { SectionHeader("Related") }
            item { PosterRail(related, lang, { onOpen(it.id) }, subtitle = { it.format.label }) }
        }
        val recs = details?.recommendations.orEmpty().map { it.anime }.distinctBy { it.id }
        if (recs.isNotEmpty()) {
            item { SectionHeader("More like this") }
            item { PosterRail(recs, lang, { onOpen(it.id) }, subtitle = { it.starScore }) }
        }
    }
}

@Composable
private fun SwipeBackground(watched: Boolean) {
    Row(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val label = if (watched) "Mark unwatched" else "Mark watched"
        repeat(2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(label, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** One of the show's genres; tapping it lists that genre's shows. */
@Composable
private fun GenrePill(genre: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape) {
        Text(genre, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** [episodes] in ranges of fifty; all in one while there are few enough to scroll through. */
internal fun episodeRanges(episodes: List<Episode>): List<List<Episode>> = when {
    episodes.isEmpty() -> emptyList()
    episodes.size <= RANGES_FROM -> listOf(episodes)
    else -> episodes.chunked(RANGE)
}

/** Which of [ranges] has [episode]; the last one for an episode past them all, the first when there's none. */
internal fun rangeAt(ranges: List<List<Episode>>, episode: Int?): Int =
    if (episode == null) 0 else ranges.indexOfLast { it.first().number <= episode }.coerceAtLeast(0)

private const val RANGE = 50
private const val RANGES_FROM = 60
private val HERO_HEIGHT = 380.dp

/** Full-bleed backdrop under the status bar, fading into the page, with the poster and title on top. */
@Composable
private fun Hero(anime: Anime, state: DetailsState) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(heroHeight(HERO_HEIGHT))) {
        Artwork(state.backdrop ?: anime.bannerUrl ?: anime.coverUrl, Modifier.fillMaxSize(), anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainer))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f),
                    0.25f to Color.Transparent,
                    0.55f to background.copy(alpha = 0.55f),
                    1f to background,
                ),
            ),
        )
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            Artwork(
                anime.coverUrl,
                Modifier.width(108.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium),
                anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    anime.title.preferred(state.titleLanguage),
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    anime.seasonYear?.let { y -> anime.season?.let { "${it.lowercase().replaceFirstChar(Char::uppercase)} $y" } ?: "$y" },
                    anime.format.label,
                    anime.episodes?.takeIf { !anime.isMovie }?.let(::episodeCount),
                    anime.durationMinutes?.takeIf { anime.isMovie }?.let { "$it min" },
                ).joinToString(" · ")
                QuietText(meta, Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    anime.starScore?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                    if (anime.status == AiringStatus.RELEASING) {
                        Text("Airing", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    }
                    state.details?.studios?.firstOrNull()?.let { QuietText(it, maxLines = 1) }
                }
            }
        }
    }
}

/** Downloads [ep], or every episode left from it, to watch later without waiting (or offline). */
@Composable
private fun RowScope.DownloadButton(state: DetailsState, anime: Anime, ep: Int, vm: DetailsViewModel) {
    var open by remember { mutableStateOf(false) }
    SquareButton(Icons.Filled.Download, "Download", { open = true })
    val left = remember(state, ep) { vm.episodesLeft(state, ep) }
    MenuSheet(expanded = open, onDismissRequest = { open = false }, title = "Download") {
        MenuItem(
            text = { Text(if (anime.isMovie) "The movie" else "Episode $ep") },
            onClick = {
                open = false
                vm.download(listOf(ep))
            },
        )
        if (left.size > 1) {
            MenuItem(
                text = { Text("The ${left.size} episodes left (${left.first()}–${left.last()})") },
                onClick = {
                    open = false
                    vm.download(left)
                },
            )
        }
    }
}

/** A square button beside a wide one, with the same height and look in both of the page's rows; shares the width in a row of its own. */
@Composable
private fun RowScope.SquareButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val tight = LocalUiDims.current.tight
    Box(if (tight) Modifier.weight(1f) else Modifier) {
        Hint(label) {
            FilledTonalIconButton(
                onClick = onClick,
                modifier = if (tight) Modifier.fillMaxWidth().height(ACTION_HEIGHT) else Modifier.size(ACTION_HEIGHT),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(icon, contentDescription = label)
            }
        }
    }
}

private val ACTION_HEIGHT = 52.dp
/** On a tablet, a Play button as wide as the screen would be more banner than button. */
private val ACTIONS_WIDTH = 560.dp

/** "12 episodes", or "8 of 24 episodes out" while a show is airing. */
internal fun episodesOut(out: Int, total: Int?): String =
    if (total != null && total > out) "$out of $total episodes out" else episodeCount(out)

/** How many episodes are watched, one less or one more at a tap. */
@Composable
private fun EpisodeCounter(progress: Int, total: Int?, onChange: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = CircleShape, modifier = Modifier.padding(end = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HintIconButton(Icons.Filled.Remove, "One episode less", { onChange(progress - 1) }, enabled = progress > 0)
            Text("$progress / ${total ?: "?"}", style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            HintIconButton(Icons.Filled.Add, "One episode more", { onChange(progress + 1) })
        }
    }
}

/** Play/resume, and the list entry: its status and what else can be done with the show. */
@Composable
private fun Actions(state: DetailsState, anime: Anime, vm: DetailsViewModel, onMore: () -> Unit) {
    // Where the wide buttons need the whole width for their words, the square ones share a row of their own.
    val tight = LocalUiDims.current.tight
    val forPlaying: @Composable RowScope.() -> Unit = {
        state.nextEpisode?.let { ep ->
            if (state.autoPick) SquareButton(Icons.Filled.Layers, "Choose a source", { vm.openStreams(ep) })
            DownloadButton(state, anime, ep, vm)
        }
    }
    val forTheShow: @Composable RowScope.() -> Unit = {
        if (state.entry != null && (anime.status == AiringStatus.RELEASING || anime.status == AiringStatus.NOT_YET_RELEASED)) {
            SquareButton(
                if (state.alertsMuted) Icons.Outlined.NotificationsOff else Icons.Filled.NotificationsActive,
                if (state.alertsMuted) "New-episode alerts off" else "New-episode alerts on",
                { vm.toggleAlerts() },
            )
        }
        // The actions of Discover's and Activity's card, for this show: watch later, remind, ignore, hide...
        SquareButton(Icons.Filled.MoreVert, "More actions", onMore)
    }
    Column(Modifier.widthIn(max = ACTIONS_WIDTH).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.nextEpisode?.let { ep ->
            ActionRow {
                PlayButton(state, anime, ep, vm, Modifier.weight(1f))
                if (!tight) forPlaying()
            }
        }
        ActionRow {
            ListButton(state, vm, Modifier.weight(1f))
            if (!tight) forTheShow()
        }
        if (tight) ActionRow {
            forPlaying()
            forTheShow()
        }
    }
}

@Composable
private fun ActionRow(content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Tap: the best stream starts at once. Hold (or the button beside it): pick the source. */
@Composable
private fun PlayButton(state: DetailsState, anime: Anime, ep: Int, vm: DetailsViewModel, modifier: Modifier = Modifier) {
    val resume = state.progress[ep]?.takeIf { !it.watched && it.positionMs > 0 }
    Surface(
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.heightIn(min = ACTION_HEIGHT).clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = { vm.playEpisode(ep) }, onLongClick = { vm.openStreams(ep) }),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.PlayArrow, null)
            Column(Modifier.padding(start = 8.dp)) {
                Text(
                    (if (resume != null) "Resume" else "Play") + if (anime.isMovie) "" else " episode $ep",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                timeLeftLabel(resume)?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            }
        }
    }
}

/** The show's place in the library and its score; tap to change either. */
@Composable
private fun ListButton(state: DetailsState, vm: DetailsViewModel, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    var scoring by remember { mutableStateOf(false) }
    if (scoring) {
        ScoreDialog(state.entry?.rating, onPick = { vm.setScore(it) }, onDismiss = { scoring = false })
    }
    FilledTonalButton(
        onClick = { menu = true },
        modifier = modifier.heightIn(min = ACTION_HEIGHT),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(if (state.entry != null) Icons.Filled.Bookmark else Icons.Outlined.BookmarkAdd, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            state.entry?.let { e -> e.status.label + (e.rating?.let { " · ★ ${formatTenths(it)}" } ?: "") } ?: "Add to library",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    // What the menu shows is frozen while it's open, so it doesn't change as it slides away after a choice.
    val menuEntry = remember { arrayOfNulls<LibraryEntry>(1) }
    var removing by remember { mutableStateOf(false) }
    if (removing) {
        val title = state.anime?.title?.preferred(state.titleLanguage).orEmpty()
        val linked by hiltViewModel<ShowActionsViewModel>().state.collectAsStateWithLifecycle()
        RemoveShowsDialog(1, title, onAniList = linked.linked, onDismiss = { removing = false }, onConfirm = vm::removeFromList)
    }
    if (menu) menuEntry[0] = state.entry
    MenuSheet(expanded = menu, onDismissRequest = { menu = false }, title = if (menuEntry[0] == null) "Add to library" else "In your library") {
        ListStatus.entries.forEach { status ->
            MenuItem(
                text = { Text(status.label) },
                onClick = {
                    menu = false
                    vm.setStatus(status)
                },
                leadingIcon = { Icon(status.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                trailingIcon = { if (menuEntry[0]?.status == status) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
            )
        }
        if (menuEntry[0] != null) {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            MenuItem(
                text = { Text(menuEntry[0]?.rating?.let { "Your score: ${formatTenths(it)} / 10" } ?: "Rate it") },
                onClick = {
                    menu = false
                    scoring = true
                },
                leadingIcon = { Icon(Icons.Outlined.StarOutline, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
            MenuItem(text = { Text("Remove from library") }, onClick = {
                menu = false
                removing = true
            }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
        }
    }
}

@Composable
private fun Description(html: String?) {
    val text = remember(html) { stripHtml(html) }
    if (text.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Only a text that's cut off has more to show.
    var cut by remember(text) { mutableStateOf(false) }
    Column(
        Modifier.widthIn(max = TEXT_WIDTH).clickable(enabled = cut || expanded) { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            // Its few lines while closed go to words, not to the gaps between paragraphs.
            if (expanded) text else text.replace(PARAGRAPHS, " "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
        )
        if (cut || expanded) {
            Text(
                if (expanded) "Read less" else "Read more",
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private val PARAGRAPHS = Regex("\\s*\n\\s*")

/** Longer lines than this are hard to read (a tablet). */
private val TEXT_WIDTH = 720.dp

/** Aired within the last week and not watched yet. */
private fun isNew(ep: Episode, watched: Boolean): Boolean {
    if (watched) return false
    val aired = ep.airDate?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return false
    val days = LocalDate.now().toEpochDay() - aired.toEpochDay()
    return days in 0..7
}

@Composable
private fun EpisodeCard(
    ep: Episode,
    title: String,
    minutes: Int?,
    /** Writes the episode's number over a picture that isn't its own. */
    numbered: Boolean,
    progress: EpisodeProgress?,
    /** As it will be after Save ([pending]: changed and not saved yet). */
    watched: Boolean,
    pending: Boolean,
    /** On this device, to play without a connection. */
    downloaded: Boolean,
    fallbackImage: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleWatched: () -> Unit,
    onMarkUpTo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(if (pending) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Choose a source")
            // The tick has its own space around it.
            .padding(start = 16.dp, end = 4.dp, top = LocalUiDims.current.rowPadding, bottom = LocalUiDims.current.rowPadding),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(LocalUiDims.current.episodeThumb).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)) {
            Artwork(ep.thumbnailUrl ?: fallbackImage, Modifier.fillMaxSize().spoiler(!watched && ep.thumbnailUrl != null).alpha(if (watched) 0.55f else 1f))
            if (ep.thumbnailUrl == null && numbered) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                Text("${ep.number}", style = MaterialTheme.typography.headlineMedium, color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            // Watched episodes are dimmed and ticked at the end of the row.
            if (isNew(ep, watched)) Pill("New", Modifier.align(Alignment.TopStart).padding(6.dp))
            if (progress != null && !progress.watched && progress.positionMs > 0) {
                WatchProgress(progress.fraction, Modifier.align(Alignment.BottomCenter))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (watched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            // Once started, what's left says more than the whole length, and both don't fit on a line.
            listOfNotNull(ep.airDate?.let { LocalFormats.current.apiDate(it) }, timeLeftLabel(progress?.takeIf { !it.watched }) ?: minutes?.let { "$it min" })
                .joinToString(" · ").takeIf { it.isNotEmpty() || downloaded }?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (downloaded) {
                            Icon(Icons.Filled.DownloadDone, "Downloaded", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        QuietText(it)
                    }
                }
            ep.overview?.takeIf { it.isNotBlank() }?.let {
                QuietText(it, Modifier.padding(top = 4.dp).spoiler(!watched, radius = 5.dp), maxLines = 2)
            }
        }
        // Tap: stage this episode; hold: every episode up to here.
        Box(
            Modifier.align(Alignment.CenterVertically).size(48.dp).clip(CircleShape).combinedClickable(
                onClick = onToggleWatched,
                onLongClick = onMarkUpTo,
                onClickLabel = if (watched) "Mark unwatched" else "Mark watched",
                onLongClickLabel = "Mark watched up to here",
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                contentDescription = if (watched) "Mark unwatched" else "Mark watched",
                tint = if (watched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** The next episode that hasn't aired yet. */
@Composable
private fun UpcomingEpisodeRow(episode: Int, airingAtEpochSec: Long) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = LocalUiDims.current.rowPadding),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.width(LocalUiDims.current.episodeThumb).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Episode $episode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            QuietText("Airs ${LocalFormats.current.airing(airingAtEpochSec)}")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamsSheet(
    /** Null when closed (it then slides away showing the last list). */
    current: StreamSheet?,
    title: (episode: Int) -> String,
    network: NetworkOutlook,
    /** The episode's length, which turns a file's size into the bitrate it needs. */
    durationSec: Int?,
    onDismiss: () -> Unit,
    onPlay: (Stream) -> Unit,
    onExternal: (Stream) -> Unit,
    onAddSources: () -> Unit,
    onRetry: () -> Unit,
) {
    io.github.cyberowl7.nagare.ui.components.SlideSheet(current != null, onDismiss = onDismiss) {
        val sheet = io.github.cyberowl7.nagare.ui.components.rememberLast(current) ?: return@SlideSheet
        // Many streams: by quality, best first. The choice holds for this list only.
        val qualities = remember(sheet.streams) {
            if (sheet.streams.size < FILTER_FROM) emptyList() else sheet.streams.map { it.quality }.distinct().sortedByDescending { it.height }
        }
        var quality by remember(sheet.episode) { mutableStateOf<Quality?>(null) }
        val only = quality?.takeIf { it in qualities }
        Column(Modifier.fillMaxWidth().height(560.dp)) {
            Text(
                title(sheet.episode),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            )
            when {
                sheet.loading -> LoadingBox()
                sheet.noAddons -> MessageBox(
                    "Nagare comes without streams, so this can't play yet. Find a compatible Stremio addon and add its link to start watching.",
                    actionLabel = "Add source",
                    onAction = onAddSources,
                    icon = Icons.Filled.Layers,
                    title = "No stream sources yet",
                )
                sheet.error != null -> LoadError(sheet.error, onRetry)
                sheet.streams.isEmpty() -> MessageBox(
                    sheet.failures.joinToString("\n") { "${it.addonName}: ${it.message}" }.ifEmpty { "Your sources have nothing for this one yet." },
                    actionLabel = "Retry",
                    onAction = onRetry,
                    icon = Icons.Filled.SearchOff,
                    title = "No streams found",
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (sheet.failures.isNotEmpty()) {
                        item {
                            Text(
                                sheet.failures.joinToString(" · ") { "${it.addonName}: ${it.message}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (qualities.size > 1) {
                        item(key = "qualities") {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item { FilterChip(selected = only == null, onClick = { quality = null }, label = { Text("All ${sheet.streams.size}") }) }
                                items(qualities) { q ->
                                    FilterChip(selected = only == q, onClick = { quality = if (only == q) null else q }, label = { Text(q.label) })
                                }
                            }
                        }
                    }
                    items(if (only == null) sheet.streams else sheet.streams.filter { it.quality == only }, key = { it.key }) { stream ->
                        StreamRow(
                            stream,
                            lastUsed = stream.key == sheet.lastStreamKey,
                            outlook = remember(stream, network, durationSec) { network.of(stream, durationSec) },
                            onClick = { onPlay(stream) },
                            onExternal = { onExternal(stream) },
                        )
                    }
                }
            }
        }
    }
}

/** Fewer streams than this are quicker to look through than to filter. */
private const val FILTER_FROM = 8

@Composable
private fun StreamRow(stream: Stream, lastUsed: Boolean, outlook: StreamOutlook?, onClick: () -> Unit, onExternal: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Surface(
            color = if (stream.quality.height >= Quality.P1080.height) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.width(56.dp),
        ) {
            Text(stream.quality.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp), textAlign = TextAlign.Center)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                stream.label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val info = listOfNotNull(
                stream.seeders?.let { if (it == 1) "1 seeder" else "$it seeders" },
                stream.sizeBytes?.let { formatBytes(it) },
                stream.releaseGroup,
                stream.provider,
                stream.addonName,
            ).joinToString(" · ")
            Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                outlook?.takeIf { it.verdict != StreamOutlook.Verdict.UNKNOWN }?.let { OutlookBadge(it) }
                if (lastUsed) Badge("Last used", MaterialTheme.colorScheme.primaryContainer)
                if (stream.source is StreamSource.Http) Badge("Direct")
                stream.tags.forEach { Badge(it.label) }
            }
        }
        // No hold-for-name hint: one per stream in a long list costs more than it tells.
        IconButton(onClick = onExternal, modifier = Modifier.offset(x = 8.dp).size(40.dp)) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in another player")
        }
    }
}

/** How a torrent should play on the network in use: "Smooth · ~12 MB/s", "May buffer", "Too slow". */
@Composable
private fun OutlookBadge(outlook: StreamOutlook) {
    val color = when (outlook.verdict) {
        StreamOutlook.Verdict.SMOOTH, StreamOutlook.Verdict.GOOD -> MaterialTheme.colorScheme.tertiaryContainer
        StreamOutlook.Verdict.MAY_BUFFER -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val rate = outlook.expectedBytesPerSec?.takeIf { it > 0 }?.let { " · ~${formatRate(it)}" }.orEmpty()
    Badge(outlook.verdict.label + rate, color)
}

/** The marks waiting for Save, with the switch for AniList (when linked). */
@Composable
private fun SaveMarksCard(
    staged: Map<Int, Boolean>,
    onSave: (Boolean) -> Unit,
    onCancel: () -> Unit,
    actions: ShowActionsViewModel = hiltViewModel(),
) {
    val linked by actions.state.collectAsStateWithLifecycle()
    var sync by remember { mutableStateOf(true) }
    val watched = staged.count { it.value }
    val unwatched = staged.size - watched
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                listOfNotNull(
                    watched.takeIf { it > 0 }?.let { "Mark ${episodeCount(it)} watched" },
                    unwatched.takeIf { it > 0 }?.let { "${if (watched > 0) "mark" else "Mark"} ${episodeCount(it)} unwatched" },
                ).joinToString(", "),
                style = MaterialTheme.typography.titleSmall,
            )
            if (linked.linked) SyncSwitch(sync, { sync = it })
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = { onSave(sync) }, modifier = Modifier.padding(start = 8.dp)) { Text("Save") }
            }
        }
    }
}
