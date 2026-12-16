package io.github.cyberowl7.nagare.ui.details

import io.github.cyberowl7.nagare.ui.components.Hint
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import io.github.cyberowl7.nagare.ui.components.spoiler
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.MenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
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
import io.github.cyberowl7.nagare.ui.components.LoadingBox
import io.github.cyberowl7.nagare.ui.components.LocalUiDims
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.Pill
import io.github.cyberowl7.nagare.ui.components.PosterRail
import io.github.cyberowl7.nagare.ui.components.SectionHeader
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.dismissDrag
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.stripHtml
import io.github.cyberowl7.nagare.ui.components.timeLeftLabel
import java.time.LocalDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(
    onBack: () -> Unit,
    onAddSources: () -> Unit,
    onOpen: (Int) -> Unit,
    onSwitchSeason: (Int) -> Unit,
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
    io.github.cyberowl7.nagare.ui.components.DismissBack(marksDrag, enabled = staged.isNotEmpty())
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            anime == null && state.loadError != null -> MessageBox(state.loadError!!)
            anime == null -> LoadingBox()
            else -> DetailsContent(state, anime, vm, staged, onOpen, onSwitchSeason, onMore = { actionsOpen = true })
        }
        // No back arrow: pull the page down, or use Back.
        androidx.compose.animation.AnimatedVisibility(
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
    io.github.cyberowl7.nagare.ui.components.SlideSheet(actionsOpen && anime != null, onDismiss = { actionsOpen = false }) {
        val shown = io.github.cyberowl7.nagare.ui.components.rememberLast(anime) ?: return@SlideSheet
        io.github.cyberowl7.nagare.ui.select.ShowActionCard(
            listOf(shown),
            onDone = { actionsOpen = false },
            title = shown.title.preferred(state.titleLanguage),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
        )
    }
    run {
        val network by vm.networkOutlook.collectAsStateWithLifecycle()
        StreamsSheet(state.sheet, network, state.anime?.durationMinutes?.times(60), onDismiss = vm::closeStreams, onPlay = { vm.play(it, external = false) }, onExternal = { vm.play(it, external = true) }, onAddSources = {
            vm.closeStreams()
            onAddSources()
        }, onRetry = { state.sheet?.let { vm.openStreams(it.episode) } })
    }
}

@Composable
private fun DetailsContent(
    state: DetailsState,
    anime: Anime,
    vm: DetailsViewModel,
    staged: Map<Int, Boolean>,
    onOpen: (Int) -> Unit,
    onSwitchSeason: (Int) -> Unit,
    onMore: () -> Unit,
) {
    // Remembered: a long show has a thousand episodes, and this recomposes on every state change (the stream sheet).
    val episodes = remember(state.anime, state.episodes) { vm.episodeList(state) }
    val watchedCount = remember(episodes, state.progress, state.entry?.progress) {
        episodes.count { state.isWatched(it.number) }
    }
    val lang = state.titleLanguage
    val chain = state.seasons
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
                    anime.genres.forEach { Pill(it, container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurface) }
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
                                    "${formatLabel(extra)}: ${extra.title.preferred(lang)}",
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
            SectionHeader(
                if (anime.isMovie) "Movie" else "Episodes",
                subtitle = if (anime.isMovie || episodes.isEmpty()) null else "${episodes.size} episodes · $watchedCount watched",
            )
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
        items(episodes, key = { it.number }) { ep ->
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
                    state.progress[ep.number],
                    watched = watched,
                    pending = pending != null,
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
        if (next != null && nextAt != null) {
            item { UpcomingEpisodeRow(next, nextAt) }
        }

        val details = state.details
        val seasonIds = chain?.let { c -> (c.seasons + c.extras).map { it.id }.toSet() } ?: emptySet()
        val related = details?.relations.orEmpty().map { it.anime }.filter { it.id != anime.id && it.id !in seasonIds }.distinctBy { it.id }
        if (related.isNotEmpty()) {
            item { SectionHeader("Related") }
            item { PosterRail(related, lang, { onOpen(it.id) }, subtitle = ::formatLabel) }
        }
        val recs = details?.recommendations.orEmpty().map { it.anime }
        if (recs.isNotEmpty()) {
            item { SectionHeader("More like this") }
            item { PosterRail(recs, lang, { onOpen(it.id) }, subtitle = { a -> a.averageScore?.let { "★ $it" } }) }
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

private fun formatLabel(anime: Anime): String = when (anime.format) {
    AnimeFormat.TV, AnimeFormat.TV_SHORT -> "TV"
    AnimeFormat.MOVIE -> "Movie"
    AnimeFormat.SPECIAL -> "Special"
    AnimeFormat.OVA -> "OVA"
    AnimeFormat.ONA -> "ONA"
    AnimeFormat.MUSIC -> "Music"
    AnimeFormat.UNKNOWN -> "Other"
}

/** Full-bleed backdrop under the status bar, fading into the page, with the poster and title on top. */
@Composable
private fun Hero(anime: Anime, state: DetailsState) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(440.dp)) {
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
                    formatLabel(anime),
                    anime.episodes?.takeIf { !anime.isMovie }?.let { "$it episodes" },
                    anime.durationMinutes?.takeIf { anime.isMovie }?.let { "$it min" },
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    anime.averageScore?.let { score ->
                        Pill("★ ${score / 10.0}", container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    if (anime.status == AiringStatus.RELEASING) {
                        Pill("Airing", container = MaterialTheme.colorScheme.tertiaryContainer, content = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                    state.details?.studios?.firstOrNull()?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Downloads [ep], or every episode left from it, to watch later without waiting (or offline). */
@Composable
private fun DownloadButton(state: DetailsState, anime: Anime, ep: Int, vm: DetailsViewModel) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 8.dp)) {
        Hint("Download") {
            FilledTonalIconButton(
                onClick = { open = true },
                modifier = Modifier.size(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) { Icon(Icons.Filled.Download, contentDescription = "Download") }
        }
        val left = remember(state, ep) { vm.episodesLeft(state, ep) }
        MenuSheet(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(
                text = { Text(if (anime.isMovie) "Download the movie" else "Download episode $ep") },
                onClick = {
                    open = false
                    vm.download(listOf(ep))
                },
            )
            if (left.size > 1) {
                MenuItem(
                    text = { Text("Download the ${left.size} episodes left (${left.first()}–${left.last()})") },
                    onClick = {
                        open = false
                        vm.download(left)
                    },
                )
            }
        }
    }
}

/** Play/resume, and the list entry: status and how many episodes are watched. */
@Composable
private fun Actions(state: DetailsState, anime: Anime, vm: DetailsViewModel, onMore: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var scoring by remember { mutableStateOf(false) }
    if (scoring) {
        ScoreDialog(state.entry?.rating, onPick = { vm.setScore(it) }, onDismiss = { scoring = false })
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        state.nextEpisode?.let { ep ->
            val resume = state.progress[ep]?.takeIf { !it.watched && it.positionMs > 0 }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Tap: the best stream starts at once. Hold (or the button beside it): pick the source.
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).height(52.dp).clip(MaterialTheme.shapes.medium)
                        .combinedClickable(onClick = { vm.playEpisode(ep) }, onLongClick = { vm.openStreams(ep) }),
                ) {
                    Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                anime.isMovie -> if (resume != null) "Resume" else "Play"
                                resume != null -> "Resume episode $ep" + (timeLeftLabel(resume)?.let { " · $it" } ?: "")
                                else -> "Play episode $ep"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                if (state.autoPick) {
                    Hint("Choose a source", Modifier.padding(start = 8.dp)) {
                        FilledTonalIconButton(
                            onClick = { vm.openStreams(ep) },
                            modifier = Modifier.size(52.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) { Icon(Icons.Filled.Layers, contentDescription = "Choose a source") }
                    }
                }
                DownloadButton(state, anime, ep, vm)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                FilledTonalButton(onClick = { menu = true }, shape = MaterialTheme.shapes.medium) {
                    Icon(if (state.entry != null) Icons.Filled.Bookmark else Icons.Outlined.BookmarkAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        state.entry?.let { e -> e.status.label + (e.rating?.let { " · ★ ${formatScore(it)}" } ?: "") } ?: "Add to library",
                    )
                }
                // What the menu shows is frozen while it's open, so it doesn't change as it slides away after a choice.
                val menuEntry = remember { arrayOfNulls<LibraryEntry>(1) }
                if (menu) menuEntry[0] = state.entry
                MenuSheet(expanded = menu, onDismissRequest = { menu = false }) {
                    ListStatus.entries.forEach { status ->
                        MenuItem(
                            text = { Text(status.label) },
                            onClick = {
                                menu = false
                                vm.setStatus(status)
                            },
                            trailingIcon = { if (menuEntry[0]?.status == status) Icon(Icons.Filled.Check, null) },
                        )
                    }
                    if (menuEntry[0] != null) {
                        HorizontalDivider()
                        MenuItem(
                            text = { Text(menuEntry[0]?.rating?.let { "Your score: ${formatScore(it)} / 10" } ?: "Rate it") },
                            onClick = {
                                menu = false
                                scoring = true
                            },
                        )
                        MenuItem(text = { Text("Remove from library") }, onClick = {
                            menu = false
                            vm.removeFromList()
                        })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.entry != null && (anime.status == AiringStatus.RELEASING || anime.status == AiringStatus.NOT_YET_RELEASED)) {
                HintIconButton(
                    if (state.alertsMuted) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
                    if (state.alertsMuted) "New-episode alerts off" else "New-episode alerts on",
                    { vm.toggleAlerts() },
                    tint = if (state.alertsMuted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                )
            }
            if (state.entry != null && !anime.isMovie) {
                val progress = state.entry.progress
                HintIconButton(Icons.Filled.Remove, "One episode less", { vm.setProgress(progress - 1) }, enabled = progress > 0)
                Text("$progress / ${anime.episodes ?: "?"}", style = MaterialTheme.typography.titleSmall)
                HintIconButton(Icons.Filled.Add, "One episode more", { vm.setProgress(progress + 1) })
            }
            // The action card of Discover and Activity, for this show: watch later, remind, ignore, hide...
            HintIconButton(Icons.Filled.MoreVert, "More actions", onMore)
        }
    }
}

@Composable
private fun Description(html: String?) {
    val text = remember(html) { stripHtml(html) }
    if (text.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).animateContentSize().clickable { expanded = !expanded },
    )
}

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
    progress: EpisodeProgress?,
    /** As it will be after Save ([pending]: changed and not saved yet). */
    watched: Boolean,
    pending: Boolean,
    fallbackImage: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleWatched: () -> Unit,
    onMarkUpTo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(if (pending) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Choose a source")
            .padding(horizontal = 16.dp, vertical = LocalUiDims.current.rowPadding),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(LocalUiDims.current.episodeThumb).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)) {
            Artwork(ep.thumbnailUrl ?: fallbackImage, Modifier.fillMaxSize().spoiler(!watched && ep.thumbnailUrl != null).alpha(if (watched) 0.55f else 1f))
            if (ep.thumbnailUrl == null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                Text("${ep.number}", style = MaterialTheme.typography.headlineMedium, color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            when {
                isNew(ep, watched) -> Pill("NEW", Modifier.align(Alignment.TopStart).padding(6.dp))
                watched -> Icon(
                    Icons.Filled.CheckCircle,
                    "Watched",
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp),
                )
            }
            if (progress != null && !progress.watched && progress.positionMs > 0) {
                WatchProgress(progress.fraction, Modifier.align(Alignment.BottomCenter))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                "${ep.number}. ${ep.title ?: "Episode ${ep.number}"}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (watched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            listOfNotNull(ep.airDate?.let { LocalFormats.current.apiDate(it) }, ep.runtimeMinutes?.let { "$it min" }, timeLeftLabel(progress?.takeIf { !it.watched }))
                .joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            ep.overview?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).spoiler(!watched, radius = 5.dp),
                )
            }
        }
        // Tap: stage this episode; hold: every episode up to here.
        Box(
            Modifier.size(48.dp).clip(CircleShape).combinedClickable(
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
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(156.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("$episode. Next episode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Airs ${LocalFormats.current.airing(airingAtEpochSec)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamsSheet(
    /** Null when closed (it then slides away showing the last list). */
    current: StreamSheet?,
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
        Column(Modifier.fillMaxWidth().height(560.dp)) {
            Text("Episode ${sheet.episode}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            when {
                sheet.loading -> LoadingBox()
                sheet.noAddons -> MessageBox("No stream sources yet. Add a Stremio addon to find streams.", actionLabel = "Add source", onAction = onAddSources)
                sheet.error != null -> MessageBox(sheet.error, actionLabel = "Retry", onAction = onRetry)
                sheet.streams.isEmpty() -> MessageBox(
                    "No streams found." + sheet.failures.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "\n\n") { "${it.addonName}: ${it.message}" }.orEmpty(),
                    actionLabel = "Retry",
                    onAction = onRetry,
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
                    items(sheet.streams, key = { it.key }) { stream ->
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

@Composable
private fun StreamRow(stream: Stream, lastUsed: Boolean, outlook: StreamOutlook?, onClick: () -> Unit, onExternal: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Surface(
            color = if (stream.quality.height >= Quality.P1080.height) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.width(56.dp),
        ) {
            Text(stream.quality.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                stream.label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val info = listOfNotNull(
                stream.seeders?.let { "👤 $it" },
                stream.sizeBytes?.let { formatBytes(it) },
                stream.releaseGroup,
                stream.provider,
                stream.addonName,
            ).joinToString(" · ")
            Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                outlook?.takeIf { it.verdict != StreamOutlook.Verdict.UNKNOWN }?.let { OutlookBadge(it) }
                if (lastUsed) Badge("Last used", MaterialTheme.colorScheme.tertiaryContainer)
                if (stream.source is StreamSource.Http) Badge("Direct", MaterialTheme.colorScheme.primaryContainer)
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
        StreamOutlook.Verdict.SMOOTH, StreamOutlook.Verdict.GOOD -> MaterialTheme.colorScheme.primaryContainer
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
    actions: io.github.cyberowl7.nagare.ui.select.ShowActionsViewModel = hiltViewModel(),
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
        modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                listOfNotNull(
                    watched.takeIf { it > 0 }?.let { if (it == 1) "1 episode watched" else "$it episodes watched" },
                    unwatched.takeIf { it > 0 }?.let { if (it == 1) "1 episode unwatched" else "$it episodes unwatched" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
            )
            if (linked.linked) {
                Row(Modifier.fillMaxWidth().clickable { sync = !sync }, verticalAlignment = Alignment.CenterVertically) {
                    Text("Also update AniList", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = sync, onCheckedChange = { sync = it })
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                androidx.compose.material3.TextButton(onClick = onCancel) { Text("Cancel") }
                androidx.compose.material3.Button(onClick = { onSave(sync) }, modifier = Modifier.padding(start = 8.dp)) { Text("Save") }
            }
        }
    }
}
