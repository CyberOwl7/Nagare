package io.github.cyberowl7.nagare.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.select.LocalAnimeSelection
import io.github.cyberowl7.nagare.ui.select.SelectedMark
import io.github.cyberowl7.nagare.ui.select.selectionStripes
import io.github.cyberowl7.nagare.ui.select.zebraStripes
import kotlin.math.roundToInt

/** AniList's cover colour (e.g. "#e4a15d") as a placeholder while artwork loads. */
fun Anime.placeholderColor(fallback: Color): Color =
    color?.removePrefix("#")?.toLongOrNull(16)?.let { Color(0xFF000000 or it).copy(alpha = 0.35f) } ?: fallback

/** Artwork with a coloured placeholder behind it, so empty space never flashes white. */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, placeholder: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Box(modifier.background(placeholder)) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** A small rounded label on top of artwork or in a row, e.g. "3 new" or "S2". */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50), modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** A thin progress line, for "how far into this episode/show". */
@Composable
fun WatchProgress(fraction: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(3.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = Color.White.copy(alpha = 0.25f),
        strokeCap = StrokeCap.Butt,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** Portrait poster (2:3) for grids and rows, with an optional corner [badge] and [progress] line. */
@Composable
fun PosterCard(
    anime: Anime,
    titleLanguage: TitleLanguage,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    progress: Float? = null,
    subtitleLines: Int = 1,
) {
    // Inside a screen with a selection (LocalAnimeSelection): a long press selects, and while anything is selected a
    // tap selects or unselects instead of opening the show.
    val selection = LocalAnimeSelection.current
    val selected = selection?.contains(anime.id) == true
    Column(
        modifier.clip(MaterialTheme.shapes.medium).combinedClickable(
            onClick = { if (selection?.active == true) selection.toggle(anime) else onClick() },
            onLongClick = selection?.let { { it.toggle(anime) } },
            onLongClickLabel = if (selection != null) "Select" else null,
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(POSTER_ASPECT).clip(MaterialTheme.shapes.medium)
                .zebraStripes(selected, MaterialTheme.colorScheme.primary),
        ) {
            Artwork(anime.coverUrl, Modifier.fillMaxSize(), anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh))
            if (badge != null) Pill(badge, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (progress != null && progress > 0f) WatchProgress(progress, Modifier.align(Alignment.BottomCenter))
            SelectedMark(selected, selection?.active == true, Modifier.align(Alignment.TopEnd))
        }
        Text(
            anime.title.preferred(titleLanguage),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = subtitleLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** A section heading with an optional action ("See all") or something else at its end. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        // As tall with a button as without, so every section starts the same distance below its heading.
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = if (subtitle == null) 4.dp else 8.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) QuietText(subtitle)
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
        trailing()
    }
}

/** A quiet heading inside a list: a day on the timeline, the history and the schedule. */
@Composable
fun ListHeading(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = color,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/**
 * A row of posters: scrolling sideways, or without [scroll] only the ones that fit (with [wrap], as many whole lines
 * as there are), so the row never takes a sideways swipe.
 */
@Composable
fun PosterRail(
    items: List<Anime>,
    titleLanguage: TitleLanguage,
    onClick: (Anime) -> Unit,
    width: Dp = LocalUiDims.current.posterWidth,
    scroll: Boolean = true,
    wrap: Boolean = false,
    subtitle: (Anime) -> String? = { null },
) {
    if (!scroll) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val columns = posterColumns(maxWidth, width)
            EvenGrid(if (wrap) wholeLines(items.size, columns) else items.size.coerceAtMost(columns), columns) { i ->
                PosterCard(items[i], titleLanguage, onClick = { onClick(items[i]) }, subtitle = subtitle(items[i]))
            }
        }
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(POSTER_GAP)) {
        items(items, key = { it.id }) { anime ->
            PosterCard(anime, titleLanguage, onClick = { onClick(anime) }, modifier = Modifier.width(width), subtitle = subtitle(anime))
        }
    }
}

/** How many posters share a line of [available]: the number that brings them closest to [width]. */
internal fun posterColumns(available: Dp, width: Dp): Int = ((available + POSTER_GAP) / (width + POSTER_GAP)).roundToInt().coerceAtLeast(2)

/** [count] cut to whole lines of [columns], so no poster is left on a line of its own; fewer than a line stay. */
internal fun wholeLines(count: Int, columns: Int): Int = if (count <= columns) count else count - count % columns

/**
 * [count] cells in lines of [columns] that share the width evenly, whatever it comes to in pixels. A last line that
 * isn't full keeps the columns of the ones above.
 */
@Composable
fun EvenGrid(count: Int, columns: Int, modifier: Modifier = Modifier, gap: Dp = POSTER_GAP, cell: @Composable (Int) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (line in (0 until count).chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                line.forEach { i -> Box(Modifier.weight(1f)) { cell(i) } }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The grid of posters behind "See all", search and the library; [placeholders] stand at its end while more loads. */
@Composable
fun PosterGrid(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    placeholders: Int = 0,
    content: LazyGridScope.() -> Unit,
) {
    // Only while something is loading: a pulse nobody sees would still ask for every frame.
    val pulse = if (placeholders > 0) rememberPulse() else null
    LazyVerticalGrid(
        columns = GridCells.Adaptive(LocalUiDims.current.gridMin),
        modifier = modifier.fillMaxSize(),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(POSTER_GAP),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        content()
        if (pulse != null) items(placeholders) { PosterPlaceholder(pulse) }
    }
}

/** Pulsing placeholders for a [PosterRail] that's loading, laid out as the posters will be. */
@Composable
fun PlaceholderRail(width: Dp = LocalUiDims.current.posterWidth, scroll: Boolean = true) {
    val pulse = rememberPulse()
    if (scroll) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(POSTER_GAP), userScrollEnabled = false) {
            items(PLACEHOLDERS) { PosterPlaceholder(pulse, Modifier.width(width)) }
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val columns = posterColumns(maxWidth, width)
            EvenGrid(columns, columns) { PosterPlaceholder(pulse) }
        }
    }
}

/** The opacity placeholders share, so they pulse together. Read it while drawing, not in composition. */
@Composable
fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "placeholder").animateFloat(
    initialValue = 0.4f,
    targetValue = 0.9f,
    animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
    label = "alpha",
)

/** Stands in for a [PosterCard]: the poster, its title and the line under it. */
@Composable
fun PosterPlaceholder(pulse: State<Float>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(modifier.graphicsLayer { alpha = pulse.value }) {
        Box(Modifier.fillMaxWidth().aspectRatio(POSTER_ASPECT).background(color, MaterialTheme.shapes.medium))
        Box(Modifier.padding(top = 10.dp).fillMaxWidth(0.85f).height(12.dp).background(color, CircleShape))
        Box(Modifier.padding(top = 8.dp, bottom = 4.dp).fillMaxWidth(0.55f).height(10.dp).background(color, CircleShape))
    }
}

/**
 * A show in a list: its cover, [title] and what's under it ([lines]), after [leading] and before [trailing]. [compact]
 * is for two lists side by side.
 */
@Composable
fun ShowRow(
    anime: Anime?,
    title: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    /** [trailing] is an icon button: its own padding counts, so its icon lines up with the top bar's. */
    endsInButton: Boolean = false,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    lines: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp).padding(
            start = if (compact) 8.dp else 16.dp,
            end = if (endsInButton) 4.dp else if (compact) 8.dp else 16.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        val plain = MaterialTheme.colorScheme.surfaceContainerHigh
        Artwork(
            anime?.coverUrl,
            Modifier.width(if (compact) 32.dp else 42.dp).aspectRatio(POSTER_ASPECT).clip(MaterialTheme.shapes.small).selectionStripes(anime),
            anime?.placeholderColor(plain) ?: plain,
        )
        Column(Modifier.weight(1f).padding(start = if (compact) 8.dp else 14.dp, end = if (compact) 0.dp else 8.dp)) {
            Text(
                title,
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                maxLines = if (LocalUiDims.current.tight) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            lines()
        }
        trailing()
    }
}

/** When something in a list happened, at the end of its [ShowRow]. */
@Composable
fun RowTime(atMs: Long) {
    Text(
        LocalFormats.current.time(atMs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
    )
}

private const val POSTER_ASPECT = 2f / 3f
/** Between posters, in rows and grids. */
val POSTER_GAP = 12.dp
/** Enough to run off the edge of a tablet; a lazy row only makes the ones in view. */
private const val PLACEHOLDERS = 12
