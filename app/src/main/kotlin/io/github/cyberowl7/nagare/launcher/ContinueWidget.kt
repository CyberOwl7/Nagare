package io.github.cyberowl7.nagare.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import io.github.cyberowl7.nagare.R

/**
 * Home-screen widget: up to [ContinueEntry.MAX] shows with episodes left, each a tap away from playing its next
 * episode. Plain RemoteViews, drawn from what [ContinueLauncher] last stored, so it works while the app isn't running.
 */
class ContinueWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context, ContinueStore.read(context))
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    /** The first widget placed: fills it from the library now, not only once the app is next opened. */
    override fun onEnabled(context: Context) {
        ContinueRefreshWorker.runNow(context)
    }

    companion object {
        private val ROWS = listOf(
            Triple(R.id.widget_row_1, R.id.widget_title_1, R.id.widget_detail_1),
            Triple(R.id.widget_row_2, R.id.widget_title_2, R.id.widget_detail_2),
            Triple(R.id.widget_row_3, R.id.widget_title_3, R.id.widget_detail_3),
        )

        /** Redraws every placed widget from the stored entries. */
        fun refresh(context: Context) {
            redrawWidgets(context, ContinueWidget::class.java) { views(context, ContinueStore.read(context)) }
        }

        private fun views(context: Context, entries: List<ContinueEntry>): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_continue)
            val openApp = openAppPendingIntent(context, 0)
            views.setOnClickPendingIntent(R.id.widget_header, openApp)
            views.setOnClickPendingIntent(R.id.widget_empty, openApp)
            views.setViewVisibility(R.id.widget_empty, if (entries.isEmpty()) View.VISIBLE else View.GONE)
            ROWS.forEachIndexed { i, (row, title, detail) ->
                val e = entries.getOrNull(i)
                if (e == null) {
                    views.setViewVisibility(row, View.GONE)
                } else {
                    views.setViewVisibility(row, View.VISIBLE)
                    views.setTextViewText(title, e.title)
                    views.setTextViewText(detail, e.detail)
                    views.setOnClickPendingIntent(row, e.playPendingIntent(context))
                }
            }
            return views
        }
    }
}
