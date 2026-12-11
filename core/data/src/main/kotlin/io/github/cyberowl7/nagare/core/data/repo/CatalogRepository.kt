package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.AnimeEntity
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeDetails
import io.github.cyberowl7.nagare.core.model.AnimePage
import io.github.cyberowl7.nagare.core.model.SeasonChain
import io.github.cyberowl7.nagare.core.model.TitleQuery
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Browsing and search (live from AniList; search also looks through the shows on the device) and the details of opened anime (cached for offline use). */
@Singleton
class CatalogRepository @Inject constructor(
    private val aniList: AniListClient,
    private val animeDao: AnimeDao,
) {
    suspend fun trending(page: Int = 1): AnimePage = aniList.trending(page)
    suspend fun currentSeason(page: Int = 1): AnimePage = aniList.currentSeason(page)
    suspend fun popular(page: Int = 1): AnimePage = aniList.popular(page)
    private val searches = object : LinkedHashMap<String, Pair<Long, AnimePage>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, AnimePage>>) = size > SEARCH_CACHE_SIZE
    }

    /**
     * AniList's matches for [query], closest titles (romaji, English or native) first. Answers are kept for a few
     * minutes, so typing back and forth over the same text doesn't ask again. When nothing matches a query of several
     * words (a typo in one of them), its longest word is searched instead and the answer kept to close matches.
     */
    suspend fun search(query: String, page: Int = 1): AnimePage {
        val key = "${TitleQuery.normalize(query)}#$page"
        val now = System.currentTimeMillis()
        synchronized(searches) { searches[key]?.takeIf { now - it.first < SEARCH_TTL_MS }?.let { return it.second } }
        var result = aniList.search(query, page)
        val words = TitleQuery.normalize(query).split(' ')
        if (page == 1 && result.items.isEmpty() && words.size > 1) {
            val longest = words.maxBy { it.length }
            if (longest.length >= 4) {
                val q = TitleQuery(query)
                result = AnimePage(aniList.search(longest, 1).items.filter { q.matches(it.title) }, hasNextPage = false)
            }
        }
        val ranked = result.copy(items = rankByTitle(query, result.items))
        synchronized(searches) { searches[key] = now to ranked }
        return ranked
    }

    /**
     * Shows already on the device (the library and every show opened before) whose titles match [query], closest
     * first. No network: these show while AniList is asked, or when it can't be reached.
     */
    suspend fun searchLocal(query: String): List<Anime> {
        val all = animeDao.all()
        return withContext(Dispatchers.Default) { TitleQuery.rank(query, all.map { it.toModel() }) { it.title } }
    }
    suspend fun nextSeason(page: Int = 1): AnimePage = aniList.nextSeason(page)
    suspend fun topRated(page: Int = 1): AnimePage = aniList.topRated(page)
    suspend fun byGenre(genre: String, page: Int = 1): AnimePage = aniList.byGenre(genre, page)

    @Volatile private var genreList: List<String>? = null

    suspend fun genres(): List<String> = genreList ?: aniList.genres().also { genreList = it }

    private val details = ConcurrentHashMap<Int, Pair<Long, AnimeDetails>>()

    /** The show page's data, kept in memory for [DETAILS_TTL_MS] so moving between seasons is instant. */
    suspend fun details(id: Int, forceRefresh: Boolean = false): AnimeDetails {
        val now = System.currentTimeMillis()
        details[id]?.takeIf { !forceRefresh && now - it.first < DETAILS_TTL_MS }?.let { return it.second }
        val fresh = aniList.details(id)
        details[id] = now to fresh
        cache(listOf(fresh.anime))
        return fresh
    }

    /** The seasons around [start], following AniList's prequel/sequel links (cached details make repeats cheap). */
    suspend fun seasons(start: AnimeDetails): SeasonChain = SeasonChain.build(start) { id ->
        attempt { details(id) }.getOrNull()
    }

    /** Refreshes airing schedules and episode counts of [ids] (e.g. the library) in a few batched requests. */
    suspend fun refreshAll(ids: Collection<Int>) {
        if (ids.isNotEmpty()) cache(aniList.byIds(ids.toList()))
    }

    fun observe(id: Int): Flow<Anime?> = animeDao.observe(id).map { it?.toModel() }

    /** Fetches fresh details from AniList and caches them. */
    suspend fun refresh(id: Int): Anime {
        val anime = aniList.anime(id)
        cache(listOf(anime))
        return anime
    }

    suspend fun cached(id: Int): Anime? = animeDao.get(id)?.toModel()

    suspend fun cache(items: List<Anime>) {
        if (items.isEmpty()) return
        val existing = animeDao.getAll(items.map { it.id }).associateBy { it.id }
        val now = System.currentTimeMillis()
        // Rows that would only get a new updatedAt are skipped: every write re-runs each query joined to the anime table.
        val changed = items.map { AnimeEntity.from(it, existing[it.id], now) }
            .filter { new -> existing[new.id]?.copy(updatedAt = now) != new }
        if (changed.isNotEmpty()) animeDao.upsert(changed)
    }

    companion object {
        private const val DETAILS_TTL_MS = 30 * 60_000L
        private const val SEARCH_TTL_MS = 10 * 60_000L
        private const val SEARCH_CACHE_SIZE = 40

        /**
         * Our closest matches first; shows AniList found by a name we don't have (a synonym) follow, in its order.
         */
        fun rankByTitle(query: String, items: List<Anime>): List<Anime> {
            val q = TitleQuery(query)
            val scored = items.map { it to q.score(it.title) }
            val (close, other) = scored.partition { it.second >= TitleQuery.MIN_SCORE }
            return close.sortedByDescending { it.second }.map { it.first } + other.map { it.first }
        }
    }
}
