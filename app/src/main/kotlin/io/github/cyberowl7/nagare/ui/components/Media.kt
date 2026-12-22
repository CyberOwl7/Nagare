package io.github.cyberowl7.nagare.ui.components

import io.github.cyberowl7.nagare.ui.select.zebraStripes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.TitleLanguage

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
) {
    // Inside a screen with a selection (LocalAnimeSelection): a long press selects, and while anything is selected a
    // tap selects or unselects instead of opening the show.
    val selection = io.github.cyberowl7.nagare.ui.select.LocalAnimeSelection.current
    val selected = selection?.contains(anime.id) == true
    Column(
        modifier.clip(MaterialTheme.shapes.medium).combinedClickable(
            onClick = { if (selection?.active == true) selection.toggle(anime) else onClick() },
            onLongClick = selection?.let { { it.toggle(anime) } },
            onLongClickLabel = if (selection != null) "Select" else null,
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium)
                .zebraStripes(selected, MaterialTheme.colorScheme.primary),
        ) {
            Artwork(anime.coverUrl, Modifier.fillMaxSize(), anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh))
            if (badge != null) Pill(badge, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (progress != null && progress > 0f) WatchProgress(progress, Modifier.align(Alignment.BottomCenter))
            io.github.cyberowl7.nagare.ui.select.SelectedMark(selected, selection?.active == true, Modifier.align(Alignment.TopEnd))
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** A section heading with an optional trailing action ("See all"). */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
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
 * A horizontally scrolling row of posters. Without [scroll], only the posters that fit (or, with [wrap], all of them,
 * wrapping onto more lines), so the row never takes a sideways swipe.
 */
@OptIn(ExperimentalLayoutApi::class)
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
        val gap = 12.dp
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val fits = ((maxWidth + gap) / (width + gap)).toInt().coerceAtLeast(1)
            // Spread what fits over the whole width instead of leaving a gap at the end.
            val each = (maxWidth - gap * (fits - 1)) / fits
            FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                (if (wrap) items else items.take(fits)).forEach { anime ->
                    PosterCard(anime, titleLanguage, onClick = { onClick(anime) }, modifier = Modifier.width(each), subtitle = subtitle(anime))
                }
            }
        }
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.id }) { anime ->
            PosterCard(anime, titleLanguage, onClick = { onClick(anime) }, modifier = Modifier.width(width), subtitle = subtitle(anime))
        }
    }
}

/** Pulsing placeholder blocks shown while a row loads. */
@Composable
fun PlaceholderRail(width: Dp = LocalUiDims.current.posterWidth, count: Int = 4, aspect: Float = 2f / 3f) {
    // Read in the layer, not in composition: the pulse redraws without recomposing every frame.
    val alpha = rememberInfiniteTransition(label = "placeholder").animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "alpha",
    )
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(count) {
            Box(
                Modifier.width(width).aspectRatio(aspect).graphicsLayer { this.alpha = alpha.value }.clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
    }
}
