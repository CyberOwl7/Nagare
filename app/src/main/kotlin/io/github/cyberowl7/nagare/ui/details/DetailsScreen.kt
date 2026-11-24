package io.github.cyberowl7.nagare.ui.details

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.player.PlayerActivity
import io.github.cyberowl7.nagare.player.StreamingService
import io.github.cyberowl7.nagare.ui.components.Badge
import io.github.cyberowl7.nagare.ui.components.LoadingBox
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.stripHtml

private val statusLabels = mapOf(
    ListStatus.CURRENT to "Watching",
    ListStatus.PLANNING to "Planning",
    ListStatus.COMPLETED to "Completed",
    ListStatus.PAUSED to "Paused",
    ListStatus.DROPPED to "Dropped",
    ListStatus.REPEATING to "Rewatching",
)

@Composable
fun DetailsScreen(onBack: () -> Unit, onAddSources: () -> Unit, vm: DetailsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        vm.eventFlow.collect { e ->
            when (e) {
                is DetailsEvent.Play -> if (e.external) {
                    StreamingService.startExternal(context, e.request)
                } else {
                    context.startActivity(PlayerActivity.intent(context, e.request))
                }
                is DetailsEvent.Message -> Toast.makeText(context, e.text, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val anime = state.anime
    Box(Modifier.fillMaxSize()) {
        when {
            anime == null && state.loadError != null -> MessageBox(state.loadError!!)
            anime == null -> LoadingBox()
            else -> DetailsContent(state, anime, vm)
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(4.dp).background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(50)),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
    }
    state.sheet?.let { sheet ->
        StreamsSheet(sheet, onDismiss = vm::closeStreams, onPlay = { vm.play(it, external = false) }, onExternal = { vm.play(it, external = true) }, onAddSources = {
            vm.closeStreams()
            onAddSources()
        }, onRetry = { vm.openStreams(sheet.episode) })
    }
}

@Composable
private fun DetailsContent(state: DetailsState, anime: Anime, vm: DetailsViewModel) {
    val episodes = vm.episodeList(state)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Header(anime, state) }
        item { ListControls(state, anime, vm) }
        if (anime.genres.isNotEmpty()) {
            item {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    anime.genres.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                }
            }
        }
        item { Description(anime.description) }
        item {
            Text(
                if (anime.isMovie) "Movie" else "Episodes",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }
        if (episodes.isEmpty()) {
            item {
                Text(
                    if (anime.status.name == "NOT_YET_RELEASED") "Not aired yet" else "No episode information",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(episodes, key = { it.number }) { ep ->
            EpisodeRow(
                ep,
                state.progress[ep.number],
                listWatched = (state.entry?.progress ?: 0) >= ep.number,
                onClick = { vm.openStreams(ep.number) },
                onToggleWatched = { vm.toggleWatched(ep.number) },
            )
        }
    }
}

@Composable
private fun Header(anime: Anime, state: DetailsState) {
    Box(Modifier.fillMaxWidth().height(260.dp)) {
        AsyncImage(
            model = anime.bannerUrl ?: anime.coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background)),
            ),
        )
        Row(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalAlignment = Alignment.Bottom) {
            AsyncImage(
                model = anime.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(100.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)),
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    anime.title.preferred(state.titleLanguage),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    anime.format.name.replace('_', ' '),
                    anime.seasonYear?.let { y -> anime.season?.let { "${it.lowercase().replaceFirstChar(Char::uppercase)} $y" } ?: "$y" },
                    anime.episodes?.let { "$it eps" },
                    anime.averageScore?.let { "★ ${it / 10.0}" },
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                anime.nextAiringEpisode?.let { n ->
                    Text("Episode $n airs soon", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun ListControls(state: DetailsState, anime: Anime, vm: DetailsViewModel) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        state.nextEpisode?.let { ep ->
            val resume = state.progress[ep]?.takeIf { !it.watched && it.positionMs > 0 }
            Button(onClick = { vm.openStreams(ep) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        anime.isMovie -> if (resume != null) "Resume" else "Play"
                        resume != null -> "Resume episode $ep"
                        else -> "Play episode $ep"
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                FilledTonalButton(onClick = { menu = true }) {
                    Text(state.entry?.status?.let { statusLabels[it] } ?: "Add to list")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    statusLabels.forEach { (status, label) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = {
                            menu = false
                            vm.setStatus(status)
                        })
                    }
                    if (state.entry != null) {
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Remove from list") }, onClick = {
                            menu = false
                            vm.removeFromList()
                        })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val progress = state.entry?.progress ?: 0
            IconButton(onClick = { vm.setProgress(progress - 1) }, enabled = progress > 0) { Icon(Icons.Filled.Remove, "Less") }
            Text("$progress / ${anime.episodes ?: "?"}", style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = { vm.setProgress(progress + 1) }) { Icon(Icons.Filled.Add, "More") }
        }
    }
}

@Composable
private fun Description(html: String?) {
    val text = stripHtml(html)
    if (text.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(16.dp).animateContentSize().clickable { expanded = !expanded },
    )
}

@Composable
private fun EpisodeRow(
    ep: Episode,
    progress: EpisodeProgress?,
    listWatched: Boolean,
    onClick: () -> Unit,
    onToggleWatched: () -> Unit,
) {
    val watched = progress?.watched == true || listWatched
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (ep.thumbnailUrl != null) {
                AsyncImage(ep.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text("${ep.number}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.Center))
            }
            if (progress != null && !progress.watched && progress.positionMs > 0) {
                LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter))
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                "${ep.number}. ${ep.title ?: "Episode ${ep.number}"}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (watched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            listOfNotNull(ep.airDate, ep.runtimeMinutes?.let { "$it min" }).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onToggleWatched) {
            Icon(
                if (watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                contentDescription = if (watched) "Mark unwatched" else "Mark watched",
                tint = if (watched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamsSheet(
    sheet: StreamSheet,
    onDismiss: () -> Unit,
    onPlay: (Stream) -> Unit,
    onExternal: (Stream) -> Unit,
    onAddSources: () -> Unit,
    onRetry: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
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
                        StreamRow(stream, lastUsed = stream.key == sheet.lastStreamKey, onClick = { onPlay(stream) }, onExternal = { onExternal(stream) })
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRow(stream: Stream, lastUsed: Boolean, onClick: () -> Unit, onExternal: () -> Unit) {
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
                stream.fileName ?: stream.torrentName ?: stream.title.lineSequence().firstOrNull().orEmpty(),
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
                if (lastUsed) Badge("Last used", MaterialTheme.colorScheme.tertiaryContainer)
                if (stream.source is StreamSource.Http) Badge("Direct", MaterialTheme.colorScheme.primaryContainer)
                stream.tags.forEach { Badge(it.label) }
            }
        }
        IconButton(onClick = onExternal, modifier = Modifier.size(40.dp).offset(x = 8.dp)) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in another player")
        }
    }
}
