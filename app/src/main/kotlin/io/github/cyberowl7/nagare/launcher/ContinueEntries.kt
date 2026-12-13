package io.github.cyberowl7.nagare.launcher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.cyberowl7.nagare.MainActivity
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One show to continue, as the launcher shortcuts and the home-screen widget show it. */
@Serializable
data class ContinueEntry(val animeId: Int, val title: String, val episode: Int, val behind: Int) {
    /** "Episode 5", or "Episode 5 · 3 left" when more are out. */
    val detail: String get() = if (behind > 1) "Episode $episode · $behind left" else "Episode $episode"

    /** Opens the show and starts [episode], as the Continue watching bar's play button does. */
    fun playIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(MainActivity.EXTRA_OPEN_ANIME, animeId)
        .putExtra(MainActivity.EXTRA_PLAY_EPISODE, episode)

    fun playPendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        // One per show, so the widget's rows don't share (and overwrite) one PendingIntent.
        animeId,
        playIntent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /** How many shows the shortcuts and the widget offer. */
        const val MAX = 3

        fun of(shows: List<UnfinishedShow>, lang: TitleLanguage): List<ContinueEntry> = shows.take(MAX).map {
            ContinueEntry(it.anime.id, it.anime.title.preferred(lang), it.nextEpisode, it.behind)
        }
    }
}

/** The latest entries, kept for the widget, which may update while the app isn't running. */
internal object ContinueStore {
    private const val PREFS = "continue_widget"
    private const val KEY = "entries"
    private val json = Json { ignoreUnknownKeys = true }

    fun read(context: Context): List<ContinueEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(ContinueEntry.serializer()), raw) }.getOrDefault(emptyList())
    }

    fun write(context: Context, entries: List<ContinueEntry>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json.encodeToString(ListSerializer(ContinueEntry.serializer()), entries)).apply()
    }
}
