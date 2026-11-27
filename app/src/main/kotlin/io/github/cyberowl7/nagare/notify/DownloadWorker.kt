package io.github.cyberowl7.nagare.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.cyberowl7.nagare.MainActivity
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.ReleaseAlertSettings
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.torrent.DownloadProgress
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.player.PlaybackRequest
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Downloads a new episode whole in the background, so it plays at once (and offline) later. Runs on unmetered
 * networks, with enough storage and battery, as foreground work with a progress notification. The release watcher
 * queues it once a stream for the episode meets the notification thresholds (Settings → Notifications).
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: TorrentEngine,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val request = inputData.getString(KEY_REQUEST)?.let { runCatching { PlaybackRequest.decode(it) }.getOrNull() } ?: return Result.failure()
        val source = request.source as? StreamSource.Torrent ?: return Result.success()
        val s = settings.current()
        if (!s.alerts.autoDownload) return Result.success()
        val id = notificationId(request)
        // From the background, Android 12+ may refuse the foreground service; the work still runs (WorkManager
        // stops it after 10 minutes) and the next attempt goes on from the pieces already kept.
        runCatching { setForeground(foregroundInfo(id, progressNotification(request, null))) }
            .onFailure { if (it is CancellationException) throw it else Log.i(TAG, "Downloading without a foreground service", it) }
        return try {
            withContext(Dispatchers.IO) { engine.start(s.torrent) }
            var lastShown = 0L
            var shownPaused: Boolean? = null
            val done = engine.download(source, request.episode, request.title) { p ->
                val now = System.currentTimeMillis()
                // Pausing for a stream (and resuming) shows at once; progress at most every 2 s.
                if (p.paused == shownPaused && now - lastShown < 2_000) return@download
                lastShown = now
                shownPaused = p.paused
                setProgressAsync(workDataOf(KEY_PROGRESS to p.fraction))
                notify(id, progressNotification(request, p))
            }
            if (done) {
                library.rememberStream(request.anilistId, request.episode, request.streamKey)
                notifyDone(request)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Download of ${request.title} failed", e)
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } finally {
            NotificationManagerCompat.from(applicationContext).cancel(id)
        }
    }

    private fun foregroundInfo(id: Int, notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }

    private fun progressNotification(request: PlaybackRequest, p: DownloadProgress?): Notification {
        ensureChannel(applicationContext)
        val text = p?.let {
            "${formatBytes(it.doneBytes)} of ${formatBytes(it.totalBytes)}" + when {
                it.paused -> " · paused while you watch"
                it.downloadRate > 0 -> " · ${formatRate(it.downloadRate)}"
                else -> " · waiting"
            }
        } ?: "Starting…"
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Downloading ${request.title}")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(1000, ((p?.fraction ?: 0f) * 1000).toInt(), p == null)
            .addAction(0, applicationContext.getString(R.string.cancel), WorkManager.getInstance(applicationContext).createCancelPendingIntent(getId()))
            .build()
    }

    private fun notify(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching { NotificationManagerCompat.from(applicationContext).notify(id, notification) }
    }

    private fun notifyDone(request: PlaybackRequest) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(applicationContext)
        val open = PendingIntent.getActivity(
            applicationContext,
            doneTag(request).hashCode(),
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_ANIME, request.anilistId)
                .putExtra(MainActivity.EXTRA_PLAY_EPISODE, request.episode),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${request.title} is downloaded")
            .setContentText("Ready to play, no waiting")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(doneTag(request), DONE_ID, n) }
    }

    companion object {
        private const val TAG = "NagareDownload"
        private const val CHANNEL = "downloads"
        private const val KEY_REQUEST = "request"
        const val KEY_PROGRESS = "progress"
        private const val MAX_ATTEMPTS = 4
        private const val DONE_ID = 1

        /**
         * The progress notification's id, one per episode. Negative: release alerts use positive ids, and the
         * streaming service 1. Distinct for AniList ids below 214,748 and episodes below 10,000.
         */
        internal fun notificationId(r: PlaybackRequest): Int = -1 - ((r.anilistId.toLong() * 10_000 + r.episode) % Int.MAX_VALUE).toInt()

        /** "Downloaded" notifications are told apart by tag, which is exact. */
        internal fun doneTag(r: PlaybackRequest) = "download-done:${r.anilistId}:${r.episode}"

        fun ensureChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.downloads_channel_description)
                },
            )
        }

        /** Queues the download of [alert]'s episode (torrents only); a download already queued for it stays. */
        fun enqueue(context: Context, alert: ReleaseAlert.Streamable, title: String, settings: ReleaseAlertSettings) {
            if (alert.stream.source !is StreamSource.Torrent) return
            val request = PlaybackRequest.from(alert.anime.id, alert.episode, PlaybackRequest.title(title, alert.episode, alert.anime.isMovie), alert.stream)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true)
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(settings.downloadWhileChargingOnly)
                .build()
            val work = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_REQUEST to request.encode()))
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .addTag(TAG_ALL)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("download-${alert.anime.id}-${alert.episode}", ExistingWorkPolicy.KEEP, work)
        }

        /** Every queued or running episode download. */
        const val TAG_ALL = "episode-download"

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG_ALL)
        }
    }
}
