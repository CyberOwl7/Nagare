package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.model.SkipType
import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.MAX_BODY_BYTES
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.limitedString
import io.github.cyberowl7.nagare.core.net.double
import io.github.cyberowl7.nagare.core.net.obj
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Opening and ending times submitted by viewers to AniSkip (api.aniskip.com), by MyAnimeList id and episode.
 * Answers, including "nothing known", are kept for the session.
 */
class AniSkipClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://api.aniskip.com/v2/".toHttpUrl(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()

    /** [durationMs] (0 if unknown) lets AniSkip pick the times submitted for a release of the same length. */
    suspend fun skipTimes(malId: Int, episode: Int, durationMs: Long): List<SkipSegment> {
        val key = "$malId:$episode:${durationMs / 1000}"
        cache[key]?.let { return it }
        val url = base.newBuilder()
            .addPathSegments("skip-times/$malId/$episode")
            .apply { TYPES.keys.forEach { addQueryParameter("types", it) } }
            .addQueryParameter("episodeLength", (durationMs / 1000).toString())
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val segments = http.newCall(request).await { response ->
            // 404 is AniSkip's "no skip times for this episode".
            if (response.code == 404) return@await emptyList()
            if (!response.isSuccessful) throw HttpException(response.code, "AniSkip: HTTP ${response.code}")
            parse(response.limitedString(MAX_BODY_BYTES))
        }
        cache[key] = segments
        return segments
    }

    internal fun parse(body: String): List<SkipSegment> {
        val root = json.parseToJsonElement(body).jsonObject
        val results = root["results"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        return results.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val type = TYPES[o.string("skipType")] ?: return@mapNotNull null
            val interval = o.obj("interval") ?: return@mapNotNull null
            val start = interval.double("startTime") ?: return@mapNotNull null
            val end = interval.double("endTime") ?: return@mapNotNull null
            SkipSegment(type, (start * 1000).toLong(), (end * 1000).toLong()).takeIf { it.endMs > it.startMs }
        }.sortedBy { it.startMs }
    }

    private companion object {
        val TYPES = linkedMapOf(
            "op" to SkipType.OPENING,
            "mixed-op" to SkipType.OPENING,
            "ed" to SkipType.ENDING,
            "mixed-ed" to SkipType.ENDING,
            "recap" to SkipType.RECAP,
        )
    }
}
