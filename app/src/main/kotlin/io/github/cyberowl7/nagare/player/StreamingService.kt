package io.github.cyberowl7.nagare.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleService
import dagger.hilt.android.AndroidEntryPoint
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service that keeps the torrent session alive while streaming, including while another app (an
 * external player) is in front. Its notification has a Stop action; while the in-app player shows its media
 * notification, that one takes this one's place (they share an ID).
 */
@AndroidEntryPoint
class StreamingService : LifecycleService() {
    @Inject lateinit var coordinator: PlaybackCoordinator

    // Not the service's lifecycleScope: switching torrents can stop and restart the service, which mustn't cancel the
    // open or the stop that's running.
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
        // Every start, a stop included: Android kills an app whose startForegroundService() isn't followed by this.
        startInForeground(title)
        val stopNow = synchronized(lock) {
            // Only starts made through requestStart were counted; the notification's Stop action wasn't.
            if (intent?.getBooleanExtra(EXTRA_COUNTED, false) == true) pendingStarts = (pendingStarts - 1).coerceAtLeast(0)
            // An external open takes the service over: a stop for the stream before it mustn't cancel it.
            if (pendingStarts == 0 && intent?.action == ACTION_EXTERNAL) stopWanted = false
            (stopWanted && pendingStarts == 0).also { if (it) stopWanted = false }
        }
        if (stopNow) {
            // A stop asked for while this start was on its way.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                val app = applicationContext
                appScope.launch {
                    coordinator.stopAll()
                    stop(app)
                }
            }
            ACTION_EXTERNAL -> {
                val request = PlaybackRequest.decode(intent.getStringExtra(EXTRA_REQUEST)!!)
                val app = applicationContext
                appScope.launch(Dispatchers.Main) { openExternally(app, request) }
            }
        }
        return START_NOT_STICKY
    }


    private suspend fun openExternally(app: Context, request: PlaybackRequest) {
        try {
            val prepared = coordinator.prepare(request, PlaybackCoordinator.EXTERNAL)
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(prepared.url.toUri(), "video/*")
                .putExtra("title", request.title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(Intent.createChooser(view, request.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (!prepared.isTorrent) stop(app)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(app, e.message ?: "Couldn't open stream", Toast.LENGTH_LONG).show()
            stop(app)
        }
    }

    private fun startInForeground(title: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.streaming_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, StreamingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        // The in-app player's media notification, when it shows, stands for this one too (same ID): keep it as it
        // is rather than putting the plain "Streaming…" one over it.
        val media = runCatching {
            nm.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID && it.notification.channelId == PlaybackService.CHANNEL }
        }.getOrNull()?.notification
        val notification: Notification = media ?: NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.streaming_notification, title))
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, getString(R.string.stop), stop)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
    }

    companion object {
        private const val CHANNEL = "streaming"
        /** The media notification's ID: one notification while a torrent plays in the app ([PlaybackService]). */
        private const val NOTIFICATION_ID = PlaybackService.NOTIFICATION_ID
        private const val ACTION_KEEP_ALIVE = "keep_alive"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_COUNTED = "counted"
        private const val ACTION_EXTERNAL = "external"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_REQUEST = "request"

        private val lock = Any()

        /**
         * startForegroundService() calls whose onStartCommand hasn't run yet. Stopping the service while one is
         * pending crashes the app ("did not then call startForeground"), even when it's in the foreground already.
         */
        private var pendingStarts = 0

        /** stop() was called while a start was pending: the service stops itself once that start arrives. */
        private var stopWanted = false

        private fun requestStart(context: Context, intent: Intent) = synchronized(lock) {
            // A newer start overrides a stop still waiting for an earlier one, unless it doesn't get through.
            val stopWas = stopWanted
            stopWanted = false
            intent.putExtra(EXTRA_COUNTED, true)
            pendingStarts++
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: RuntimeException) {
                pendingStarts--
                stopWanted = stopWas
                throw e
            }
        }

        fun keepAlive(context: Context, title: String) {
            val intent = Intent(context, StreamingService::class.java).setAction(ACTION_KEEP_ALIVE).putExtra(EXTRA_TITLE, title)
            runCatching { requestStart(context, intent) }
        }

        fun startExternal(context: Context, request: PlaybackRequest) {
            val intent = Intent(context, StreamingService::class.java)
                .setAction(ACTION_EXTERNAL)
                .putExtra(EXTRA_TITLE, request.title)
                .putExtra(EXTRA_REQUEST, request.encode())
            requestStart(context, intent)
        }

        fun stop(context: Context) = synchronized(lock) {
            if (pendingStarts > 0) {
                // A start hasn't reached the service yet; stopping now would crash. The service stops itself once
                // it has (no second start: from the background, Android 12+ may refuse it).
                stopWanted = true
            } else {
                context.stopService(Intent(context, StreamingService::class.java))
            }
            Unit
        }
    }
}
