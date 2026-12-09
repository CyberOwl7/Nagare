package io.github.cyberowl7.nagare.core.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.model.AiredSnapshot
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.ReleaseAlerts
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The release watcher's data side: refreshes airing schedules of library shows, decides what to announce with
 * [ReleaseAlerts], asks the stream sources about new episodes, and remembers what was already announced.
 */
@Singleton
class ReleaseRepository @Inject constructor(
    private val libraryDao: LibraryDao,
    private val catalog: CatalogRepository,
    private val streams: StreamRepository,
    private val addons: AddonRepository,
    private val settings: SettingsRepository,
    private val store: DataStore<Preferences>,
) {
    private object K {
        val snapshots = stringPreferencesKey("release_snapshots")
        val posted = stringSetPreferencesKey("release_posted")
    }

    /** One check at a time: the periodic and the "check now" work can overlap, and would post alerts twice. */
    private val mutex = Mutex()

    /** Runs one check and returns the alerts to post; they count as posted once this returns. */
    suspend fun check(nowSec: Long = System.currentTimeMillis() / 1000): List<ReleaseAlert> = mutex.withLock {
        val s = settings.current()
        if (!s.alerts.enabled) return@withLock emptyList()
        val flags = settings.showFlags.first()
        val ids = libraryDao.getAll().filter { it.toModel().status in s.alerts.statuses }.map { it.anilistId } + flags.remind
        // Fresh schedules; offline, the cached ones still produce "aired" alerts from their airing times.
        attempt { catalog.refreshAll(ids.distinct()) }
        val listed = libraryDao.observeAll().first().mapNotNull { row -> row.anime?.let { row.entry.toModel() to it.toModel() } }
        // "Remind me" shows outside the library (or in a list without alerts) count as in one that has them.
        val remindStatus = s.alerts.statuses.firstOrNull() ?: ListStatus.CURRENT
        val reminded = flags.remind.mapNotNull { id ->
            val anime = catalog.cached(id) ?: return@mapNotNull null
            val entry = listed.firstOrNull { it.first.anilistId == id }?.first
            (entry ?: LibraryEntry(id, remindStatus, 0, updatedAt = 0)).copy(status = remindStatus) to anime
        }
        val shows = listed.filter { it.first.anilistId !in flags.remind } + reminded

        val prefs = store.data.first()
        val snapshots = decodeSnapshots(prefs[K.snapshots])
        val posted = prefs[K.posted].orEmpty()
        // With every list status unticked, "Remind me" shows still alert: they go in as watching, the rest stay quiet.
        val noStatuses = s.alerts.statuses.isEmpty()
        val alertSettings = if (noStatuses) s.alerts.copy(statuses = setOf(remindStatus)) else s.alerts
        val quiet = if (noStatuses) listed.map { it.first.anilistId }.toSet() - flags.remind else emptySet()
        // Ignored shows get no alerts, whatever else says so.
        val muted = flags.muted - flags.remind + flags.ignored + quiet
        val plan = ReleaseAlerts.plan(shows, muted, snapshots, posted, nowSec, alertSettings)

        val alerts = plan.alerts.toMutableList()
        if (plan.streamChecks.isNotEmpty() && addons.enabledAddons().isNotEmpty()) {
            // A few at a time: one by one, a slow addon (up to its timeout per check) could push a run past
            // WorkManager's limit, and then nothing is recorded and the next run repeats it all.
            val permits = Semaphore(PARALLEL_STREAM_CHECKS)
            alerts += coroutineScope {
                plan.streamChecks.map { check ->
                    async {
                        permits.withPermit {
                            val found = attempt {
                                withTimeoutOrNull(STREAM_CHECK_TIMEOUT_MS) { streams.streams(check.anime.id, check.episode, fresh = true).streams }
                            }.getOrNull()
                            found?.firstOrNull { ReleaseAlerts.meetsThreshold(it, s.alerts, s.stream.preferredGroups) }
                                ?.let { ReleaseAlert.Streamable(check.anime, check.episode, it) }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }

        // Keep only keys of shows still in the library, so the set doesn't grow forever. All of them, not only those
        // with a snapshot: a show before its premiere has none, and its reminder would go out again every check.
        val liveIds = shows.map { it.second.id.toString() }.toSet()
        store.edit { p ->
            p[K.snapshots] = encodeSnapshots(plan.snapshots)
            p[K.posted] = (p[K.posted].orEmpty() + alerts.map { it.key }).filter { it.split(':').getOrNull(1) in liveIds }.toSet()
        }
        alerts
    }

    internal companion object {
        const val STREAM_CHECK_TIMEOUT_MS = 45_000L
        const val PARALLEL_STREAM_CHECKS = 4

        fun encodeSnapshots(map: Map<Int, AiredSnapshot>): String =
            map.entries.joinToString(";") { (id, s) -> "$id:${s.episode}:${s.seenAtSec}" }

        fun decodeSnapshots(value: String?): Map<Int, AiredSnapshot> =
            value.orEmpty().split(';').mapNotNull { part ->
                val f = part.split(':')
                val id = f.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val ep = f.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                id to AiredSnapshot(ep, f.getOrNull(2)?.toLongOrNull() ?: 0)
            }.toMap()
    }
}
