package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.MAX_BODY_BYTES
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.limitedString
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Optional higher-resolution artwork from TMDB, used only when the user enters their own (free) API key. Looks the
 * show up by its TVDB or IMDb id from ani.zip, so no title matching is involved.
 */
class TmdbClient(
    private val http: OkHttpClient,
    private val apiBase: HttpUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
    private val imageBase: String = "https://image.tmdb.org/t/p/",
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, String>()

    /**
     * A landscape backdrop for [mapping], or null when TMDB has none. [apiKey] is either a v3 API key or a v4 read
     * access token (a JWT, starting with "eyJ").
     */
    suspend fun backdrop(mapping: IdMapping, apiKey: String): String? {
        val lookups = listOfNotNull(
            mapping.tvdbId?.let { "$it" to "tvdb_id" },
            mapping.imdbId?.let { it to "imdb_id" },
        )
        for ((id, source) in lookups) {
            val key = "$source:$id"
            // A cached miss ("") moves on to the next id, as it did the first time.
            cache[key]?.let { cached -> if (cached.isNotEmpty()) return cached else continue }
            val path = find(id, source, apiKey)
            cache[key] = path?.let { imageBase + "w1280" + it } ?: ""
            if (path != null) return cache[key]
        }
        return null
    }

    private suspend fun find(id: String, source: String, apiKey: String): String? {
        val token = apiKey.trim()
        val url = apiBase.newBuilder().addPathSegment("find").addPathSegment(id)
            .addQueryParameter("external_source", source)
            .apply { if (!token.startsWith("eyJ")) addQueryParameter("api_key", token) }
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .apply { if (token.startsWith("eyJ")) header("Authorization", "Bearer $token") }
            .build()
        val root = http.newCall(request).await { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} from TMDB")
            json.parseToJsonElement(response.limitedString(MAX_BODY_BYTES)).jsonObject
        }
        return listOf("tv_results", "movie_results").firstNotNullOfOrNull { list ->
            (root[list] as? JsonArray)?.firstOrNull()?.jsonObject?.backdrop()
        }
    }

    private fun JsonObject.backdrop(): String? = string("backdrop_path")?.takeIf { it.startsWith("/") }
}
