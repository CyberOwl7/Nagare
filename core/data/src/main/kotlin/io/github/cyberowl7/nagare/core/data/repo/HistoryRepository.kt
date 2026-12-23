package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.db.WatchEventDao
import io.github.cyberowl7.nagare.core.data.db.WatchEventEntity
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import io.github.cyberowl7.nagare.core.model.WatchEvent
import io.github.cyberowl7.nagare.core.model.WatchEventType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** A History row: the event, and its show when Nagare has it cached. */
data class HistoryItem(val event: WatchEvent, val anime: Anime?)

/**
 * Activity › History: what happened locally (episodes started, ended, counted, seasons finished, list changes), kept
 * in Nagare's database, and what AniList knows (its list activities), fetched on demand.
 */
@Singleton
class HistoryRepository @Inject constructor(
    private val dao: WatchEventDao,
    private val catalog: CatalogRepository,
    private val aniList: AniListClient,
    private val accounts: AccountStore,
) {
    val local: Flow<List<HistoryItem>> = dao.observeRecent(LIMIT).map { rows -> rows.map { HistoryItem(it.event.toModel(), it.anime?.toModel()) } }

    suspend fun record(anime: Anime, type: WatchEventType, episode: Int? = null, detail: String? = null, synced: Boolean = true) {
        if (catalog.cached(anime.id) == null) catalog.cache(listOf(anime))
        dao.insert(WatchEventEntity(anilistId = anime.id, episode = episode, type = type.name, detail = detail, at = System.currentTimeMillis(), synced = synced))
    }

    /** The same event for several [episodes], in one write. */
    suspend fun recordAll(anime: Anime, type: WatchEventType, episodes: List<Int>, synced: Boolean = true) {
        if (episodes.isEmpty()) return
        if (catalog.cached(anime.id) == null) catalog.cache(listOf(anime))
        val now = System.currentTimeMillis()
        dao.insertAll(episodes.map { WatchEventEntity(anilistId = anime.id, episode = it, type = type.name, detail = null, at = now, synced = synced) })
    }

    /** An episode's start, once per sitting: not again when the same episode was started in the last half hour. */
    suspend fun recordStart(anime: Anime, episode: Int) {
        val last = dao.latest(anime.id, episode, WatchEventType.STARTED.name)
        if (last != null && System.currentTimeMillis() - last.at < RESTART_GAP_MS) return
        record(anime, WatchEventType.STARTED, episode)
    }

    /** What AniList shows as the user's history; null without an account. Throws when AniList can't be reached. */
    suspend fun remote(): List<RemoteActivity>? {
        val account = accounts.account.first() ?: return null
        return aniList.listActivities(account.userId)
    }

    suspend fun clear() = dao.deleteAll()

    private companion object {
        const val LIMIT = 1_000
        const val RESTART_GAP_MS = 30 * 60_000L
    }
}
