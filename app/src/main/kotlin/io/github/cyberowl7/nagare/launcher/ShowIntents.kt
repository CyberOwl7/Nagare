package io.github.cyberowl7.nagare.launcher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.cyberowl7.nagare.MainActivity
import java.util.UUID

/**
 * Intents that open a show's page, and maybe start an episode, from Nagare's own widgets, launcher shortcuts and
 * notifications.
 *
 * Each carries a data URI naming where it comes from and the show ([from]/[animeId]/episode): PendingIntents differ
 * only by action, data and request code, not extras, so two widgets' rows for different shows could otherwise be one
 * PendingIntent, and a tap opened the other show. Starting an episode also needs this install's token: MainActivity
 * is exported, and another app mustn't start playback (a torrent) through it.
 */
object ShowIntents {
    const val SCHEME = "nagare-app"
    const val FROM_CONTINUE = "continue"
    const val FROM_TODAY = "today"
    const val FROM_RELEASE = "release"
    const val FROM_DOWNLOAD = "download"

    private const val EXTRA_TOKEN = "io.github.cyberowl7.nagare.LAUNCH_TOKEN"
    private const val PREFS = "launch"
    private const val KEY_TOKEN = "token"

    fun open(context: Context, animeId: Int, episode: Int?, from: String): Intent {
        val data = Uri.Builder().scheme(SCHEME).authority(from).appendPath(animeId.toString())
            .apply { episode?.let { appendPath(it.toString()) } }
            .build()
        return Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(data)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_ANIME, animeId)
            .apply {
                if (episode != null) {
                    putExtra(MainActivity.EXTRA_PLAY_EPISODE, episode)
                    putExtra(EXTRA_TOKEN, token(context))
                }
            }
    }

    /** [open] as an immutable PendingIntent, for widgets, shortcuts and notifications. */
    fun pending(context: Context, animeId: Int, episode: Int?, from: String, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode, open(context, animeId, episode, from),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Whether [intent] was made by [open] in this install, so its episode may start playing. */
    fun mayPlay(context: Context, intent: Intent): Boolean = intent.getStringExtra(EXTRA_TOKEN) == token(context)

    @Volatile private var cachedToken: String? = null

    @Synchronized
    private fun token(context: Context): String {
        cachedToken?.let { return it }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_TOKEN, null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_TOKEN, it).apply() }
        cachedToken = token
        return token
    }
}
