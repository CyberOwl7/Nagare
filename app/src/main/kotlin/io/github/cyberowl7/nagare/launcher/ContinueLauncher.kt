package io.github.cyberowl7.nagare.launcher

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.R
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the launcher's "continue" entries up to date: the app icon's long-press shortcuts and the Continue watching
 * widget. Fed by the app shell while it runs (the same list as the floating Continue bar), and every few hours in the
 * background by [ContinueRefreshWorker].
 */
@Singleton
class ContinueLauncher @Inject constructor(@param:ApplicationContext private val context: Context) {
    private var last: List<ContinueEntry>? = null

    @Synchronized
    fun update(entries: List<ContinueEntry>) {
        if (entries == last) return
        last = entries
        ContinueStore.write(context, entries)
        runCatching { publishShortcuts(entries) }
        ContinueWidget.refresh(context)
    }

    private fun publishShortcuts(entries: List<ContinueEntry>) {
        val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        val shortcuts = entries.mapIndexed { rank, e ->
            ShortcutInfoCompat.Builder(context, "continue-${e.animeId}")
                .setShortLabel(e.title.take(SHORT_LABEL))
                .setLongLabel("${e.title.take(LONG_LABEL - 6)} · E${e.episode}")
                .setIcon(icon)
                .setIntent(e.playIntent(context))
                .setRank(rank)
                .build()
        }
        val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtLeast(1)
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts.take(max))
    }

    private companion object {
        // Launchers cut labels longer than these (Android's guidance: 10 and 25 characters).
        const val SHORT_LABEL = 10
        const val LONG_LABEL = 25
    }
}
