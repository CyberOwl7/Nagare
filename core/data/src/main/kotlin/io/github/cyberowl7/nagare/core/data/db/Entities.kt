package io.github.cyberowl7.nagare.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.RoomWarnings
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.WatchEvent
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.ListStatus

/** Cached AniList metadata plus the id mapping, so the library and history work offline. */
@Entity(tableName = "anime")
data class AnimeEntity(
    @PrimaryKey val id: Int,
    val titleRomaji: String?,
    val titleEnglish: String?,
    val titleNative: String?,
    val coverUrl: String?,
    val bannerUrl: String?,
    val color: String?,
    val description: String?,
    val format: String,
    val status: String,
    val episodes: Int?,
    val durationMinutes: Int?,
    val season: String?,
    val seasonYear: Int?,
    val genres: String,
    val averageScore: Int?,
    val malId: Int?,
    val nextAiringEpisode: Int?,
    val nextAiringAtEpochSec: Long?,
    val kitsuId: Int? = null,
    val imdbId: String? = null,
    val tvdbId: Int? = null,
    /** When the id mapping and episode list were last fetched; 0 = never. */
    val mappingFetchedAt: Long = 0,
    val updatedAt: Long,
    /** The show's title logo and a wide background image (ani.zip, from TheTVDB), fetched with the mapping. */
    val logoUrl: String? = null,
    val fanartUrl: String? = null,
) {
    fun toModel() = Anime(
        id = id,
        title = AnimeTitle(titleRomaji, titleEnglish, titleNative),
        coverUrl = coverUrl,
        bannerUrl = bannerUrl,
        color = color,
        description = description,
        format = AnimeFormat.parse(format),
        status = AiringStatus.parse(status),
        episodes = episodes,
        durationMinutes = durationMinutes,
        season = season,
        seasonYear = seasonYear,
        genres = genres.split('|').filter { it.isNotBlank() },
        averageScore = averageScore,
        malId = malId,
        nextAiringEpisode = nextAiringEpisode,
        nextAiringAtEpochSec = nextAiringAtEpochSec,
    )

    fun mapping() = IdMapping(anilistId = id, kitsuId = kitsuId, malId = malId, imdbId = imdbId, tvdbId = tvdbId)

    companion object {
        /** Builds the entity from fresh AniList data, keeping mapping fields from [existing]. */
        fun from(anime: Anime, existing: AnimeEntity?, now: Long) = AnimeEntity(
            id = anime.id,
            titleRomaji = anime.title.romaji,
            titleEnglish = anime.title.english,
            titleNative = anime.title.native,
            coverUrl = anime.coverUrl,
            bannerUrl = anime.bannerUrl,
            color = anime.color,
            description = anime.description,
            format = anime.format.name,
            status = anime.status.name,
            episodes = anime.episodes,
            durationMinutes = anime.durationMinutes,
            season = anime.season,
            seasonYear = anime.seasonYear,
            genres = anime.genres.joinToString("|"),
            averageScore = anime.averageScore,
            malId = anime.malId ?: existing?.malId,
            nextAiringEpisode = anime.nextAiringEpisode,
            nextAiringAtEpochSec = anime.nextAiringAtEpochSec,
            kitsuId = existing?.kitsuId,
            imdbId = existing?.imdbId,
            tvdbId = existing?.tvdbId,
            mappingFetchedAt = existing?.mappingFetchedAt ?: 0,
            updatedAt = now,
            logoUrl = existing?.logoUrl,
            fanartUrl = existing?.fanartUrl,
        )
    }
}

@Entity(tableName = "episodes", primaryKeys = ["anilistId", "number"])
data class EpisodeEntity(
    val anilistId: Int,
    val number: Int,
    val title: String?,
    val overview: String?,
    val thumbnailUrl: String?,
    val airDate: String?,
    val runtimeMinutes: Int?,
    val seasonNumber: Int?,
    val seasonEpisode: Int?,
) {
    fun toModel() = Episode(number, title, overview, thumbnailUrl, airDate, runtimeMinutes, seasonNumber, seasonEpisode)

    companion object {
        fun from(anilistId: Int, e: Episode) = EpisodeEntity(
            anilistId, e.number, e.title, e.overview, e.thumbnailUrl, e.airDate, e.runtimeMinutes, e.seasonNumber, e.seasonEpisode,
        )
    }
}

@Entity(tableName = "library")
data class LibraryEntryEntity(
    @PrimaryKey val anilistId: Int,
    val status: String,
    val progress: Int,
    val score: Double?,
    val updatedAt: Long,
    /** AniList's MediaList id once the entry exists there. */
    val remoteId: Long? = null,
    /** True once this entry has been in sync with the tracker at least once. */
    val everSynced: Boolean = false,
) {
    fun toModel() = LibraryEntry(anilistId, ListStatus.parse(status) ?: ListStatus.CURRENT, progress, score, updatedAt)

    companion object {
        fun from(e: LibraryEntry, remoteId: Long?, everSynced: Boolean) =
            LibraryEntryEntity(e.anilistId, e.status.name, e.progress, e.score, e.updatedAt, remoteId, everSynced)
    }
}

@Entity(tableName = "episode_progress", primaryKeys = ["anilistId", "episode"], indices = [Index("updatedAt")])
data class EpisodeProgressEntity(
    val anilistId: Int,
    val episode: Int,
    val positionMs: Long,
    val durationMs: Long,
    val watched: Boolean,
    val updatedAt: Long,
    /** The stream last used for this episode, to offer it again. */
    val streamKey: String? = null,
    /** [EpisodeProgress.completionShare]; null in rows from before version 5. */
    val completionShare: Float? = null,
) {
    fun toModel() = EpisodeProgress(anilistId, episode, positionMs, durationMs, watched, updatedAt, completionShare)
}

/** Outbox of list changes to push to the tracker; one row per anime (later changes replace earlier ones). */
@Entity(tableName = "pending_sync")
@SuppressWarnings(RoomWarnings.PRIMARY_KEY_FROM_EMBEDDED_IS_DROPPED) // of `waiting`
data class PendingSyncEntity(
    @PrimaryKey val anilistId: Int,
    val operation: String,
    val createdAt: Long,
    /**
     * For deletes: the tracker's entry id, since the local entry is already gone. A save after one keeps it, so that
     * removing the show again before that save is sent still finds the tracker's entry.
     */
    val remoteId: Long? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    /** The show was changed again since, off the tracker: this change is still sent, then the row becomes [LOCAL]. */
    @ColumnInfo(defaultValue = "0") val thenLocal: Boolean = false,
    /** For a save with [thenLocal]: the entry to send, as it was before the change kept off the tracker. */
    @Embedded(prefix = "waiting_") val waiting: LibraryEntryEntity? = null,
) {
    /** The library's version of the show is kept off the tracker, whether or not an earlier change is still to be sent. */
    val keepsLocal: Boolean get() = thenLocal || operation == LOCAL

    /** This row once nothing is waiting to be sent any more, for a show that [keepsLocal]. */
    fun settled() = PendingSyncEntity(anilistId, LOCAL, createdAt)

    companion object {
        const val SAVE = "SAVE"
        const val DELETE = "DELETE"
        /** A save the tracker refused too often: not pushed or counted as pending, but keeps the pull from queueing it again. */
        const val REJECTED = "REJECTED"
        /**
         * A change kept off the tracker: never pushed or counted as pending, and the pull leaves the show alone (local
         * version kept, or gone when removed) until an edit that syncs replaces this row or both sides match again.
         */
        const val LOCAL = "LOCAL"

        /** SQL for the operations that are pushed: the others only mark a show. */
        const val TO_PUSH = "operation IN ('$SAVE', '$DELETE')"
    }
}

@Entity(tableName = "addons")
data class AddonEntity(
    @PrimaryKey val transportUrl: String,
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logoUrl: String?,
    val streamTypes: String,
    val streamIdPrefixes: String,
    val enabled: Boolean,
    val position: Int,
) {
    fun toModel() = Addon(
        transportUrl, id, name, version, description, logoUrl,
        streamTypes.split(',').filter { it.isNotBlank() },
        streamIdPrefixes.split(',').filter { it.isNotBlank() },
        enabled, position,
    )

    companion object {
        fun from(a: Addon) = AddonEntity(
            a.transportUrl, a.id, a.name, a.version, a.description, a.logoUrl,
            a.streamTypes.joinToString(","), a.streamIdPrefixes.joinToString(","), a.enabled, a.position,
        )
    }
}

/**
 * One thing that happened to a show, for Activity › History: an episode started, ended or counted as watched, a
 * season finished, the list changed. [episode] is null for show-wide events; [synced] is false for changes kept
 * local (the action card's AniList switch off, or no account).
 */
@Entity(tableName = "watch_events", indices = [Index("at"), Index("anilistId")])
data class WatchEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val anilistId: Int,
    val episode: Int?,
    val type: String,
    val detail: String?,
    val at: Long,
    val synced: Boolean,
) {
    fun toModel() = WatchEvent(
        id, anilistId, episode, WatchEventType.parse(type), detail, at, synced,
    )
}
