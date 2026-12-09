package io.github.cyberowl7.nagare.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.cyberowl7.nagare.MainActivity
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ReleaseRepository
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.ReleaseAlertSettings
import io.github.cyberowl7.nagare.player.PlayerViewModel
import io.github.cyberowl7.nagare.ui.components.AppFormats
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * The release watcher: every few minutes (Settings → Notifications), checks the airing schedule of library shows
 * and the stream sources for new episodes, and posts what's due.
 */
@HiltWorker
class ReleaseWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val releases: ReleaseRepository,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = settings.current()
        if (!s.alerts.enabled) return Result.success()
        return try {
            val alerts = releases.check()
            val formats = AppFormats.from(s, applicationContext)
            // Streams are also looked up for background downloads; "ready" is announced only when asked for.
            alerts.filter { it !is ReleaseAlert.Streamable || s.alerts.whenStreamable }.forEach { ReleaseNotifier.post(applicationContext, it, s, formats) }
            if (s.alerts.autoDownload) {
                alerts.filterIsInstance<ReleaseAlert.Streamable>().forEach {
                    DownloadWorker.enqueue(applicationContext, it, it.anime.title.preferred(s.titleLanguage), s.alerts)
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline or a source failed: the next run tries again.
            Result.success()
        }
    }
}

/** Keeps the release watcher scheduled to match the settings. */
class ReleaseScheduler(private val workManager: () -> WorkManager) {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun apply(settings: ReleaseAlertSettings) {
        if (!settings.enabled) {
            workManager().cancelUniqueWork(PERIODIC)
            return
        }
        val minutes = settings.checkIntervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<ReleaseWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        // UPDATE keeps the schedule's timing when nothing changed and picks up a new interval when it did.
        workManager().enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** One check right away (e.g. after the settings change, or from "Check now"). */
    fun checkNow() {
        workManager().enqueueUniqueWork(
            ONE_TIME,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReleaseWorker>().setConstraints(constraints).build(),
        )
    }

    companion object {
        const val PERIODIC = "release-watch"
        const val ONE_TIME = "release-watch-now"
    }
}

object ReleaseNotifier {
    private const val CHANNEL = "releases"

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.releases_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.releases_channel_description)
            },
        )
    }

    fun post(context: Context, alert: ReleaseAlert, settings: AppSettings, formats: AppFormats) {
        ensureChannel(context)
        val title = alert.anime.title.preferred(settings.titleLanguage)
        val (heading, text) = when (alert) {
            is ReleaseAlert.Reminder -> "Episode ${alert.episode} airs ${formats.airing(alert.airingAtSec)}" to title
            is ReleaseAlert.Aired -> "Episode ${alert.episode} is out" to
                (title + if (settings.alerts.whenStreamable) " · you'll hear when a good stream is up" else "")
            is ReleaseAlert.Streamable -> "Episode ${alert.episode} is ready to watch" to "$title · ${PlayerViewModel.describe(alert.stream)}"
        }
        val open = pending(context, alert.anime.id, null, requestCode = alert.key.hashCode())
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(heading)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(if (alert is ReleaseAlert.Reminder) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_RECOMMENDATION)
        if (alert !is ReleaseAlert.Reminder) {
            builder.addAction(0, context.getString(R.string.play), pending(context, alert.anime.id, alert.episode, requestCode = alert.key.hashCode() + 1))
        }
        // "Ready" replaces "out" for the same episode; reminders have their own slot. A notification is known by its
        // tag and id together, so one show's never replaces another's (an id built from both overflowed).
        val tag = "release-${alert.anime.id}" + if (alert is ReleaseAlert.Reminder) "-reminder" else ""
        postNotification(context, tag, alert.episode, builder.build())
        // Up to 0.7.5 the slot was an id with no tag: take that one down too, so "ready" still replaces an "out"
        // posted before the update. Remove after the next release.
        if (alert !is ReleaseAlert.Reminder) NotificationManagerCompat.from(context).cancel(alert.anime.id * 1000 + alert.episode % 1000)
    }

    /** Opens the show page of [animeId] and, given an [episode], plays it. */
    internal fun pending(context: Context, animeId: Int, episode: Int?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_ANIME, animeId)
            .apply { episode?.let { putExtra(MainActivity.EXTRA_PLAY_EPISODE, it) } }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/**
 * Posts [notification]; does nothing on Android 13+ while notifications aren't allowed. The permission check stays
 * written out here, next to the `notify` call, because that's the only form lint's MissingPermission check accepts.
 */
internal fun postNotification(context: Context, tag: String?, id: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    runCatching { NotificationManagerCompat.from(context).notify(tag, id, notification) }
}
