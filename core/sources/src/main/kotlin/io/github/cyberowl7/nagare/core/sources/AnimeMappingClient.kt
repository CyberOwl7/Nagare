package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.getString
import io.github.cyberowl7.nagare.core.net.intLike
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

data class AnimeMetadata(
    val mapping: IdMapping,
    val episodes: List<Episode>,
    /** False when one of the sources couldn't be reached and an answer of its is missing: worth asking again soon. */
    val complete: Boolean = true,
    /** The show's title logo (a "clear logo", the name drawn in the show's own lettering), if TheTVDB has one. */
    val logoUrl: String? = null,
    /** A wide background picture of the show. */
    val fanartUrl: String? = null,
)

/** What AniDB calls an episode of an AniList entry, to look its subtitles up by ([AnimeToshoClient]). */
data class AnidbEpisode(
    val animeId: Int?,
    val id: Int?,
    /** The numbers a file may give it: its place in the entry, in the season, and in the whole show. */
    val numbers: Set<Int>,
)

/**
 * Resolves the ids addons need (Kitsu, IMDb) and per-episode metadata for an AniList entry.
 *
 * Primary source is ani.zip; when it has no Kitsu id, Kitsu's own mapping API is asked by MAL or AniList id.
 */
class AnimeMappingClient(
    private val http: OkHttpClient,
    private val aniZipBase: HttpUrl = "https://api.ani.zip/".toHttpUrl(),
    private val kitsuBase: HttpUrl = "https://kitsu.app/api/edge/".toHttpUrl(),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Throws when neither source had an answer and one couldn't be reached, so that callers keep the ids they have instead of caching none
     * (offline, the result would otherwise be an empty mapping that looks like a real answer).
     */
    suspend fun fetch(anilistId: Int, malId: Int?): AnimeMetadata {
        // "No such entry" (404) is an answer; anything else means ani.zip couldn't be asked.
        var aniZipError: Exception? = null
        val aniZip = try {
            fetchAniZip(anilistId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is HttpException || e.code != 404) aniZipError = e
            null
        }
        var mapping = aniZip?.mapping ?: IdMapping(anilistId = anilistId, malId = malId)
        if (mapping.malId == null && malId != null) mapping = mapping.copy(malId = malId)
        var kitsuError: Throwable? = null
        if (mapping.kitsuId == null) {
            // By MAL id first, then by AniList id, also when the first lookup fails rather than finds nothing.
            val asked = listOfNotNull(mapping.malId?.let { "myanimelist/anime" to it }, "anilist/anime" to anilistId)
            for ((site, id) in asked) {
                val kitsu = attempt { kitsuIdFor(site, id) }.onFailure { kitsuError = it }.getOrNull() ?: continue
                mapping = mapping.copy(kitsuId = kitsu)
                kitsuError = null
                break
            }
        }
        if (aniZipError != null && mapping.kitsuId == null) throw aniZipError
        if (aniZip == null) kitsuError?.let { throw it }
        return AnimeMetadata(
            mapping, aniZip?.episodes ?: emptyList(), complete = aniZipError == null && kitsuError == null,
            logoUrl = aniZip?.logoUrl, fanartUrl = aniZip?.fanartUrl,
        )
    }

    internal suspend fun fetchAniZip(anilistId: Int): AnimeMetadata {
        return parseAniZip(anilistId, json.parseToJsonElement(get(aniZipUrl(anilistId))).jsonObject)
    }

    /** Null when ani.zip doesn't know the show. */
    suspend fun anidbEpisode(anilistId: Int, episode: Int): AnidbEpisode? {
        val root = try {
            json.parseToJsonElement(get(aniZipUrl(anilistId))).jsonObject
        } catch (e: HttpException) {
            if (e.code == 404) return null
            throw e
        }
        val e = (root["episodes"] as? JsonObject)?.get("$episode") as? JsonObject
        return AnidbEpisode(
            animeId = (root["mappings"] as? JsonObject)?.intLike("anidb_id"),
            id = e?.intLike("anidbEid"),
            numbers = setOfNotNull(episode, e?.intLike("episodeNumber"), e?.intLike("absoluteEpisodeNumber")),
        )
    }

    private fun aniZipUrl(anilistId: Int): HttpUrl =
        aniZipBase.newBuilder().addPathSegment("mappings").addQueryParameter("anilist_id", "$anilistId").build()

    internal fun parseAniZip(anilistId: Int, root: JsonObject): AnimeMetadata {
        val m = root["mappings"] as? JsonObject
        val mapping = IdMapping(
            anilistId = anilistId,
            kitsuId = m?.intLike("kitsu_id"),
            malId = m?.intLike("mal_id"),
            imdbId = m?.string("imdb_id")?.takeIf { it.startsWith("tt") },
            tvdbId = m?.intLike("thetvdb_id"),
        )
        val episodes = (root["episodes"] as? JsonObject)?.mapNotNull { (key, value) ->
            val number = key.toIntOrNull() ?: return@mapNotNull null // skip specials ("S1", ...)
            val e = value as? JsonObject ?: return@mapNotNull null
            val titles = e["title"] as? JsonObject
            Episode(
                number = number,
                title = titles?.string("en") ?: titles?.string("x-jat") ?: titles?.string("ja"),
                overview = e.string("overview") ?: e.string("summary"),
                thumbnailUrl = e.string("image"),
                airDate = e.string("airDate") ?: e.string("airdate"),
                runtimeMinutes = e.intLike("runtime") ?: e.intLike("length"),
                seasonNumber = e.intLike("seasonNumber"),
                seasonEpisode = e.intLike("episodeNumber"),
            )
        }?.sortedBy { it.number } ?: emptyList()
        val images = (root["images"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        fun image(type: String) = images.firstOrNull { it.string("coverType").equals(type, ignoreCase = true) }?.string("url")
            ?.takeIf { it.startsWith("https://") && "/blank/" !in it }
        // TheTVDB sometimes files a square icon as the logo; only a real one reads as the show's name.
        val logo = image("Clearlogo")?.takeIf { "/icons/" !in it }
        return AnimeMetadata(mapping, episodes, logoUrl = logo, fanartUrl = image("Fanart"))
    }

    internal suspend fun kitsuIdFor(externalSite: String, externalId: Int): Int? {
        val url = kitsuBase.newBuilder().addPathSegment("mappings")
            .addQueryParameter("filter[externalSite]", externalSite)
            .addQueryParameter("filter[externalId]", "$externalId")
            .addQueryParameter("include", "item")
            .build()
        val root = json.parseToJsonElement(get(url)).jsonObject
        val data = root["data"] as? JsonArray ?: return null
        val first = data.firstOrNull() as? JsonObject ?: return null
        val item = ((first["relationships"] as? JsonObject)?.get("item") as? JsonObject)?.get("data") as? JsonObject
        return item?.string("id")?.toIntOrNull()
    }

    private suspend fun get(url: HttpUrl): String = http.getString(url)
}
