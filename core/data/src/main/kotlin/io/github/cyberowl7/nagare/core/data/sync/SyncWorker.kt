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
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs [SyncRepository.sync] when the network is available; retries with backoff on transient errors. */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: SyncRepository,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!settings.current().syncEnabled) return Result.success()
        return try {
            sync.sync()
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

    override fun requestSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            // Coalesce bursts of edits (e.g. marking several episodes) into one sync.
            .setInitialDelay(3, TimeUnit.SECONDS)
            .build()
        workManager().enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.REPLACE, request)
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
