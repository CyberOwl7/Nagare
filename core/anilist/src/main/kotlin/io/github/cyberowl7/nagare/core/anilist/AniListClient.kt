package io.github.cyberowl7.nagare.core.anilist

import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeDetails
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.AnimePage
import io.github.cyberowl7.nagare.core.model.AnimeRelation
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.Recommendation
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import io.github.cyberowl7.nagare.core.model.RelationType
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.bool
import io.github.cyberowl7.nagare.core.net.double
import io.github.cyberowl7.nagare.core.net.int
import io.github.cyberowl7.nagare.core.net.limitedString
import io.github.cyberowl7.nagare.core.net.long
import io.github.cyberowl7.nagare.core.net.obj
import io.github.cyberowl7.nagare.core.net.string
import io.github.cyberowl7.nagare.core.net.stringList
import io.github.cyberowl7.nagare.core.net.BackgroundRequests
import io.github.cyberowl7.nagare.core.net.inBackground
import io.github.cyberowl7.nagare.core.net.priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.roundToInt

/** [status] is the HTTP status AniList gave for the error (GraphQL errors carry their own), when known. */
open class AniListException(message: String, val status: Int? = null) : IOException(message)

/** The token is missing, expired or revoked: the user must log in again. */
class AniListAuthException(message: String) : AniListException(message)

/** AniList allows ~90 requests/minute (less while degraded); wait [retryAfterSec] before retrying. */
class AniListRateLimitException(val retryAfterSec: Long) : AniListException("Rate limited by AniList")

/** Discover's first screen: the first page of each row, pinned genres' rows, and AniList's genre names. */
data class BrowseFeed(
    val trending: AnimePage,
    val currentSeason: AnimePage,
    val nextSeason: AnimePage,
    val topRated: AnimePage,
    val popular: AnimePage,
    val genreRows: Map<String, AnimePage>,
    val genres: List<String>,
)

/** An episode that aired (or airs) at [airingAtSec], from AniList's airing schedule. */
data class AiredEpisode(val anime: Anime, val episode: Int, val airingAtSec: Long)

data class Viewer(val id: Int, val name: String, val avatarUrl: String?)

/** A list entry as stored on AniList, with the media it belongs to. */
data class RemoteListEntry(val remoteId: Long, val entry: LibraryEntry, val anime: Anime)

/**
 * An anime list as AniList sent it. Shows that aren't on it any more are removed from the library, so what's only
 * missing from the answer has to be told apart: [unread] are the shows whose entry couldn't be read, and unless it's
 * [whole], any other may be missing too.
 */
data class AnimeList(val entries: List<RemoteListEntry>, val unread: Set<Int> = emptySet(), val whole: Boolean = true)

/** Someone's anime list, read by user name. */
data class UserAnimeList(val user: Viewer, val list: AnimeList)

enum class Season {
    WINTER, SPRING, SUMMER, FALL;

    companion object {
        /** Anime seasons follow the broadcast cours that start in January, April, July and October. */
        fun of(date: LocalDate): Pair<Season, Int> = entries[(date.monthValue - 1) / 3] to date.year

        /** The season after [date]'s, for "coming soon". */
        fun next(date: LocalDate): Pair<Season, Int> = of(date.plusMonths(3))
    }
}

/**
 * AniList GraphQL client. Reads work without a token; list reads and writes need one from [tokenProvider].
 * [saved] keeps Discover's rows, show pages and recommendations between runs of the app.
 */
class AniListClient(
    private val http: OkHttpClient,
    private val tokenProvider: suspend () -> String?,
    private val endpoint: HttpUrl = "https://graphql.anilist.co/".toHttpUrl(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val saved: AnswerFiles? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun trending(page: Int = 1): AnimePage = browse(Browse.Trending, page)

    suspend fun seasonal(season: Season, year: Int, page: Int = 1): AnimePage = browse(Browse.Seasonal(season, year), page)

    suspend fun currentSeason(page: Int = 1): AnimePage = browse(Browse.current(), page)

    suspend fun popular(page: Int = 1): AnimePage = browse(Browse.Popular, page)

    suspend fun search(query: String, page: Int = 1): AnimePage = mediaPage(
        null, // CatalogRepository keeps searches, ranked.
        "query (\$page: Int, \$search: String) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, search: \$search, sort: SEARCH_MATCH, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page); put("search", query) },
    )

    suspend fun nextSeason(page: Int = 1): AnimePage = browse(Browse.next(), page)

    /** Highest rated, among shows enough people have seen for the score to mean something. */
    suspend fun topRated(page: Int = 1): AnimePage = browse(Browse.TopRated, page)

    suspend fun byGenre(genre: String, page: Int = 1): AnimePage = browse(Browse.Genre(genre), page)

    /** AniList's genre names, for browsing. */
    suspend fun genres(): List<String> =
        parseGenres(read("query { GenreCollection }", JsonObject(emptyMap()), GENRES_TTL_MS, GENRES_KEY, keep = true))

    private fun parseGenres(data: JsonObject) = data.stringList("GenreCollection").filter { it != "Hentai" }

    /**
     * Discover's first screen in one request instead of seven: the first page of each row, the rows of [pinnedGenres]
     * and the genre list. Each part is also kept as if it had been asked for alone, so "See all" opens at once. If
     * AniList refuses the combined query, the parts are asked for one by one (and from then on).
     */
    suspend fun feed(pinnedGenres: List<String>): BrowseFeed {
        val genres = pinnedGenres.distinct()
        val kinds = listOf(Browse.Trending, Browse.current(), Browse.next(), Browse.TopRated, Browse.Popular)
        val all = kinds + genres.map { Browse.Genre(it) }
        (all.map { it.key(1) } + GENRES_KEY).forEach { recall(it) }
        val allKept = all.all { cached(it.key(1), BROWSE_TTL_MS) != null } && cached(GENRES_KEY, GENRES_TTL_MS) != null
        if (combineFeed && !allKept) {
            try {
                // A declared variable must be used, so only pinned genres declare one.
                val decls = if (genres.isEmpty()) "" else "(" + genres.indices.joinToString(", ") { "\$g$it: String" } + ") "
                val q = "query $decls{ " +
                    all.mapIndexed { i, b -> "p$i: Page(page: 1, perPage: 30) { pageInfo { hasNextPage } media(${b.args("g${i - kinds.size}")}) { ...media } }" }
                        .joinToString(" ") +
                    " GenreCollection } $MEDIA_FRAGMENT"
                val data = read(q, vars { genres.forEachIndexed { i, g -> put("g$i", g) } }, 0)
                all.forEachIndexed { i, b -> data.obj("p$i")?.let { remember(b.key(1), buildJsonObject { put("Page", it) }, keep = true) } }
                data["GenreCollection"]?.let { remember(GENRES_KEY, buildJsonObject { put("GenreCollection", it) }, keep = true) }
            } catch (e: IOException) {
                if (isRejection(e)) combineFeed = false else if (!isTooMuch(e)) throw e
            }
        }
        return assembleFeed(kinds, genres)
    }

    /**
     * [feed] as it was last answered, without asking AniList: shown until the new one arrives, or offline. Null when
     * no row was kept. Rows that weren't are empty.
     */
    suspend fun savedFeed(pinnedGenres: List<String>): BrowseFeed? {
        val genres = pinnedGenres.distinct()
        val pages = (listOf(Browse.Trending, Browse.current(), Browse.next(), Browse.TopRated, Browse.Popular) + genres.map { Browse.Genre(it) })
            .map { b -> recall(b.key(1), SAVED_FEED_MAX_MS)?.let(::parsePage) }
        if (pages.all { it == null }) return null
        val (trending, season, next, top, popular) = pages.map { it ?: AnimePage(emptyList(), false) }
        val names = recall(GENRES_KEY, SAVED_FEED_MAX_MS)?.let(::parseGenres).orEmpty()
        return BrowseFeed(trending, season, next, top, popular, genres.zip(pages.drop(5)).mapNotNull { (g, p) -> p?.let { g to it } }.toMap(), names)
    }

    private suspend fun assembleFeed(kinds: List<Browse>, genres: List<String>): BrowseFeed = coroutineScope {
        val rows = kinds.map { async { browse(it, 1) } }
        // Pinned rows and the genre list are extras: one failing leaves it out rather than failing the feed.
        val pinned = genres.map { g -> async { g to attempt { browse(Browse.Genre(g), 1) }.getOrNull() } }
        val names = async { attempt { genres() }.getOrDefault(emptyList()) }
        val (trending, season, next, top, popular) = rows.awaitAll()
        BrowseFeed(
            trending, season, next, top, popular,
            pinned.awaitAll().mapNotNull { (g, p) -> p?.let { g to it } }.toMap(),
            names.await(),
        )
    }

    private suspend fun browse(b: Browse, page: Int): AnimePage = mediaPage(
        b.key(page),
        "query (\$page: Int${if (b is Browse.Genre) ", \$g: String" else ""}) { Page(page: \$page, perPage: 30) { " +
            "pageInfo { hasNextPage } media(${b.args("g")}) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page); if (b is Browse.Genre) put("g", b.genre) },
        keep = page == 1,
    )

    /** A browse row: [args] filter and sort AniList's media; a genre comes in the variable named by its parameter. */
    private sealed class Browse(private val name: String, private val filter: String) {
        object Trending : Browse("trending", "sort: TRENDING_DESC")
        object Popular : Browse("popular", "sort: POPULARITY_DESC")
        object TopRated : Browse("top", "sort: SCORE_DESC, popularity_greater: 20000")
        class Seasonal(season: Season, year: Int) :
            Browse("season-${season.name}-$year", "season: ${season.name}, seasonYear: $year, sort: POPULARITY_DESC")
        class Genre(val genre: String) : Browse("genre-$genre", "")

        fun args(genreVar: String): String =
            "type: ANIME, isAdult: false, " + if (this is Genre) "genre: \$$genreVar, sort: POPULARITY_DESC" else filter

        fun key(page: Int) = "browse#$name#$page"

        companion object {
            fun current(): Browse = Season.of(LocalDate.now(ZoneOffset.UTC)).let { (s, y) -> Seasonal(s, y) }
            fun next(): Browse = Season.next(LocalDate.now(ZoneOffset.UTC)).let { (s, y) -> Seasonal(s, y) }
        }
    }

    /**
     * Fresh data (airing schedule, episode counts) for many anime at once, e.g. the whole library: up to
     * [CHUNKS_PER_REQUEST] pages of 50 in each request, so a 200-show library is one request rather than four.
     */
    suspend fun byIds(ids: List<Int>): List<Anime> {
        val chunks = ids.distinct().chunked(50)
        if (combineIds && chunks.size > 1) {
            try {
                return coroutineScope {
                    chunks.chunked(CHUNKS_PER_REQUEST).map { group -> async { byIdsCombined(group) } }.awaitAll().flatten()
                }
            } catch (e: IOException) {
                if (isRejection(e)) combineIds = false else if (!isTooMuch(e)) throw e
            }
        }
        return coroutineScope { byIdsSeparately(chunks) }
    }

    private suspend fun byIdsSeparately(chunks: List<List<Int>>): List<Anime> = coroutineScope {
        chunks.map { chunk ->
            async {
                mediaPage(
                    null,
                    "query (\$ids: [Int]) { Page(perPage: 50) { pageInfo { hasNextPage } " +
                        "media(id_in: \$ids, type: ANIME) { ...media } } } $MEDIA_FRAGMENT",
                    vars { putJsonArray("ids") { chunk.forEach { add(JsonPrimitive(it)) } } },
                ).items
            }
        }.awaitAll().flatten()
    }

    private suspend fun byIdsCombined(group: List<List<Int>>): List<Anime> {
        val q = "query (" + group.indices.joinToString(", ") { "\$i$it: [Int]" } + ") { " +
            group.indices.joinToString(" ") { "c$it: Page(perPage: 50) { media(id_in: \$i$it, type: ANIME) { ...media } }" } +
            " } $MEDIA_FRAGMENT"
        val data = read(q, vars { group.forEachIndexed { i, c -> putJsonArray("i$i") { c.forEach { add(JsonPrimitive(it)) } } } }, 0)
        return group.indices.flatMap { i -> (data.obj("c$i")?.get("media") as? JsonArray).orEmpty().map { parseMedia(it.jsonObject) } }
    }

    /**
     * Episodes of the shows [ids] airing between [fromSec] and [toSec], oldest first, a page of 50 at a time (at most
     * [maxPages] pages, so a big library can't run up AniList's rate limit). Fetched newest first, so when the pages run
     * out it's the oldest airings that are left out, not the recent ones next to the upcoming schedule.
     */
    suspend fun airedBetween(ids: List<Int>, fromSec: Long, toSec: Long, maxPages: Int = 4): List<AiredEpisode> =
        if (ids.isEmpty()) emptyList() else airings(ids.distinct(), fromSec, toSec, maxPages, newestFirst = true)

    /**
     * Every show's episodes airing between [fromSec] and [toSec] (adult ones left out), oldest first, for the
     * schedule's "all shows". [newestFirst] says which end a page cap ([maxPages] of 50) keeps: the recent past, or
     * the near future.
     */
    suspend fun airingsBetween(fromSec: Long, toSec: Long, maxPages: Int = 10, newestFirst: Boolean = false): List<AiredEpisode> =
        airings(null, fromSec, toSec, maxPages, newestFirst)

    /** Airings of [ids] (null: of every show), oldest first. */
    private suspend fun airings(ids: List<Int>?, fromSec: Long, toSec: Long, maxPages: Int, newestFirst: Boolean): List<AiredEpisode> {
        val out = mutableListOf<AiredEpisode>()
        // A declared variable must be used, so the show filter and its variable come and go together.
        val idsParam = if (ids != null) "\$ids: [Int], " else ""
        val idsArg = if (ids != null) "mediaId_in: \$ids, " else ""
        for (page in 1..maxPages) {
            val data = read(
                "query (${idsParam}\$from: Int, \$to: Int, \$page: Int) { Page(page: \$page, perPage: 50) { " +
                    "pageInfo { hasNextPage } airingSchedules(${idsArg}airingAt_greater: \$from, " +
                    "airingAt_lesser: \$to, sort: ${if (newestFirst) "TIME_DESC" else "TIME"}) { episode airingAt media { isAdult ...media } } } } $MEDIA_FRAGMENT",
                vars {
                    if (ids != null) putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } }
                    put("from", fromSec)
                    put("to", toSec)
                    put("page", page)
                },
                // The past ends now, so the same read never comes twice.
                if (newestFirst) 0 else AIRINGS_TTL_MS,
            ).obj("Page") ?: break
            scheduleItems(data).forEach { o ->
                val media = o.obj("media") ?: return@forEach
                // Shows on the user's own list stay, whatever they are.
                if (ids == null && media.bool("isAdult") == true) return@forEach
                val episode = o.int("episode") ?: return@forEach
                val at = o.long("airingAt") ?: return@forEach
                out += AiredEpisode(parseMedia(media), episode, at)
            }
            if (data.obj("pageInfo")?.bool("hasNextPage") != true) break
        }
        // Airings at the same time can come back on two pages: AniList sorts them by time alone.
        val once = out.distinctBy { it.anime.id to it.episode }
        return if (newestFirst) once.asReversed() else once
    }

    private fun scheduleItems(page: JsonObject): List<JsonObject> =
        (page["airingSchedules"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** The show page: [anime] plus related anime (seasons, movies, side stories), recommendations and studios. */
    suspend fun details(id: Int): AnimeDetails {
        val data = read(
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { ...media " +
                "relations { edges { relationType(version: 2) node { type isAdult ...media } } } " +
                "recommendations(perPage: 15, sort: RATING_DESC) { nodes { rating mediaRecommendation { isAdult ...media } } } " +
                "studios(isMain: true) { nodes { name } } } } $MEDIA_FRAGMENT",
            vars { put("id", id) },
            0,
            detailsKey(id),
            keep = true,
        )
        return parseDetails(data) ?: throw AniListException("Anime $id not found")
    }

    /** What [details] last answered for [id], and when (epoch ms), without asking AniList; null when it isn't kept. */
    suspend fun savedDetails(id: Int): Pair<Long, AnimeDetails>? {
        val (at, data) = withContext(Dispatchers.IO) { saved?.read(fileKey(detailsKey(id))) } ?: return null
        return runCatching { parseDetails(data) }.getOrNull()?.let { at to it }
    }

    private fun detailsKey(id: Int) = "details#$id"

    private fun parseDetails(data: JsonObject): AnimeDetails? {
        val m = data.obj("Media") ?: return null
        val relations = (m.obj("relations")?.get("edges") as? JsonArray).orEmpty().mapNotNull { edge ->
            val e = edge.jsonObject
            val node = e.obj("node") ?: return@mapNotNull null
            if (node.string("type") != "ANIME" || node.bool("isAdult") == true) return@mapNotNull null
            AnimeRelation(RelationType.parse(e.string("relationType")), parseMedia(node))
        }
        val studios = (m.obj("studios")?.get("nodes") as? JsonArray).orEmpty().mapNotNull { it.jsonObject.string("name") }
        return AnimeDetails(parseMedia(m), relations, parseRecommendations(m), studios)
    }

    /** Recommendations for each of [ids] (at most 25), keyed by the anime they were recommended for. */
    suspend fun recommendationsFor(ids: List<Int>): Map<Int, List<Recommendation>> {
        if (ids.isEmpty()) return emptyMap()
        val data = read(
            "query (\$ids: [Int]) { Page(perPage: 25) { media(id_in: \$ids, type: ANIME) { id " +
                "recommendations(perPage: 10, sort: RATING_DESC) { nodes { rating mediaRecommendation { isAdult ...media } } } } } } " +
                MEDIA_FRAGMENT,
            // Sorted: the same shows in another order (one was watched since) are the same question.
            vars { putJsonArray("ids") { ids.distinct().take(25).sorted().forEach { add(JsonPrimitive(it)) } } },
            RECOMMENDATIONS_TTL_MS,
            keep = true,
        )
        return (data.obj("Page")?.get("media") as? JsonArray).orEmpty().associate { item ->
            val o = item.jsonObject
            o.int("id")!! to parseRecommendations(o)
        }
    }

    suspend fun anime(id: Int): Anime {
        val data = read(
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { ...media } } $MEDIA_FRAGMENT",
            vars { put("id", id) },
            0,
        )
        return parseMedia(data.obj("Media") ?: throw AniListException("Anime $id not found"))
    }

    /** Who [token] (or the saved token) belongs to; checks that a token works before it's saved. */
    suspend fun viewer(token: String? = null): Viewer {
        val v = query("query { Viewer { id name avatar { medium } } }", JsonObject(emptyMap()), auth = true, token = token)
            .obj("Viewer") ?: throw AniListAuthException("Not logged in")
        return parseUser(v)
    }

    /**
     * The anime list of the user called [userName], without logging in. Works for public lists (AniList's default);
     * a private list needs that user's own login.
     */
    suspend fun animeListOf(userName: String): UserAnimeList {
        val answer = try {
            ask(
                "query (\$name: String) { MediaListCollection(userName: \$name, type: ANIME) { user { id name avatar { medium } } " +
                    "$LIST_FIELDS } } $MEDIA_FRAGMENT",
                vars { put("name", userName.trim()) },
            )
        } catch (e: AniListAuthException) {
            throw e
        } catch (e: AniListRateLimitException) {
            throw e
        } catch (e: AniListException) {
            val m = e.message.orEmpty()
            throw AniListException(
                when {
                    m.contains("private", ignoreCase = true) -> "$userName's list is private. Log in as $userName to sync it instead."
                    m.contains("not found", ignoreCase = true) || m.contains("Invalid user", ignoreCase = true) ->
                        "There's no AniList user called $userName"
                    else -> m
                },
            )
        }
        val collection = answer.data.obj("MediaListCollection") ?: throw AniListException("There's no AniList user called $userName")
        val user = collection.obj("user")?.let(::parseUser) ?: Viewer(-1, userName, null)
        return UserAnimeList(user, parseList(collection, answer.whole))
    }

    private fun parseUser(v: JsonObject) = Viewer(v.int("id")!!, v.string("name") ?: "?", v.obj("avatar")?.string("medium"))

    /**
     * The entries of a list collection, across custom lists, de-duplicated. An answer without lists is a failure, never
     * an empty list (that one has `lists: []`): a sync would take every show for removed on AniList, and delete it here.
     */
    private fun parseList(collection: JsonObject?, wholeAnswer: Boolean): AnimeList {
        val lists = collection?.get("lists") as? JsonArray ?: throw AniListException("AniList's answer had no list in it. Try again later.")
        // Anything null in it is something AniList couldn't get hold of, not something that isn't there.
        var whole = wholeAnswer
        val unread = mutableSetOf<Int>()
        val entries = lists.flatMap { list -> (list as? JsonObject)?.get("entries") as? JsonArray ?: JsonArray(emptyList()).also { whole = false } }
            .mapNotNull { item ->
                val entry = item as? JsonObject
                entry?.let(::parseListEntry).also { if (it == null) entry?.int("mediaId")?.let(unread::add) ?: run { whole = false } }
            }
            .distinctBy { it.remoteId }
        return AnimeList(entries, unread, whole)
    }

    /** [userId]'s anime list. */
    suspend fun animeList(userId: Int): AnimeList {
        val answer = ask(
            "query (\$userId: Int) { MediaListCollection(userId: \$userId, type: ANIME) { $LIST_FIELDS } } $MEDIA_FRAGMENT",
            vars { put("userId", userId) },
            auth = true,
        )
        return parseList(answer.data.obj("MediaListCollection"), answer.whole)
    }

    /** [userId]'s latest anime list activities, newest first (what AniList's own history shows). */
    suspend fun listActivities(userId: Int, page: Int = 1): List<RemoteActivity> {
        val data = query(
            "query (\$userId: Int, \$page: Int) { Page(page: \$page, perPage: 50) { activities(userId: \$userId, type: ANIME_LIST, sort: ID_DESC) { " +
                "... on ListActivity { id status progress createdAt media { ...media } } } } } $MEDIA_FRAGMENT",
            vars { put("userId", userId); put("page", page) },
            auth = true,
        )
        val items = data.obj("Page")?.get("activities") as? JsonArray ?: return emptyList()
        return items.mapNotNull { item ->
            val o = item.jsonObject
            val media = o.obj("media") ?: return@mapNotNull null
            RemoteActivity(
                id = o.int("id")?.toLong() ?: return@mapNotNull null,
                anime = parseMedia(media),
                status = o.string("status") ?: "",
                progress = o.string("progress")?.takeIf { it.isNotBlank() },
                createdAt = o.int("createdAt")?.toLong() ?: 0L,
            )
        }
    }

    /** Creates or updates the list entry for [entry]'s anime. */
    suspend fun save(entry: LibraryEntry): RemoteListEntry {
        val data = query(
            // scoreRaw is always out of 100; score would be read in the user's own format (5 stars, 3 smileys...).
            "mutation (\$mediaId: Int, \$status: MediaListStatus, \$progress: Int, \$scoreRaw: Int) { " +
                "SaveMediaListEntry(mediaId: \$mediaId, status: \$status, progress: \$progress, scoreRaw: \$scoreRaw) { " +
                "id status progress score(format: POINT_10_DECIMAL) updatedAt media { ...media } } } $MEDIA_FRAGMENT",
            vars {
                put("mediaId", entry.anilistId)
                put("status", entry.status.name)
                put("progress", entry.progress)
                // Local scores are AniList's POINT_10_DECIMAL (0-10).
                entry.score?.let { put("scoreRaw", (it * 10).roundToInt().coerceIn(0, 100)) }
            },
            auth = true,
        )
        return parseListEntry(data.obj("SaveMediaListEntry") ?: throw AniListException("Save failed"))
            ?: throw AniListException("Save failed")
    }

    suspend fun delete(remoteId: Long) {
        query(
            "mutation (\$id: Int) { DeleteMediaListEntry(id: \$id) { deleted } }",
            vars { put("id", remoteId) },
            auth = true,
        )
    }

    private fun parseRecommendations(m: JsonObject): List<Recommendation> =
        (m.obj("recommendations")?.get("nodes") as? JsonArray).orEmpty().mapNotNull { node ->
            val n = node.jsonObject
            val rec = n.obj("mediaRecommendation") ?: return@mapNotNull null
            if (rec.bool("isAdult") == true) return@mapNotNull null
            Recommendation(parseMedia(rec), n.int("rating") ?: 0)
        }

    // --- plumbing ---

    /** A page of media; [key] names it in the response cache (null: shared while in flight, never kept), [keep] as in [read]. */
    private suspend fun mediaPage(key: String?, q: String, variables: JsonObject, keep: Boolean = false): AnimePage =
        parsePage(if (key == null) read(q, variables, 0) else read(q, variables, BROWSE_TTL_MS, key, keep))

    private fun parsePage(data: JsonObject): AnimePage {
        val page = data.obj("Page") ?: return AnimePage(emptyList(), false)
        val items = (page["media"] as? JsonArray).orEmpty().map { parseMedia(it.jsonObject) }
        return AnimePage(items, page.obj("pageInfo")?.bool("hasNextPage") ?: false)
    }

    /**
     * A read anyone may make (no login needed, nothing about the user in it). The same read asked for again while
     * it's on its way waits for that answer instead of sending another (except the user's own behind a background one,
     * which the pacer holds back), and an answer younger than [maxAgeMs] is
     * reused. Abandoned by every caller (a search typed over), the request is cancelled. With [keep], the answer is
     * also kept on disk ([saved]) and reused from there after a restart.
     */
    private suspend fun read(
        q: String,
        variables: JsonObject,
        maxAgeMs: Long,
        key: String = q + variables,
        keep: Boolean = false,
    ): JsonObject {
        (if (keep && maxAgeMs > 0) recall(key, maxAgeMs) else cached(key, maxAgeMs))?.let { return it }
        val background = inBackground()
        val context = if (background) BackgroundRequests else EmptyCoroutineContext
        var slot = key
        val shared = synchronized(inFlight) {
            if (background && key !in inFlight) slot = "background#$key"
            val s = inFlight[slot] ?: Shared(
                scope.async(context, CoroutineStart.LAZY) {
                    query(q, variables).also {
                        if (maxAgeMs > 0) remember(key, it, keep) else if (keep) save(key, it)
                    }
                },
            ).also { s ->
                val name = slot
                inFlight[name] = s
                s.deferred.invokeOnCompletion { synchronized(inFlight) { inFlight.remove(name, s) } }
                s.deferred.start()
            }
            s.waiters++
            s
        }
        try {
            return shared.deferred.await()
        } finally {
            synchronized(inFlight) {
                if (--shared.waiters == 0 && !shared.deferred.isCompleted) {
                    inFlight.remove(slot, shared)
                    shared.deferred.cancel()
                }
            }
        }
    }

    private class Shared(val deferred: Deferred<JsonObject>) {
        var waiters = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val inFlight = HashMap<String, Shared>()

    /**
     * Background requests sent at once. A call the pacer holds back still takes one of OkHttp's 5 per host, and the
     * user's own must find one free.
     */
    private val backgroundSlots = Semaphore(2)
    private val responses = object : LinkedHashMap<String, Pair<Long, JsonObject>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, JsonObject>>) = size > CACHE_SIZE
    }

    /** Whether to ask for Discover's rows, and the library's pages, in one request; off once AniList refuses it. */
    @Volatile private var combineFeed = true
    @Volatile private var combineIds = true

    private fun cached(key: String, maxAgeMs: Long): JsonObject? {
        if (maxAgeMs <= 0) return null
        val now = clock()
        return synchronized(responses) { responses[key]?.takeIf { now - it.first in 0 until maxAgeMs }?.second }
    }

    private fun remember(key: String, data: JsonObject, keep: Boolean = false) {
        val now = clock()
        synchronized(responses) { responses[key] = now to data }
        if (keep) save(key, data)
    }

    /** [cached], after taking [key]'s answer from disk into memory (with its age) when memory has none. */
    private suspend fun recall(key: String, maxAgeMs: Long = 0): JsonObject? {
        if (saved != null && synchronized(responses) { key !in responses }) {
            withContext(Dispatchers.IO) { saved.read(fileKey(key)) }?.let { kept ->
                synchronized(responses) { responses.putIfAbsent(key, kept) }
            }
        }
        return cached(key, maxAgeMs)
    }

    /** Writes an answer to disk, without holding up whoever asked for it. */
    private fun save(key: String, data: JsonObject) {
        if (saved == null) return
        val now = clock()
        scope.launch(Dispatchers.IO) { saved.write(fileKey(key), now, data) }
    }

    /** Names [key]'s file: an answer kept by a version that asked for other fields isn't read by this one. */
    private fun fileKey(key: String) = "$key#$MEDIA_FRAGMENT"

    /** AniList refused the query itself (too complex, say), not the client or the moment (a 403): asking again won't help. */
    private fun isRejection(e: IOException) =
        e is AniListException && e !is AniListAuthException && e !is AniListRateLimitException && e.status != 403 && e.status in 400..499

    /** AniList couldn't finish the query this time: smaller ones may still get through. */
    private fun isTooMuch(e: IOException) = e is SocketTimeoutException || e is AniListException && e.status in 500..599

    internal suspend fun query(query: String, variables: JsonObject, auth: Boolean = false, token: String? = null): JsonObject =
        ask(query, variables, auth, token).data

    /** The [data] of an answer; it isn't [whole] when AniList reported an error with it, so parts of it may be missing. */
    private class Answer(val data: JsonObject, val whole: Boolean)

    private suspend fun ask(query: String, variables: JsonObject, auth: Boolean = false, token: String? = null): Answer {
        val stored = if (token == null) tokenProvider() else null
        val sent = token ?: stored
        if (auth && sent == null) throw AniListAuthException("Not logged in")
        return try {
            send(query, variables, sent)
        } catch (e: AniListAuthException) {
            // Reads work without a token, so a stored one AniList stopped accepting (revoked on the website, expired)
            // mustn't break browsing; the account screen asks to log in again when a sync fails.
            if (auth || stored == null) throw e
            send(query, variables, null)
        }
    }

    private suspend fun send(query: String, variables: JsonObject, token: String?): Answer {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString().toRequestBody(JSON)
        val request = Request.Builder().url(endpoint).post(body)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .priority(inBackground())
            .build()
        // Read and parsed off the caller's thread (see await): a whole AniList list is a big document.
        suspend fun fetch() = http.newCall(request).await { response -> parseResponse(response) }
        return if (inBackground()) backgroundSlots.withPermit { fetch() } else fetch()
    }

    private fun parseResponse(response: Response): Answer {
        val text = response.limitedString(MAX_ANSWER_BYTES)
        if (response.code == 429) {
            throw AniListRateLimitException(response.header("Retry-After")?.toLongOrNull() ?: 60)
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val errors = root?.get("errors") as? JsonArray
        val message = errors?.firstOrNull()?.jsonObject?.string("message")
        val status = errors?.firstOrNull()?.jsonObject?.int("status") ?: response.code
        if (response.code == 401 || message?.contains("Invalid token", ignoreCase = true) == true ||
            message == "Unauthorized."
        ) {
            throw AniListAuthException(message ?: "Unauthorized")
        }
        if (!response.isSuccessful || root == null) throw AniListException(message ?: "AniList error ${response.code}", status)
        if (message != null && root["data"].isNullish()) throw AniListException(message, status)
        val data = root.obj("data") ?: throw AniListException(message ?: "Empty response", status)
        return Answer(data, whole = errors.isNullOrEmpty())
    }

    internal fun parseListEntry(o: JsonObject): RemoteListEntry? {
        val anime = o.obj("media")?.takeIf { it.int("id") != null }?.let(::parseMedia) ?: return null
        val status = ListStatus.parse(o.string("status")) ?: return null
        return RemoteListEntry(
            remoteId = o.long("id") ?: return null,
            entry = LibraryEntry(
                anilistId = anime.id,
                status = status,
                progress = o.int("progress") ?: 0,
                score = o.double("score")?.takeIf { it > 0 },
                updatedAt = (o.long("updatedAt") ?: 0) * 1000,
            ),
            anime = anime,
        )
    }

    internal fun parseMedia(m: JsonObject): Anime {
        val title = m.obj("title")
        val cover = m.obj("coverImage")
        val next = m.obj("nextAiringEpisode")
        return Anime(
            id = m.int("id")!!,
            title = AnimeTitle(title?.string("romaji"), title?.string("english"), title?.string("native")),
            coverUrl = cover?.string("extraLarge") ?: cover?.string("large"),
            bannerUrl = m.string("bannerImage"),
            color = cover?.string("color"),
            description = m.string("description"),
            format = AnimeFormat.parse(m.string("format")),
            status = AiringStatus.parse(m.string("status")),
            episodes = m.int("episodes"),
            durationMinutes = m.int("duration"),
            season = m.string("season"),
            seasonYear = m.int("seasonYear"),
            genres = m.stringList("genres"),
            averageScore = m.int("averageScore"),
            malId = m.int("idMal"),
            nextAiringEpisode = next?.int("episode"),
            nextAiringAtEpochSec = next?.long("airingAt"),
        )
    }

    private inline fun vars(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(block)

    companion object {
        private val JSON = "application/json".toMediaType()

        /** Names the genre list in the response cache. */
        private const val GENRES_KEY = "genres"

        /** How long answers are reused: browse rows, the airing schedule, recommendations, genres. */
        internal const val BROWSE_TTL_MS = 10 * 60_000L
        internal const val AIRINGS_TTL_MS = 10 * 60_000L
        internal const val RECOMMENDATIONS_TTL_MS = 24 * 60 * 60_000L
        internal const val GENRES_TTL_MS = 24 * 60 * 60_000L

        /** Rows older than this aren't shown while new ones load: placeholders say less that's wrong. */
        internal const val SAVED_FEED_MAX_MS = 14 * 24 * 60 * 60_000L

        /** Answers kept in memory; a page of 30-50 shows is tens of kilobytes. */
        private const val CACHE_SIZE = 48

        /** Pages of 50 shows asked for in one library refresh request. */
        internal const val CHUNKS_PER_REQUEST = 4

        /** Most an answer may be. The longest is a whole list, about 2 KB a show. */
        private const val MAX_ANSWER_BYTES = 64L shl 20

        /** What's asked of a list collection. The show's id is there twice: `media` can be missing, or in a form Nagare can't read. */
        private const val LIST_FIELDS =
            "lists { entries { id mediaId status progress score(format: POINT_10_DECIMAL) updatedAt media { ...media } } }"

        internal const val MEDIA_FRAGMENT = "fragment media on Media { id idMal title { romaji english native } " +
            "coverImage { extraLarge large color } bannerImage description(asHtml: false) format status episodes " +
            "duration season seasonYear genres averageScore nextAiringEpisode { episode airingAt } }"
    }
}

private fun JsonElement?.isNullish() = this == null || this is JsonNull

