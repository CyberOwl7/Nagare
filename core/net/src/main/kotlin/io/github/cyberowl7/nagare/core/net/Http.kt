package io.github.cyberowl7.nagare.core.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

/**
 * Runs the call and [read]s its response, both on OkHttp's threads, never the caller's: that's often the main thread,
 * where reading a socket throws (NetworkOnMainThreadException) or blocks the UI. Cancelling the coroutine cancels the
 * call, also while the body is still being read, so timeouts apply to slow bodies too.
 */
suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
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

class HttpException(val code: Int, message: String) : IOException(message)

/** GETs [url] with Nagare's User-Agent and returns the body; a non-2xx status throws [HttpException]. */
suspend fun OkHttpClient.getString(url: HttpUrl): String {
    val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).priority(inBackground()).build()
    return newCall(request).await { response ->
        if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} from ${url.host}")
        response.limitedString(MAX_BODY_BYTES)
    }
}

/**
 * The most a JSON answer may be. Stremio addons are third-party (or on the home network) and a wrong URL can point
 * at a video or an endless stream; reading that whole into memory ran the app out of memory, which no catch stops.
 */
const val MAX_BODY_BYTES = 16L shl 20

/** The body as text, throwing an [IOException] once it passes [maxBytes] instead of reading it all into memory. */
fun Response.limitedString(maxBytes: Long): String {
    val declared = body.contentLength()
    if (declared > maxBytes) throw IOException("Response from ${request.url.host} is too large ($declared bytes)")
    val source = body.source()
    if (source.request(maxBytes + 1)) throw IOException("Response from ${request.url.host} is too large")
    // All of it is buffered now; string() also takes a byte order mark into account.
    return body.string()
}

const val USER_AGENT = "Nagare (Android; +https://github.com/CyberOwl7/Nagare)"

/**
 * Adds Nagare's User-Agent to every request that doesn't set its own, so hosts (AniList above all, which may throttle
 * anonymous clients) can tell Nagare's traffic apart. Requests that name their own User-Agent keep it.
 */
object UserAgentInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("User-Agent") != null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("User-Agent", USER_AGENT).build())
    }
}
