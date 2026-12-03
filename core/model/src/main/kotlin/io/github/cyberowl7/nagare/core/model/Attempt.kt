package io.github.cyberowl7.nagare.core.model

import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] for coroutine code: an exception becomes [Result.failure], but cancellation is rethrown, so a
 * cancelled caller stays cancelled (plain `runCatching` would swallow it). Inline, so [block] may suspend.
 */
inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
