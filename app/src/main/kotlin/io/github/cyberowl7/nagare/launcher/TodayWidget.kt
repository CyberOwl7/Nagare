package io.github.cyberowl7.nagare.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import io.github.cyberowl7.nagare.R
import kotlinx.serialization.Serializable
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
internal val TodayStore = WidgetStore("today_widget", TodayEntry.serializer())

/**
 * Home-screen widget: today's episodes of library shows, by time, the aired ones marked. Drawn from what
 * [ContinueRefreshWorker] stored (today's and the next days' airings), and redrawn every half hour, so the day and the
 * marks move on without the app.
 */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context, TodayStore.read(context))
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    override fun onEnabled(context: Context) {
        ContinueRefreshWorker.runNow(context)
    }

    companion object {
        private class Row(val row: Int, val time: Int, val title: Int, val detail: Int)

        private val ROWS = listOf(
            Row(R.id.today_row_1, R.id.today_time_1, R.id.today_title_1, R.id.today_detail_1),
            Row(R.id.today_row_2, R.id.today_time_2, R.id.today_title_2, R.id.today_detail_2),
            Row(R.id.today_row_3, R.id.today_time_3, R.id.today_title_3, R.id.today_detail_3),
            Row(R.id.today_row_4, R.id.today_time_4, R.id.today_title_4, R.id.today_detail_4),
            Row(R.id.today_row_5, R.id.today_time_5, R.id.today_title_5, R.id.today_detail_5),
            Row(R.id.today_row_6, R.id.today_time_6, R.id.today_title_6, R.id.today_detail_6),
        )

        /** Stores [entries] and redraws every placed widget. */
        fun update(context: Context, entries: List<TodayEntry>) {
            TodayStore.write(context, entries)
            redrawWidgets(context, TodayWidget::class.java) { views(context, entries) }
        }

        fun refresh(context: Context) {
            redrawWidgets(context, TodayWidget::class.java) { views(context, TodayStore.read(context)) }
        }

        private fun views(context: Context, stored: List<TodayEntry>): RemoteViews {
            val now = System.currentTimeMillis() / 1000
            val entries = TodayEntry.forDay(stored, LocalDate.now(), now)
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            val openApp = openAppPendingIntent(context, 1)
            views.setOnClickPendingIntent(R.id.today_header, openApp)
            views.setOnClickPendingIntent(R.id.today_empty, openApp)
            views.setViewVisibility(R.id.today_empty, if (entries.isEmpty()) View.VISIBLE else View.GONE)
            val timeFormat = android.text.format.DateFormat.getTimeFormat(context)
            ROWS.forEachIndexed { i, r ->
                val e = entries.getOrNull(i)
                if (e == null) {
                    views.setViewVisibility(r.row, View.GONE)
                    return@forEachIndexed
                }
                val aired = e.atEpochSec <= now
                views.setViewVisibility(r.row, View.VISIBLE)
                views.setTextViewText(r.time, timeFormat.format(Date(e.atEpochSec * 1000)))
                views.setTextViewText(r.title, e.title)
                views.setTextViewText(r.detail, if (aired) "Ep ${e.episode} · out" else "Ep ${e.episode}")
                // Its own data URI: the Continue widget's rows use the same request codes (show ids).
                views.setOnClickPendingIntent(r.row, ShowIntents.pending(context, e.animeId, null, ShowIntents.FROM_TODAY, requestCode = e.animeId))
            }
            return views
        }
    }
}
