package io.github.cyberowl7.nagare.core.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        AnimeEntity::class,
        EpisodeEntity::class,
        LibraryEntryEntity::class,
        EpisodeProgressEntity::class,
        PendingSyncEntity::class,
        AddonEntity::class,
        WatchEventEntity::class,
    ],
    version = 2,
    exportSchema = true,
    // 2: watch_events (Activity › History).
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class NagareDatabase : RoomDatabase() {
    abstract fun animeDao(): AnimeDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun libraryDao(): LibraryDao
    abstract fun progressDao(): ProgressDao
    abstract fun syncDao(): SyncDao
    abstract fun addonDao(): AddonDao
    abstract fun watchEventDao(): WatchEventDao
}
