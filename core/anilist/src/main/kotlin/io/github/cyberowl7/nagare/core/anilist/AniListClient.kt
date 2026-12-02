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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/** [status] is the HTTP status AniList gave for the error (GraphQL errors carry their own), when known. */
open class AniListException(message: String, val status: Int? = null) : IOException(message)

/** The token is missing, expired or revoked: the user must log in again. */
class AniListAuthException(message: String) : AniListException(message)

/** AniList allows ~90 requests/minute (less while degraded); wait [retryAfterSec] before retrying. */
class AniListRateLimitException(val retryAfterSec: Long) : AniListException("Rate limited by AniList")

/** An episode that aired (or airs) at [airingAtSec], from AniList's airing schedule. */
data class AiredEpisode(val anime: Anime, val episode: Int, val airingAtSec: Long)

data class Viewer(val id: Int, val name: String, val avatarUrl: String?)

/** A list entry as stored on AniList, with the media it belongs to. */
data class RemoteListEntry(val remoteId: Long, val entry: LibraryEntry, val anime: Anime)

/** Someone's anime list, read by user name. */
data class UserAnimeList(val user: Viewer, val entries: List<RemoteListEntry>)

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
 */
class AniListClient(
    private val http: OkHttpClient,
    private val tokenProvider: suspend () -> String?,
    private val endpoint: HttpUrl = "https://graphql.anilist.co/".toHttpUrl(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun trending(page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page) },
    )

    suspend fun seasonal(season: Season, year: Int, page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int, \$season: MediaSeason, \$year: Int) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, season: \$season, seasonYear: \$year, sort: POPULARITY_DESC, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page); put("season", season.name); put("year", year) },
    )

    suspend fun currentSeason(page: Int = 1): AnimePage {
        val (season, year) = Season.of(LocalDate.now(ZoneOffset.UTC))
        return seasonal(season, year, page)
    }

    suspend fun popular(page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, sort: POPULARITY_DESC, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page) },
    )

    suspend fun search(query: String, page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int, \$search: String) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, search: \$search, sort: SEARCH_MATCH, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page); put("search", query) },
    )

    suspend fun nextSeason(page: Int = 1): AnimePage {
        val (season, year) = Season.next(LocalDate.now(ZoneOffset.UTC))
        return seasonal(season, year, page)
    }

    /** Highest rated, among shows enough people have seen for the score to mean something. */
    suspend fun topRated(page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, sort: SCORE_DESC, popularity_greater: 20000, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page) },
    )

    suspend fun byGenre(genre: String, page: Int = 1): AnimePage = mediaPage(
        "query (\$page: Int, \$genre: String) { Page(page: \$page, perPage: 30) { pageInfo { hasNextPage } " +
            "media(type: ANIME, genre: \$genre, sort: POPULARITY_DESC, isAdult: false) { ...media } } } $MEDIA_FRAGMENT",
        vars { put("page", page); put("genre", genre) },
    )

    /** AniList's genre names, for browsing. */
    suspend fun genres(): List<String> {
        val data = query("query { GenreCollection }", JsonObject(emptyMap()))
        return (data["GenreCollection"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .filter { it != "Hentai" }
    }

    /**
     * Fresh data (airing schedule, episode counts) for many anime at once, e.g. the whole library. Pages of 50 are
     * fetched a few at a time, not all at once, to stay clear of AniList's burst limit.
     */
    suspend fun byIds(ids: List<Int>): List<Anime> = coroutineScope {
        val gate = Semaphore(4)
        ids.distinct().chunked(50).map { chunk ->
            async {
                gate.withPermit {
                    mediaPage(
                        "query (\$ids: [Int]) { Page(perPage: 50) { pageInfo { hasNextPage } " +
                            "media(id_in: \$ids, type: ANIME) { ...media } } } $MEDIA_FRAGMENT",
                        vars { putJsonArray("ids") { chunk.forEach { add(JsonPrimitive(it)) } } },
                    ).items
                }
            }
        }.awaitAll().flatten()
    }

    /**
     * Episodes of the shows [ids] airing between [fromSec] and [toSec], oldest first, a page of 50 at a time (at most
     * [maxPages] pages, so a big library can't run up AniList's rate limit). Fetched newest first, so when the pages run
     * out it's the oldest airings that are left out, not the recent ones next to the upcoming schedule.
     */
    suspend fun airedBetween(ids: List<Int>, fromSec: Long, toSec: Long, maxPages: Int = 4): List<AiredEpisode> {
        if (ids.isEmpty()) return emptyList()
        val out = mutableListOf<AiredEpisode>()
        for (page in 1..maxPages) {
            val data = query(
                "query (\$ids: [Int], \$from: Int, \$to: Int, \$page: Int) { Page(page: \$page, perPage: 50) { " +
                    "pageInfo { hasNextPage } airingSchedules(mediaId_in: \$ids, airingAt_greater: \$from, " +
                    "airingAt_lesser: \$to, sort: TIME_DESC) { episode airingAt media { ...media } } } } $MEDIA_FRAGMENT",
                vars {
                    putJsonArray("ids") { ids.distinct().forEach { add(JsonPrimitive(it)) } }
                    put("from", fromSec)
                    put("to", toSec)
                    put("page", page)
                },
            ).obj("Page") ?: break
            scheduleItems(data).forEach { o ->
                val media = o.obj("media") ?: return@forEach
                val episode = o.int("episode") ?: return@forEach
                val at = o.long("airingAt") ?: return@forEach
                out += AiredEpisode(parseMedia(media), episode, at)
            }
            if (data.obj("pageInfo")?.bool("hasNextPage") != true) break
        }
        return out.asReversed()
    }

    private fun scheduleItems(page: JsonObject): List<JsonObject> =
        (page["airingSchedules"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** The show page: [anime] plus related anime (seasons, movies, side stories), recommendations and studios. */
    suspend fun details(id: Int): AnimeDetails {
        val data = query(
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { ...media " +
                "relations { edges { relationType(version: 2) node { type isAdult ...media } } } " +
                "recommendations(perPage: 15, sort: RATING_DESC) { nodes { rating mediaRecommendation { isAdult ...media } } } " +
                "studios(isMain: true) { nodes { name } } } } $MEDIA_FRAGMENT",
            vars { put("id", id) },
        )
        val m = data.obj("Media") ?: throw AniListException("Anime $id not found")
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
        val data = query(
            "query (\$ids: [Int]) { Page(perPage: 25) { media(id_in: \$ids, type: ANIME) { id " +
                "recommendations(perPage: 10, sort: RATING_DESC) { nodes { rating mediaRecommendation { isAdult ...media } } } } } } " +
                MEDIA_FRAGMENT,
            vars { putJsonArray("ids") { ids.distinct().take(25).forEach { add(JsonPrimitive(it)) } } },
        )
        return (data.obj("Page")?.get("media") as? JsonArray).orEmpty().associate { item ->
            val o = item.jsonObject
            o.int("id")!! to parseRecommendations(o)
        }
    }

    suspend fun anime(id: Int): Anime {
        val data = query(
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { ...media } } $MEDIA_FRAGMENT",
            vars { put("id", id) },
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
        val data = try {
            query(
                "query (\$name: String) { MediaListCollection(userName: \$name, type: ANIME) { user { id name avatar { medium } } " +
                    "lists { entries { id status progress score(format: POINT_10_DECIMAL) updatedAt media { ...media } } } } } $MEDIA_FRAGMENT",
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
        val collection = data.obj("MediaListCollection") ?: throw AniListException("There's no AniList user called $userName")
        val user = collection.obj("user")?.let(::parseUser) ?: Viewer(-1, userName, null)
        val entries = (collection["lists"] as? JsonArray).orEmpty()
            .flatMap { (it.jsonObject["entries"] as? JsonArray).orEmpty() }
            .mapNotNull { parseListEntry(it.jsonObject) }
            .distinctBy { it.remoteId }
        return UserAnimeList(user, entries)
    }

    private fun parseUser(v: JsonObject) = Viewer(v.int("id")!!, v.string("name") ?: "?", v.obj("avatar")?.string("medium"))

    /** All anime list entries of [userId], across custom lists, de-duplicated. */
    suspend fun animeList(userId: Int): List<RemoteListEntry> {
        val data = query(
            "query (\$userId: Int) { MediaListCollection(userId: \$userId, type: ANIME) { lists { entries { " +
                "id status progress score(format: POINT_10_DECIMAL) updatedAt media { ...media } } } } } $MEDIA_FRAGMENT",
            vars { put("userId", userId) },
            auth = true,
        )
        val lists = data.obj("MediaListCollection")?.get("lists") as? JsonArray ?: return emptyList()
        return lists.flatMap { (it.jsonObject["entries"] as? JsonArray).orEmpty() }
            .mapNotNull { parseListEntry(it.jsonObject) }
            .distinctBy { it.remoteId }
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

    private suspend fun mediaPage(q: String, variables: JsonObject): AnimePage {
        val page = query(q, variables).obj("Page") ?: return AnimePage(emptyList(), false)
        val items = (page["media"] as? JsonArray).orEmpty().map { parseMedia(it.jsonObject) }
        return AnimePage(items, page.obj("pageInfo")?.bool("hasNextPage") ?: false)
    }

    internal suspend fun query(query: String, variables: JsonObject, auth: Boolean = false, token: String? = null): JsonObject {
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

    private suspend fun send(query: String, variables: JsonObject, token: String?): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString().toRequestBody(JSON)
        val request = Request.Builder().url(endpoint).post(body)
            .header("Accept", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        // Read and parsed off the caller's thread (see await): a whole AniList list is a big document.
        return http.newCall(request).await { response -> parseResponse(response) }
    }

    private fun parseResponse(response: Response): JsonObject {
        val text = response.body.string()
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
        return root.obj("data") ?: throw AniListException(message ?: "Empty response", status)
    }

    internal fun parseListEntry(o: JsonObject): RemoteListEntry? {
        val anime = o.obj("media")?.let(::parseMedia) ?: return null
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
            genres = (m["genres"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            averageScore = m.int("averageScore"),
            malId = m.int("idMal"),
            nextAiringEpisode = next?.int("episode"),
            nextAiringAtEpochSec = next?.long("airingAt"),
        )
    }

    private inline fun vars(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(block)

    companion object {
        private val JSON = "application/json".toMediaType()

        internal const val MEDIA_FRAGMENT = "fragment media on Media { id idMal title { romaji english native } " +
            "coverImage { extraLarge large color } bannerImage description(asHtml: false) format status episodes " +
            "duration season seasonYear genres averageScore nextAiringEpisode { episode airingAt } }"
    }
}

private fun JsonElement?.isNullish() = this == null || this is JsonNull

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

/**
 * Runs the call and [read]s its response on OkHttp's threads, not the caller's (often the main thread, where reading
 * a socket throws). Cancelling the coroutine cancels the call, also while the body is still being read.
 */
private suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            val result = runCatching { response.use(read) }
            if (cont.isActive) cont.resumeWith(result)
        }

        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    })
}
