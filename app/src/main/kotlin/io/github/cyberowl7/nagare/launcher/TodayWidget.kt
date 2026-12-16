package io.github.cyberowl7.nagare.launcher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.cyberowl7.nagare.MainActivity
import io.github.cyberowl7.nagare.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/** One airing of a library show, as the Airing today widget shows it. */
@Serializable
data class TodayEntry(val animeId: Int, val title: String, val episode: Int, val atEpochSec: Long) {
    companion object {
        /** How many rows the widget has. */
        const val MAX = 6

        /**
         * [day]'s airings among [entries], by time, without repeats, at most [MAX]: the next ones first when there are
         * more, so the list keeps up as the day goes on (aired ones fill what room is left, latest first).
         */
        fun forDay(entries: List<TodayEntry>, day: LocalDate, nowSec: Long, zone: ZoneId = ZoneId.systemDefault()): List<TodayEntry> {
            val today = entries.filter { Instant.ofEpochSecond(it.atEpochSec).atZone(zone).toLocalDate() == day }
                .distinctBy { it.animeId to it.episode }
                .sortedBy { it.atEpochSec }
            if (today.size <= MAX) return today
            val (aired, coming) = today.partition { it.atEpochSec <= nowSec }
            val shownComing = coming.take(MAX)
            return (aired.takeLast(MAX - shownComing.size) + shownComing)
        }
    }
}

/** What the widget draws from: kept in preferences, since it redraws without the app running. */
internal object TodayStore {
    private const val PREFS = "today_widget"
    private const val KEY = "entries"
    private val json = Json { ignoreUnknownKeys = true }

    fun read(context: Context): List<TodayEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(TodayEntry.serializer()), raw) }.getOrDefault(emptyList())
    }

    fun write(context: Context, entries: List<TodayEntry>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.encodeToString(ListSerializer(TodayEntry.serializer()), entries)).apply()
    }
}

/**
 * Home-screen widget: today's episodes of library shows, by time, the aired ones marked. Drawn from what
 * [ContinueRefreshWorker] stored (today's and the next days' airings), and redrawn every half hour, so the day and the
 * marks move on without the app.
 */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    override fun onEnabled(context: Context) {
        ContinueRefreshWorker.runNow(context)
    }

    companion object {
        private val ROWS = listOf(
            Triple(R.id.today_row_1, R.id.today_time_1, R.id.today_title_1) to R.id.today_detail_1,
            Triple(R.id.today_row_2, R.id.today_time_2, R.id.today_title_2) to R.id.today_detail_2,
            Triple(R.id.today_row_3, R.id.today_time_3, R.id.today_title_3) to R.id.today_detail_3,
            Triple(R.id.today_row_4, R.id.today_time_4, R.id.today_title_4) to R.id.today_detail_4,
            Triple(R.id.today_row_5, R.id.today_time_5, R.id.today_title_5) to R.id.today_detail_5,
            Triple(R.id.today_row_6, R.id.today_time_6, R.id.today_title_6) to R.id.today_detail_6,
        )

        /** Stores [entries] and redraws every placed widget. */
        fun update(context: Context, entries: List<TodayEntry>) {
            TodayStore.write(context, entries)
            refresh(context)
        }

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return
            manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val now = System.currentTimeMillis() / 1000
            val entries = TodayEntry.forDay(TodayStore.read(context), LocalDate.now(), now)
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            val openApp = PendingIntent.getActivity(
                context, 1, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.today_header, openApp)
            views.setOnClickPendingIntent(R.id.today_empty, openApp)
            views.setViewVisibility(R.id.today_empty, if (entries.isEmpty()) View.VISIBLE else View.GONE)
            val timeFormat = android.text.format.DateFormat.getTimeFormat(context)
            ROWS.forEachIndexed { i, (ids, detail) ->
                val (row, time, title) = ids
                val e = entries.getOrNull(i)
                if (e == null) {
                    views.setViewVisibility(row, View.GONE)
                    return@forEachIndexed
                }
                val aired = e.atEpochSec <= now
                views.setViewVisibility(row, View.VISIBLE)
                views.setTextViewText(time, timeFormat.format(Date(e.atEpochSec * 1000)))
                views.setTextViewText(title, e.title)
                views.setTextViewText(detail, if (aired) "Ep ${e.episode} · out" else "Ep ${e.episode}")
                views.setOnClickPendingIntent(row, openShow(context, e.animeId))
            }
            return views
        }

        /** Opens the show's page. */
        private fun openShow(context: Context, animeId: Int): PendingIntent = PendingIntent.getActivity(
            context,
            // Apart from the Continue widget's (keyed by show id) and the app-opening one.
            100_000 + animeId,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_ANIME, animeId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
