package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.IdMapping
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class AnimeMetadata(val mapping: IdMapping, val episodes: List<Episode>)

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

    suspend fun fetch(anilistId: Int, malId: Int?): AnimeMetadata {
        val aniZip = runCatching { fetchAniZip(anilistId) }.getOrNull()
        var mapping = aniZip?.mapping ?: IdMapping(anilistId = anilistId, malId = malId)
        if (mapping.malId == null && malId != null) mapping = mapping.copy(malId = malId)
        if (mapping.kitsuId == null) {
            val kitsu = runCatching {
                mapping.malId?.let { kitsuIdFor("myanimelist/anime", it) } ?: kitsuIdFor("anilist/anime", anilistId)
            }.getOrNull()
            if (kitsu != null) mapping = mapping.copy(kitsuId = kitsu)
        }
        return AnimeMetadata(mapping, aniZip?.episodes ?: emptyList())
    }

    internal suspend fun fetchAniZip(anilistId: Int): AnimeMetadata {
        val url = aniZipBase.newBuilder().addPathSegment("mappings").addQueryParameter("anilist_id", "$anilistId").build()
        return parseAniZip(anilistId, json.parseToJsonElement(get(url)).jsonObject)
    }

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
        return AnimeMetadata(mapping, episodes)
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

    private suspend fun get(url: HttpUrl): String {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} from ${url.host}")
            return response.body.string()
        }
    }
}

private fun JsonObject.intLike(key: String): Int? {
    val p = this[key] as? JsonPrimitive ?: return null
    return p.intOrNull ?: p.contentOrNull?.toIntOrNull()
}
