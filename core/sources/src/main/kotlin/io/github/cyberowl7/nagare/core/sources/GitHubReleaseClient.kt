package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.MAX_BODY_BYTES
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.limitedString
import io.github.cyberowl7.nagare.core.net.bool
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Nagare's newest published release on GitHub. */
data class LatestRelease(
    /** The tag, e.g. "v0.7.20". */
    val tag: String,
    /** The release page, where the APK and its notes are. */
    val pageUrl: String,
    /** The APK's direct download, when the release has one. */
    val apkUrl: String?,
    /** The release notes (Markdown), possibly empty. */
    val notes: String,
)

/** Reads the newest release of Nagare from GitHub's API (no login; 60 requests an hour per address is plenty). */
class GitHubReleaseClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://api.github.com/".toHttpUrl(),
    private val repo: String = "CyberOwl7/Nagare",
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the repository has no published release yet. */
    suspend fun latest(): LatestRelease? {
        val url = base.newBuilder().addPathSegments("repos/$repo/releases/latest").build()
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .build()
        return http.newCall(request).await { response ->
            if (response.code == 404) return@await null
            if (!response.isSuccessful) throw HttpException(response.code, "GitHub: HTTP ${response.code}")
            parse(response.limitedString(MAX_BODY_BYTES))
        }
    }

    internal fun parse(body: String): LatestRelease? {
        val o = json.parseToJsonElement(body).jsonObject
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.string("tag_name") ?: return null
        val page = o.string("html_url") ?: return null
        val apk = (o["assets"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.string("name")?.endsWith(".apk", ignoreCase = true) == true }
            ?.string("browser_download_url")
        return LatestRelease(tag, page, apk, o.string("body").orEmpty())
    }
}
