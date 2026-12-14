package io.github.cyberowl7.nagare.player

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.model.ShowPlayback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The player's choices per show ([ShowPlayback]: audio and subtitle tracks, subtitles off, subtitle delay per release),
 * in a small JSON file. Only choices the user made in the player are kept, never the automatic picks.
 */
@Singleton
class ShowPlaybackStore @Inject constructor(@param:ApplicationContext context: Context) {
    private val file = File(context.filesDir, "show-playback.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(Int.serializer(), ShowPlayback.serializer())
    private val mutex = Mutex()
    private var cache: Map<Int, ShowPlayback>? = null

    suspend fun get(anilistId: Int): ShowPlayback = mutex.withLock { load()[anilistId] } ?: ShowPlayback()

    suspend fun update(anilistId: Int, edit: (ShowPlayback) -> ShowPlayback) {
        mutex.withLock {
            val all = load()
            val before = all[anilistId] ?: ShowPlayback()
            val after = edit(before).copy(updatedAt = System.currentTimeMillis())
            if (after.copy(updatedAt = 0) == before.copy(updatedAt = 0)) return
            // The most recently changed shows, so the file stays small.
            val kept = (all + (anilistId to after)).entries.sortedByDescending { it.value.updatedAt }.take(MAX_SHOWS).associate { it.key to it.value }
            cache = kept
            withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(file.path + ".tmp")
                    tmp.writeText(json.encodeToString(serializer, kept))
                    // Replaces the old file in one step; File.renameTo won't replace one on every platform (Windows).
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                }
            }
        }
    }

    private suspend fun load(): Map<Int, ShowPlayback> = cache ?: withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyMap())
    }.also { cache = it }

    private companion object {
        const val MAX_SHOWS = 500
    }
}
