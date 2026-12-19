package io.github.cyberowl7.nagare.launcher

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.net.background
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Keeps the Continue watching and Airing today widgets and the launcher shortcuts current while the app isn't open: every few hours
 * (and when a widget is placed) it refreshes airing times and episode counts, when online, and redraws them from the
 * library, which an AniList sync or another device may have changed since.
 */
@HiltWorker
class ContinueRefreshWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val activity: ActivityRepository,
    private val settings: SettingsRepository,
    private val launcher: ContinueLauncher,
) : CoroutineWorker(context, params) {
    // Nobody is waiting on it: the user's own requests go first (see BackgroundRequests).
    override suspend fun doWork(): Result = background { refreshAll() }

    private suspend fun refreshAll(): Result {
        // Offline or AniList slow: the library as it is still updates the widget.
        attempt { withTimeoutOrNull(REFRESH_TIMEOUT_MS) { activity.refresh() } }
        val lang = attempt { settings.current().titleLanguage }.getOrNull() ?: return Result.success()
        val feed = attempt { activity.feed.first() }.getOrNull() ?: return Result.success()
        launcher.update(ContinueEntry.of(feed.unfinished, lang))
        // Airing today: what already aired today (from AniList, when online) and the next airings of each show.
        val zone = ZoneId.systemDefault()
        val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toEpochSecond()
        val aired = attempt { withTimeoutOrNull(REFRESH_TIMEOUT_MS) { activity.airedSince(startOfDay) } }.getOrNull()
            ?.map { TodayEntry(it.anime.id, it.anime.title.preferred(lang), it.episode, it.airingAtSec) }
        val upcoming = feed.upcoming.map { TodayEntry(it.anime.id, it.anime.title.preferred(lang), it.episode, it.airingAtEpochSec) }
        // Offline, today's aired ones stored earlier stay.
        val kept = aired ?: TodayStore.read(applicationContext).filter { it.atEpochSec in startOfDay..(System.currentTimeMillis() / 1000) }
        TodayWidget.update(applicationContext, kept + upcoming)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "continue-refresh"
        private const val NOW = "continue-refresh-now"
        private const val REFRESH_TIMEOUT_MS = 60_000L
        const val INTERVAL_HOURS = 3L

        /**
         * Every [INTERVAL_HOURS] hours, while the battery isn't low (it refreshes the whole library from AniList). A
         * schedule already in place keeps its timing and takes these constraints ([ExistingPeriodicWorkPolicy.UPDATE]).
         */
        fun schedule(context: Context) {
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    PERIODIC,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<ContinueRefreshWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
                        .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                        .build(),
                )
            }
        }

        /** Once, now (a widget was just placed). */
        fun runNow(context: Context) {
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ContinueRefreshWorker>().build())
            }
        }
    }
}
