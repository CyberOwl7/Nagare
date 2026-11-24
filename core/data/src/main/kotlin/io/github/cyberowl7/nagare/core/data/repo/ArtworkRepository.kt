package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.sources.TmdbClient
import javax.inject.Inject
import javax.inject.Singleton

/** Extra artwork beyond AniList's covers and banners. Only TMDB backdrops so far, and only with a user key. */
@Singleton
class ArtworkRepository @Inject constructor(
    private val tmdb: TmdbClient,
    private val settings: SettingsRepository,
) {
    /** A TMDB backdrop for [mapping], or null without a TMDB key, a match, or a connection. */
    suspend fun backdrop(mapping: IdMapping?): String? {
        val key = settings.current().tmdbApiKey
        if (key.isBlank() || mapping == null) return null
        return try {
            tmdb.backdrop(mapping, key)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }
}
