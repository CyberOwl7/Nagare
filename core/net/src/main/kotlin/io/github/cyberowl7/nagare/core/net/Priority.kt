package io.github.cyberowl7.nagare.core.net

import kotlinx.coroutines.withContext
import okhttp3.Request
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Marks requests made inside [background] as work nobody is looking at (widget and alert refreshes, syncs, a screen's
 * refresh of data it already shows). The request pacer lets them go only while there's room to spare, so what the
 * user just asked for (a search, a show page) never queues behind them.
 */
object BackgroundRequests : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<BackgroundRequests>
}

/** Runs [block] with its requests marked as background ones (see [BackgroundRequests]). */
suspend fun <T> background(block: suspend () -> T): T = withContext(BackgroundRequests) { block() }

/** Whether requests made from the calling coroutine are background ones. */
suspend fun inBackground(): Boolean = coroutineContext[BackgroundRequests.Key] != null

/** The tag that carries a request's priority to the pacer (OkHttp interceptors can't see coroutines). */
enum class RequestPriority { BACKGROUND }

/** Tags the request as a background one when [background] is true. */
fun Request.Builder.priority(background: Boolean): Request.Builder =
    if (background) tag(RequestPriority::class.java, RequestPriority.BACKGROUND) else this

val Request.isBackground: Boolean get() = tag(RequestPriority::class.java) == RequestPriority.BACKGROUND
