package io.github.cyberowl7.nagare.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.ListStatus

/**
 * The bar on top of a screen opened from another: the way back, [title] on one line (smaller where large text wouldn't
 * fit) and [actions].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenBar(title: String, onBack: () -> Unit, backIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack, backLabel: String = "Back", actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Text(
                title,
                Modifier.padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
            )
        },
        navigationIcon = { HintIconButton(backIcon, backLabel, onBack) },
        actions = actions,
    )
}

/** Small, quiet text: what's under a title in a list, and what explains a setting. */
@Composable
fun QuietText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/**
 * What a page or list says when there's nothing in it: [message], under an [icon] and a [title] where it's the whole
 * page, and what to do about it ([actionLabel]).
 */
@Composable
fun MessageBox(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector? = null,
    title: String? = null,
    /** More to do or see, under the button. */
    more: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Surface(color = colors.surfaceContainerHigh, contentColor = colors.primary, shape = CircleShape, modifier = Modifier.padding(bottom = 16.dp)) {
                Icon(icon, null, Modifier.padding(18.dp).size(28.dp))
            }
        }
        if (title != null) {
            Text(title, Modifier.padding(bottom = 4.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            message,
            Modifier.widthIn(max = MESSAGE_WIDTH),
            textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant,
            style = if (title != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        )
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = 20.dp)) { Text(actionLabel) }
        }
        more()
    }
}

/** [MessageBox] for something that didn't load: why, and a button to try again. */
@Composable
fun LoadError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    MessageBox(message, modifier, "Retry", onRetry, icon = Icons.Filled.CloudOff, title = "Couldn't load this")
}

/** Longer lines than this are hard to read (a tablet). */
private val MESSAGE_WIDTH = 420.dp

/** A small rounded label, e.g. "1080p" or "HEVC". */
@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(color = color, shape = RoundedCornerShape(4.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
fun InfoCard(title: String, body: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            QuietText(body, Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = onAction) { Text(action) }
            }
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 && bytes % (1L shl 30) == 0L -> "${bytes shr 30} GB"
    bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

fun formatRate(bytesPerSec: Long): String = formatBytes(bytesPerSec) + "/s"

/** AniList descriptions contain light HTML (<br>, <i>); show them as plain text, without the "(Source: ...)" they end in. */
fun stripHtml(html: String?): String =
    html.orEmpty()
        .replace(lineBreakTag, "\n")
        .replace(anyTag, "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace(sourceNote, "")
        .replace(blankLines, "\n\n")
        .trim()

private val lineBreakTag = Regex("(?i)<br\\s*/?>")
private val anyTag = Regex("<[^>]+>")
private val sourceNote = Regex("(?i)[(\\[]\\s*Source:[^)\\]]*[)\\]]")
private val blankLines = Regex("\n{3,}")

/** How a [ListStatus] is named in the UI. */
val ListStatus.label: String
    get() = when (this) {
        ListStatus.CURRENT -> "Watching"
        ListStatus.PLANNING -> "Planning"
        ListStatus.COMPLETED -> "Completed"
        ListStatus.PAUSED -> "Paused"
        ListStatus.DROPPED -> "Dropped"
        ListStatus.REPEATING -> "Rewatching"
    }

/** The icon that goes with a [ListStatus]'s name in a menu. */
val ListStatus.icon: ImageVector
    get() = when (this) {
        ListStatus.CURRENT -> Icons.Outlined.PlayCircle
        ListStatus.PLANNING -> Icons.Outlined.WatchLater
        ListStatus.COMPLETED -> Icons.Outlined.CheckCircle
        ListStatus.PAUSED -> Icons.Outlined.PauseCircle
        ListStatus.DROPPED -> Icons.Outlined.Cancel
        ListStatus.REPEATING -> Icons.Outlined.Replay
    }

/** How a kind of show is named in the UI. */
val AnimeFormat.label: String
    get() = when (this) {
        AnimeFormat.TV, AnimeFormat.TV_SHORT -> "TV"
        AnimeFormat.MOVIE -> "Movie"
        AnimeFormat.SPECIAL -> "Special"
        AnimeFormat.OVA -> "OVA"
        AnimeFormat.ONA -> "ONA"
        AnimeFormat.MUSIC -> "Music"
        AnimeFormat.UNKNOWN -> "Other"
    }

/** AniList's average as it's shown everywhere: out of 10, as in "★ 8.6"; null while there's none. */
val Anime.starScore: String?
    get() = averageScore?.let { "★ ${it / 10}.${it % 10}" }

/** "2024 · TV · ★ 8.6" */
fun metaLine(anime: Anime): String = listOfNotNull(
    anime.seasonYear?.toString(),
    anime.format.takeIf { it != AnimeFormat.UNKNOWN }?.label,
    anime.starScore,
).joinToString(" · ")
