package io.github.cyberowl7.nagare.core.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = NagareDatabase.VERSION,
    exportSchema = true,
    // 2: watch_events (Activity › History). 3: show logos and fan art (the player's loading screen).
    // 4: a list change waiting for AniList is kept when one kept off it follows (PendingSyncEntity.thenLocal, waiting).
    // 5: where an episode's ending starts is kept with its progress (EpisodeProgressEntity.completionShare).
    // Never remove a migration: backups restore the database at the version they were made with (BackupManager).
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3, spec = NagareDatabase.RefetchArt::class),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
    ],
)
abstract class NagareDatabase : RoomDatabase() {
    companion object {
        const val VERSION = 5
    }

    /** 2 → 3: shows already cached fetch their mapping again on next use, which brings their logo and fan art. */
    class RefetchArt : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE anime SET mappingFetchedAt = 0")
        }
    }

    abstract fun animeDao(): AnimeDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun libraryDao(): LibraryDao
    abstract fun progressDao(): ProgressDao
    abstract fun syncDao(): SyncDao
    abstract fun addonDao(): AddonDao
    abstract fun watchEventDao(): WatchEventDao
}
