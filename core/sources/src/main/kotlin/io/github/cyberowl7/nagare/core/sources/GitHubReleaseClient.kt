package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.MAX_BODY_BYTES
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.limitedString
import io.github.cyberowl7.nagare.core.net.bool
import io.github.cyberowl7.nagare.core.net.long
import io.github.cyberowl7.nagare.core.net.objects
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest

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
    /** The APK's size in bytes, when GitHub says. */
    val apkSize: Long? = null,
    /** The APK's SHA-256 in lowercase hex, when GitHub says. */
    val apkSha256: String? = null,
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

    /**
     * Downloads the release's APK to [target], which only ever appears complete and checked against the size and SHA-256
     * GitHub gave; without a SHA-256 to check by, nothing is downloaded. [onProgress] gets 0..1, or null while the size isn't known.
     */
    suspend fun download(release: LatestRelease, target: File, onProgress: (Float?) -> Unit = {}) {
        val url = release.apkUrl ?: throw IOException("This release has no APK")
        val sha256 = release.apkSha256 ?: throw IOException("GitHub gave no checksum for this release")
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .cacheControl(CacheControl.Builder().noStore().build())
            .build()
        http.newCall(request).await { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "GitHub: HTTP ${response.code}")
            save(response, release.apkSize, sha256, target, onProgress)
        }
    }

    /** Whether [file] is [release]'s APK, whole. False when GitHub gave no SHA-256 to tell by. */
    fun isComplete(file: File, release: LatestRelease): Boolean {
        val expected = release.apkSha256 ?: return false
        if (!file.isFile || (release.apkSize != null && file.length() != release.apkSize)) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.hex() == expected
    }

    private fun save(response: Response, apkSize: Long?, sha256: String, target: File, onProgress: (Float?) -> Unit) {
        val dir = target.absoluteFile.parentFile!!.apply { mkdirs() }
        // A name of its own: a cancelled download may still be writing its last bytes when the next one starts.
        val part = File.createTempFile("update", PART_SUFFIX, dir)
        try {
            val size = apkSize ?: response.body.contentLength().takeIf { it > 0 }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var shown = -1
            part.outputStream().use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    done += n
                    if (size != null && done > size) throw IOException("The download is larger than it should be")
                    val percent = size?.let { (done * 100 / it).toInt() } ?: 0
                    if (percent != shown) {
                        shown = percent
                        onProgress(size?.let { percent / 100f })
                    }
                }
            }
            if (size != null && done != size) throw IOException("The download stopped early")
            if (digest.hex() != sha256) throw IOException("The download is damaged")
            target.delete()
            if (!part.renameTo(target)) throw IOException("Couldn't save the download")
        } finally {
            part.delete()
        }
    }

    private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }

    internal fun parse(body: String): LatestRelease? {
        val o = json.parseToJsonElement(body).jsonObject
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.string("tag_name") ?: return null
        val page = o.string("html_url") ?: return null
        val apk = o.objects("assets")
            .firstOrNull { it.string("name")?.endsWith(".apk", ignoreCase = true) == true }
        val sha256 = apk?.string("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
        return LatestRelease(tag, page, apk?.string("browser_download_url"), o.string("body").orEmpty(), apk?.long("size"), sha256)
    }

    companion object {
        /** What an unfinished download's file name ends in. */
        const val PART_SUFFIX = ".part"
        private const val BUFFER = 64 * 1024
    }
}
