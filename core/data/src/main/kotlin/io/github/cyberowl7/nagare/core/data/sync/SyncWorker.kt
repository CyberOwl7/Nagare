package io.github.cyberowl7.nagare.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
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
import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListRateLimitException
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRequester
import io.github.cyberowl7.nagare.core.net.background
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs [SyncRepository.sync] when the network is available; retries with backoff on transient errors. */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: SyncRepository,
    private val settings: SettingsRepository,
    private val scheduler: SyncScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!settings.current().syncEnabled) return Result.success()
        return try {
            // In the background: the user's own requests go first (see BackgroundRequests).
            scheduler.whileSyncing { background { sync.sync() } }
            Result.success()
        } catch (e: AniListAuthException) {
            Result.failure() // needs a new login; the UI shows it
        } catch (e: AniListRateLimitException) {
            Result.retry()
        } catch (e: IOException) {
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        }
    }
}

/** Schedules AniList syncs: right after changes (when online) and every few hours to pull remote edits. */
class SyncScheduler(private val workManager: () -> WorkManager) : SyncRequester {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private val lock = Any()
    /** Syncs running now: the periodic and the one-time worker can overlap. */
    private var active = 0
    private var requestedWhileSyncing = false

    /** Enqueues the one-time sync; replaced in tests. */
    internal var enqueue: (ExistingWorkPolicy) -> Unit = ::enqueueOneTime

    override fun requestSync() {
        synchronized(lock) {
            // Replacing a sync that's running would cancel it halfway and download the whole list again: one more
            // sync once it's done covers what changed meanwhile.
            if (active > 0) {
                requestedWhileSyncing = true
                return
            }
        }
        // Not running yet: replacing restarts the short delay, so a burst of edits becomes one sync.
        enqueue(ExistingWorkPolicy.REPLACE)
    }

    /** Runs a sync; requests made meanwhile queue one more sync, after it. */
    internal suspend fun <T> whileSyncing(block: suspend () -> T): T {
        synchronized(lock) { active++ }
        try {
            return block()
        } finally {
            val again = synchronized(lock) {
                active--
                (active == 0 && requestedWhileSyncing).also { if (it) requestedWhileSyncing = false }
            }
            // Appended: this worker is still running, and replacing it now would cancel it.
            if (again) enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
    }

    private fun enqueueOneTime(policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            // Coalesce bursts of edits (e.g. marking several episodes) into one sync.
            .setInitialDelay(3, TimeUnit.SECONDS)
            .build()
        workManager().enqueueUniqueWork(ONE_TIME, policy, request)
    }

    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager().enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    companion object {
        const val ONE_TIME = "anilist-sync"
        const val PERIODIC = "anilist-sync-periodic"
    }
}
