package io.github.cyberowl7.nagare.ui.details

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** Shows whose "Rate it?" card was closed without a score: it doesn't come back for them. */
@Singleton
class RatingPrompts @Inject constructor(@param:ApplicationContext context: Context, backups: AutoBackups) {
    private val file = backups.json("rating-prompts.json", "closed \"Rate it?\" cards", ListSerializer(Int.serializer()))

    /** Where they were kept until 0.7.24. */
    private val prefs by lazy { context.getSharedPreferences("rating_prompts", Context.MODE_PRIVATE) }

    suspend fun dismissed(anilistId: Int): Boolean = withContext(Dispatchers.IO) { synchronized(this@RatingPrompts) { anilistId in read() } }

    suspend fun dismiss(anilistId: Int) = withContext(Dispatchers.IO) {
        synchronized(this@RatingPrompts) {
            val ids = keep(read(), anilistId)
            runCatching { file.write(ids) }
            Unit
        }
    }

    /** Oldest first. Before 0.7.20 the ids were an unordered string set. */
    private fun read(): List<Int> {
        file.read()?.let { return it }
        prefs.getString(KEY_ORDERED, null)?.let { raw -> return raw.split(',').mapNotNull { it.toIntOrNull() } }
        return prefs.getStringSet(KEY_OLD, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }
    }

    companion object {
        private const val KEY_OLD = "dismissed"
        private const val KEY_ORDERED = "dismissed_ordered"
        const val MAX = 500

        /** [ids] with [id] moved to the end (the newest), the oldest dropped past [MAX]. */
        fun keep(ids: List<Int>, id: Int): List<Int> = (ids - id + id).takeLast(MAX)
    }
}

/** "8", "7.5": a score out of 10 as shown. */
internal fun formatScore(score: Double): String {
    val tenths = (score * 10).roundToInt()
    return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
}

/** Ten stars, one point each; the filled ones up to [score]. */
@Composable
fun ScoreStars(score: Double?, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val filled = score?.roundToInt() ?: 0
    // Shared out over the width: ten fixed ones run off a small phone.
    Row(modifier.widthIn(max = 400.dp).fillMaxWidth()) {
        (1..10).forEach { n ->
            IconButton(onClick = { onPick(n) }, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(
                    if (n <= filled) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = "$n out of 10",
                    tint = if (n <= filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

/** On a finished show without a score: rate it in one tap, or not now (for good). */
@Composable
fun RatePromptCard(onRate: (Int) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("You finished it. Rate it?", Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onDismiss) { Text("Not now") }
            }
            ScoreStars(null, onRate)
        }
    }
}

/** The score, changed or cleared; saved to the library and AniList. */
@Composable
fun ScoreDialog(score: Double?, onPick: (Double?) -> Unit, onDismiss: () -> Unit) {
    SlideAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your score") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    score?.let { "${formatScore(it)} out of 10" } ?: "Not rated",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScoreStars(score, { onPick(it.toDouble()) }, Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = if (score != null) ({ TextButton(onClick = { onPick(null) }) { Text("Clear") } }) else null,
    )
}
