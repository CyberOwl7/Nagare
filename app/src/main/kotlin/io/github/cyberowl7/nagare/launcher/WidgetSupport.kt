package io.github.cyberowl7.nagare.launcher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.cyberowl7.nagare.MainActivity
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A widget's entries, kept in preferences, since widgets redraw while the app isn't running. */
internal class WidgetStore<T>(private val prefsName: String, entry: KSerializer<T>) {
    private val serializer = ListSerializer(entry)

    fun read(context: Context): List<T> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    fun write(context: Context, entries: List<T>) {
        prefs(context).edit().putString(KEY, json.encodeToString(serializer, entries)).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private companion object {
        const val KEY = "entries"
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Redraws every placed widget of [provider] with [views]; does nothing (and builds nothing) when none is placed. */
internal fun redrawWidgets(context: Context, provider: Class<out AppWidgetProvider>, views: () -> RemoteViews) {
    val manager = AppWidgetManager.getInstance(context) ?: return
    val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, provider)) }.getOrNull()
    if (ids == null || ids.isEmpty()) return
    manager.updateAppWidget(ids, views())
}

/** Opens the app as the launcher does: for a widget's header and empty state. */
internal fun openAppPendingIntent(context: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
    context, requestCode, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
