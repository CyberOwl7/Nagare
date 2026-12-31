package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What [read] gives for each item, at most [atOnce] at a time and in order; those that fail are left out. */
internal suspend fun <T, R : Any> inParallel(items: List<T>, atOnce: Int, read: suspend (T) -> R?): List<R> = coroutineScope {
    val gate = Semaphore(atOnce)
    items.map { item -> async { gate.withPermit { attempt { read(item) }.getOrNull() } } }.awaitAll().filterNotNull()
}
