package io.github.cyberowl7.nagare.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.cyberowl7.nagare.R

/**
 * Publishes the in-app player's media session: the media notification, lock screen and Bluetooth controls, and, while
 * the player plays in the background (sound only, or picture-in-picture), the foreground state that keeps Nagare
 * running. The player and its session belong to [PlayerActivity]; this service only shows them ([attach], [detach]).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL)
                .setChannelName(R.string.playback_channel)
                .setNotificationId(NOTIFICATION_ID)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification) },
        )
        instance = this
        current?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    /** Swiped away from recents with nothing playing: nothing to keep. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (current?.player?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "playback"

        /**
         * Shared with [StreamingService], so a torrent playing in the app shows one notification: the media one.
         * Android keeps a notification up while any foreground service still uses its ID, and fills the media
         * notification into the streaming service's slot whenever Media3 posts it.
         */
        const val NOTIFICATION_ID = 2

        private var current: MediaSession? = null
        private var instance: PlaybackService? = null

        /** Shows [session] in the notification (starting the service, from the foreground). */
        fun attach(context: Context, session: MediaSession) {
            if (current === session && instance != null) return
            current = session
            val service = instance
            if (service != null) service.addSession(session)
            else runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
        }

        /** Takes [session] out of the notification and stops the service. */
        fun detach(context: Context, session: MediaSession) {
            if (current !== session) return
            current = null
            instance?.removeSession(session)
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}
