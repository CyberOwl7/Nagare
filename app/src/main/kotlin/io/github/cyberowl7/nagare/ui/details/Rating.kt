package io.github.cyberowl7.nagare.ui.details

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Shows whose "Rate it?" card was closed without a score: it doesn't come back for them. */
@Singleton
class RatingPrompts @Inject constructor(@param:ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("rating_prompts", Context.MODE_PRIVATE)

    fun dismissed(anilistId: Int): Boolean = anilistId.toString() in prefs.getStringSet(KEY, emptySet()).orEmpty()

    fun dismiss(anilistId: Int) {
        val ids = prefs.getStringSet(KEY, emptySet()).orEmpty() + anilistId.toString()
        // The newest few hundred are plenty; a set can't grow forever.
        prefs.edit().putStringSet(KEY, ids.toList().takeLast(MAX).toSet()).apply()
    }

    private companion object {
        const val KEY = "dismissed"
        const val MAX = 500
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
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        (1..10).forEach { n ->
            IconButton(onClick = { onPick(n) }, modifier = Modifier.size(32.dp)) {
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
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("You finished it. Rate it?", style = MaterialTheme.typography.titleSmall)
            ScoreStars(null, onRate, Modifier.padding(top = 4.dp))
            TextButton(onClick = onDismiss) { Text("Not now") }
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
