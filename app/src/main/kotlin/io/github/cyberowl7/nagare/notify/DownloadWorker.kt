package io.github.cyberowl7.nagare.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.ReleaseAlertSettings
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.torrent.DownloadProgress
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.DownloadIndex
import io.github.cyberowl7.nagare.downloads.DownloadTags
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import io.github.cyberowl7.nagare.player.PlaybackRequest
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    private val streams: StreamRepository,
    private val index: DownloadIndex,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val s = settings.current()
        // Background downloads stop with their setting; ones the user asked for on a show page don't.
        if (!manual && !s.alerts.autoDownload) return Result.success()
        val request = inputData.getString(KEY_REQUEST)?.let { runCatching { PlaybackRequest.decode(it) }.getOrNull() }
            ?: manualRequest()
            ?: return if (manual && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        val source = request.source as? StreamSource.Torrent ?: return Result.success()
        // The torrent is busy (streaming, or another of its episodes downloading, as in a season batch): wait here
        // for it a while, before a notification goes up only to go away at once. A retry instead came back after
        // WorkManager's backoff, which doubles from 15 minutes: the episodes of a batch got through hours apart.
        if (!awaitTorrentFree(source)) return Result.retry()
        val id = notificationId(request)
        // From the background, Android 12+ may refuse the foreground service; the work still runs (WorkManager
        // stops it after 10 minutes) and the next attempt goes on from the pieces already kept.
        attempt { setForeground(foregroundInfo(id, progressNotification(request, null))) }
            .onFailure { Log.i(TAG, "Downloading without a foreground service", it) }
        return try {
            withContext(Dispatchers.IO) { engine.start(s.torrent) }
            var lastShown = 0L
            var shownPaused: Boolean? = null
            var size = 0L
            val done = engine.download(source, request.episode, request.title) { p ->
                size = p.totalBytes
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
                source.validHash?.let { hash ->
                    index.record(DownloadedEpisode(hash, request.anilistId, request.episode, request.title, size, System.currentTimeMillis()))
                }
                notifyDone(request)
                Result.success()
            } else {
                // The torrent became busy or a stream took it over: try again later instead of dropping the episode.
                // Not a failure, so not capped by MAX_ATTEMPTS (WorkManager's backoff stops growing at 5 hours).
                Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Download of ${request.title} failed", e)
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } finally {
            NotificationManagerCompat.from(applicationContext).cancel(id)
        }
    }

    /**
     * Waits up to [BUSY_WAIT_MS] (under WorkManager's 10 minutes for work without a foreground service) for [source]'s
     * torrent to be free; true once it is.
     */
    private suspend fun awaitTorrentFree(source: StreamSource.Torrent): Boolean {
        val until = System.currentTimeMillis() + BUSY_WAIT_MS
        while (engine.downloadBusy(source)) {
            if (System.currentTimeMillis() >= until) return false
            delay(BUSY_POLL_MS)
        }
        return true
    }

    /**
     * A download asked for on a show page names only the episode: its stream is picked now, as playing it would
     * (the one used last, else the best), among torrents only. Null when no torrent is found (yet).
     */
    private suspend fun manualRequest(): PlaybackRequest? {
        val anilistId = inputData.getInt(KEY_ANIME, -1).takeIf { it > 0 } ?: return null
        val episode = inputData.getInt(KEY_EPISODE, -1).takeIf { it > 0 } ?: return null
        val title = inputData.getString(KEY_TITLE) ?: return null
        val pick = attempt { streams.autoPick(anilistId, episode) }.getOrNull() ?: return null
        val stream = pick.stream?.takeIf { it.source is StreamSource.Torrent }
            ?: StreamRanker.pickBest(pick.results.streams.filter { it.source is StreamSource.Torrent }, library.lastStreamKey(anilistId, episode))
            ?: return null
        return PlaybackRequest.from(anilistId, episode, title, stream)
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
        postNotification(applicationContext, null, id, notification)
    }

    private fun notifyDone(request: PlaybackRequest) {
        ensureChannel(applicationContext)
        val open = ReleaseNotifier.pending(applicationContext, request.anilistId, request.episode, doneTag(request).hashCode())
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${request.title} is downloaded")
            .setContentText("Ready to play, no waiting")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        postNotification(applicationContext, doneTag(request), DONE_ID, n)
    }

    companion object {
        private const val TAG = "NagareDownload"
        private const val CHANNEL = "downloads"
        private const val KEY_REQUEST = "request"
        private const val KEY_MANUAL = "manual"
        private const val KEY_ANIME = "anime"
        private const val KEY_EPISODE = "episode"
        private const val KEY_TITLE = "title"
        const val KEY_PROGRESS = "progress"
        private const val MAX_ATTEMPTS = 4
        /** How long a download waits for its busy torrent before it retries later, and how often it looks. */
        private const val BUSY_WAIT_MS = 8 * 60_000L
        private const val BUSY_POLL_MS = 5_000L
        /** A manual download's retry delay: grows by this much each time, not doubling (see [awaitTorrentFree]). */
        private const val MANUAL_BACKOFF_MINUTES = 2L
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
                .apply { DownloadTags.of(alert.anime.id, alert.episode, request.title).forEach(::addTag) }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(alert.anime.id, alert.episode), ExistingWorkPolicy.KEEP, work)
        }

        /**
         * Queues the download of [episode] of a show, asked for on its page ([title] as the player shows it). Its
         * stream is picked when the download starts. Over any network unless torrents are set to Wi-Fi only; a
         * download of the episode already queued stays.
         */
        fun enqueueManual(context: Context, anilistId: Int, episode: Int, title: String, wifiOnly: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build()
            val work = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_MANUAL to true, KEY_ANIME to anilistId, KEY_EPISODE to episode, KEY_TITLE to title))
                .setConstraints(constraints)
                // Queued with others of the same show, which usually share a batch torrent and take turns: linear, so
                // the later ones don't wait hours.
                .setBackoffCriteria(BackoffPolicy.LINEAR, MANUAL_BACKOFF_MINUTES, TimeUnit.MINUTES)
                .addTag(TAG_MANUAL)
                .apply { DownloadTags.of(anilistId, episode, title).forEach(::addTag) }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(anilistId, episode), ExistingWorkPolicy.KEEP, work)
        }

        private fun uniqueName(anilistId: Int, episode: Int) = "download-$anilistId-$episode"

        /** Every queued or running background (automatic) episode download. */
        const val TAG_ALL = "episode-download"

        /** Every queued or running download asked for on a show page. */
        const val TAG_MANUAL = "episode-download-manual"

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG_ALL)
        }
    }
}
