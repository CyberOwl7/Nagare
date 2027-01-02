package io.github.cyberowl7.nagare.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.ReleaseAlertSettings
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.torrent.DownloadProgress
import io.github.cyberowl7.nagare.core.torrent.NotEnoughSpaceException
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.Downloads
import io.github.cyberowl7.nagare.launcher.ShowIntents
import io.github.cyberowl7.nagare.downloads.DownloadTags
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import io.github.cyberowl7.nagare.player.PlaybackRequest
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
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
    private val downloads: Downloads,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val s = settings.current()
        // Background downloads stop with their setting; ones the user asked for on a show page don't.
        if (!manual && !s.alerts.autoDownload) return Result.success()
        // A season queued at once would otherwise search and download all together, each episode at a crawl and none
        // done for long. Before the search, whose answer is only good for a while.
        if (!turns.tryAcquire()) return awaitTurn(manual, s)
        return try {
            download(manual, s)
        } finally {
            turns.release()
        }
    }

    /** How often this download has failed so far, before it last waited for its turn too. */
    private val attempts: Int get() = inputData.getInt(KEY_ATTEMPTS, 0) + runAttemptCount

    /**
     * Queues this download again as it is, to look for its turn in [TURN_RETRY_MS]. Its failures still count: with a few
     * episodes nobody has, each waited for a turn between its tries, and so none ever gave up.
     */
    private fun awaitTurn(manual: Boolean, s: AppSettings): Result {
        val picked = inputData.getString(KEY_REQUEST)?.let { runCatching { PlaybackRequest.decode(it) }.getOrNull() }
        val anilistId = inputData.getInt(KEY_ANIME, -1)
        val episode = inputData.getInt(KEY_EPISODE, -1)
        val title = inputData.getString(KEY_TITLE)
        val work = when {
            !manual -> autoWork(picked ?: return Result.failure(), s.alerts.downloadWhileChargingOnly, TURN_RETRY_MS, attempts)
            anilistId > 0 && episode > 0 && title != null -> manualWork(anilistId, episode, title, s.wifiOnly, TURN_RETRY_MS, picked, attempts)
            else -> return Result.failure()
        }
        return queueAgain(if (manual) anilistId else picked!!.anilistId, if (manual) episode else picked!!.episode, work)
    }

    private suspend fun download(manual: Boolean, s: AppSettings): Result {
        val request = inputData.getString(KEY_REQUEST)?.let { runCatching { PlaybackRequest.decode(it) }.getOrNull() }
            ?: manualRequest()
            ?: return noStream(manual)
        val source = request.source as? StreamSource.Torrent ?: return Result.success()
        // The torrent is busy (streaming, or another of its episodes downloading, as in a season batch): queued again
        // to look in a minute, before a notification goes up only to go away at once. Result.retry() came back
        // after WorkManager's backoff, which doubles from 15 minutes: a batch's episodes got through hours apart, and
        // each wait counted towards MAX_ATTEMPTS.
        if (engine.downloadBusy(source)) return requeue(request, manual, s.wifiOnly, s.alerts.downloadWhileChargingOnly)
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
            val done = engine.download(source, request.episode, request.title, asked = manual) { p ->
                size = p.totalBytes
                val now = System.currentTimeMillis()
                // Pausing for a stream (and resuming) shows at once; progress at most every 2 s.
                if (p.paused == shownPaused && now - lastShown < 2_000) return@download
                lastShown = now
                shownPaused = p.paused
                setProgressAsync(workDataOf(KEY_PROGRESS to p.fraction))
                postNotification(applicationContext, null, id, progressNotification(request, p))
            }
            if (done) {
                library.rememberStream(request.anilistId, request.episode, request.streamKey)
                source.validHash?.let { hash ->
                    downloads.record(
                        DownloadedEpisode(
                            hash, request.anilistId, request.episode, request.title, size, System.currentTimeMillis(),
                            request = request, asked = manual,
                        ),
                    )
                }
                notifyDone(request)
                Result.success()
            } else {
                // The torrent became busy or a stream took it over: try again later instead of dropping the episode.
                requeue(request, manual, s.wifiOnly, s.alerts.downloadWhileChargingOnly)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotEnoughSpaceException) {
            // Trying again won't help until space is freed: say so once and stop.
            Log.w(TAG, "No room for ${request.title}", e)
            notifyFailed(request, e.message ?: "Not enough free space")
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "Download of ${request.title} failed", e)
            if (attempts < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                notifyFailed(request, e.message ?: "It failed several times")
                Result.failure()
            }
        } finally {
            NotificationManagerCompat.from(applicationContext).cancel(id)
        }
    }

    /**
     * Queues this download again, to start in [BUSY_RETRY_MS] once this run ends (appended to its own unique work),
     * and ends this run, without a backoff. Waiting isn't a failure, but the failures before it still count, or a batch
     * nobody has is tried forever: its episodes find the torrent busy with each other between tries. A manual one keeps the stream it picked, so an episode
     * waiting on a busy torrent (a season batch) doesn't switch to another release.
     */
    private fun requeue(request: PlaybackRequest, manual: Boolean, wifiOnly: Boolean, chargingOnly: Boolean): Result {
        val work = if (manual) manualWork(request.anilistId, request.episode, inputData.getString(KEY_TITLE) ?: request.title, wifiOnly, BUSY_RETRY_MS, request, attempts)
        else autoWork(request, chargingOnly, BUSY_RETRY_MS, attempts)
        return queueAgain(request.anilistId, request.episode, work)
    }

    private fun queueAgain(anilistId: Int, episode: Int, work: OneTimeWorkRequest): Result {
        WorkManager.getInstance(applicationContext)
            .enqueueUniqueWork(uniqueName(anilistId, episode), ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        return Result.success()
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

    /** No torrent to download (yet): looked for again a few times, then the user, who asked for it, is told. */
    private fun noStream(manual: Boolean): Result {
        if (!manual) return Result.failure()
        if (attempts < MAX_ATTEMPTS) return Result.retry()
        val anilistId = inputData.getInt(KEY_ANIME, -1)
        val title = inputData.getString(KEY_TITLE)
        if (anilistId > 0 && title != null) {
            notifyFailed(PlaybackRequest.auto(anilistId, inputData.getInt(KEY_EPISODE, -1), title), "No torrent found for it in your stream sources")
        }
        return Result.failure()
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

    private fun notifyDone(request: PlaybackRequest) {
        postDone(request, request.episode, "${request.title} is downloaded", "Ready to play, no waiting")
    }

    /** A download that gave up: on the same slot as "downloaded", so a later success replaces it. */
    private fun notifyFailed(request: PlaybackRequest, reason: String) {
        postDone(request, null, "Couldn't download ${request.title}", reason)
    }

    /** Given an [episode], a tap plays it; without, it opens the show (the data URI keeps the two apart). */
    private fun postDone(request: PlaybackRequest, episode: Int?, title: String, text: String) {
        ensureChannel(applicationContext)
        val open = ShowIntents.pending(applicationContext, request.anilistId, episode, ShowIntents.FROM_DOWNLOAD, requestCode = doneTag(request).hashCode())
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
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
        private const val KEY_ATTEMPTS = "attempts"
        const val KEY_PROGRESS = "progress"
        private const val MAX_ATTEMPTS = 4
        /** How soon a download whose torrent is busy looks again. */
        private const val BUSY_RETRY_MS = 60_000L

        /** Downloads at a time: enough that one without peers doesn't hold up the rest. */
        private const val MAX_AT_ONCE = 3
        @VisibleForTesting
        internal val turns = Semaphore(MAX_AT_ONCE)

        /** How soon a download waiting for its turn looks again. */
        private const val TURN_RETRY_MS = 2 * 60_000L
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
            val work = autoWork(request, settings.downloadWhileChargingOnly)
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(alert.anime.id, alert.episode), ExistingWorkPolicy.KEEP, work)
        }

        private fun autoWork(request: PlaybackRequest, chargingOnly: Boolean, delayMs: Long = 0, attempts: Int = 0): OneTimeWorkRequest {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true)
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(chargingOnly)
                .build()
            val input = workDataOf(KEY_REQUEST to request.encode(), KEY_ATTEMPTS to attempts)
            return work(TAG_ALL, request.anilistId, request.episode, request.title, input, constraints, delayMs)
        }

        private fun work(
            tag: String,
            anilistId: Int,
            episode: Int,
            title: String,
            input: Data,
            constraints: Constraints,
            delayMs: Long,
        ): OneTimeWorkRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(input)
            .setConstraints(constraints)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(tag)
            .apply { DownloadTags.of(anilistId, episode, title).forEach(::addTag) }
            .build()

        /**
         * Queues the download of [episode] of a show, asked for on its page ([title] as the player shows it). Its
         * stream is picked when the download starts. Over any network unless torrents are set to Wi-Fi only; a
         * download of the episode already queued stays.
         */
        fun enqueueManual(context: Context, anilistId: Int, episode: Int, title: String, wifiOnly: Boolean) {
            val work = manualWork(anilistId, episode, title, wifiOnly)
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(anilistId, episode), ExistingWorkPolicy.KEEP, work)
        }

        /** [picked]: the stream an earlier run of it chose, kept; null picks one when it starts. [attempts]: its failures so far. */
        @VisibleForTesting
        internal fun manualWork(
            anilistId: Int,
            episode: Int,
            title: String,
            wifiOnly: Boolean,
            delayMs: Long = 0,
            picked: PlaybackRequest? = null,
            attempts: Int = 0,
        ): OneTimeWorkRequest {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build()
            val input = workDataOf(
                KEY_MANUAL to true, KEY_ANIME to anilistId, KEY_EPISODE to episode, KEY_TITLE to title,
                KEY_REQUEST to picked?.encode(), KEY_ATTEMPTS to attempts,
            )
            return work(TAG_MANUAL, anilistId, episode, title, input, constraints, delayMs)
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
