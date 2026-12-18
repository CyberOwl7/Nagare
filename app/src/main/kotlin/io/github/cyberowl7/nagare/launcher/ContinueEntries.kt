package io.github.cyberowl7.nagare.launcher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import kotlinx.serialization.Serializable

/** One show to continue, as the launcher shortcuts and the home-screen widget show it. */
@Serializable
data class ContinueEntry(val animeId: Int, val title: String, val episode: Int, val behind: Int) {
    /** "Episode 5", or "Episode 5 · 3 left" when more are out. */
    val detail: String get() = if (behind > 1) "Episode $episode · $behind left" else "Episode $episode"

    /** Opens the show and starts [episode], as the Continue watching bar's play button does. */
    fun playIntent(context: Context): Intent = ShowIntents.open(context, animeId, episode, ShowIntents.FROM_CONTINUE)

    fun playPendingIntent(context: Context): PendingIntent =
        ShowIntents.pending(context, animeId, episode, ShowIntents.FROM_CONTINUE, requestCode = animeId)

    companion object {
        /** How many shows the shortcuts and the widget offer. */
        const val MAX = 3

        fun of(shows: List<UnfinishedShow>, lang: TitleLanguage): List<ContinueEntry> = shows.take(MAX).map {
            ContinueEntry(it.anime.id, it.anime.title.preferred(lang), it.nextEpisode, it.behind)
        }
    }
}

/** The latest entries, kept for the widget, which may update while the app isn't running. */
internal val ContinueStore = WidgetStore("continue_widget", ContinueEntry.serializer())
