package io.github.cyberowl7.nagare.core.data.di

import android.content.Context
import android.system.Os
import androidx.annotation.VisibleForTesting
import android.net.wifi.WifiManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.anilist.AnswerFiles
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.KeystoreSecretCipher
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.data.backup.BackupManager
import io.github.cyberowl7.nagare.core.data.backup.SafetyCopy
import io.github.cyberowl7.nagare.core.data.db.AddonDao
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeDao
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.data.db.WatchEventDao
import io.github.cyberowl7.nagare.core.data.repo.SyncRequester
import io.github.cyberowl7.nagare.core.data.sync.SyncScheduler
import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.sources.AniSkipClient
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import io.github.cyberowl7.nagare.core.sources.AnimeToshoClient
import io.github.cyberowl7.nagare.core.sources.ChapterReader
import io.github.cyberowl7.nagare.core.sources.GitHubReleaseClient
import io.github.cyberowl7.nagare.core.sources.SpeedTestClient
import io.github.cyberowl7.nagare.core.sources.StreamAggregator
import io.github.cyberowl7.nagare.core.sources.StremioAddonClient
import io.github.cyberowl7.nagare.core.sources.TmdbClient
import io.github.cyberowl7.nagare.core.torrent.LocalStreamServer
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

/** Scope for work that must finish even when the screen that started it goes away (e.g. saving progress). */
@Qualifier
annotation class ApplicationScope

@Qualifier
annotation class AccountPrefs

@Qualifier
annotation class NetworkPrefs

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context, backups: AutoBackups): NagareDatabase =
        Room.databaseBuilder(context, NagareDatabase::class.java, BackupManager.DB_NAME)
            .openHelperFactory(backups.database.openHelperFactory())
            .build()

    @Provides
    fun safetyCopy(db: NagareDatabase, backups: AutoBackups) = SafetyCopy {
        withContext(Dispatchers.IO) { backups.database.keepBeforeReplace(db) }
    }

    @Provides fun animeDao(db: NagareDatabase): AnimeDao = db.animeDao()
    @Provides fun episodeDao(db: NagareDatabase): EpisodeDao = db.episodeDao()
    @Provides fun libraryDao(db: NagareDatabase): LibraryDao = db.libraryDao()
    @Provides fun progressDao(db: NagareDatabase): ProgressDao = db.progressDao()
    @Provides fun syncDao(db: NagareDatabase): SyncDao = db.syncDao()
    @Provides fun watchEventDao(db: NagareDatabase): WatchEventDao = db.watchEventDao()
    @Provides fun addonDao(db: NagareDatabase): AddonDao = db.addonDao()

    @Provides @Singleton
    fun settingsStore(backups: AutoBackups): DataStore<Preferences> = backups.preferences("settings", "settings")

    @Provides @Singleton @AccountPrefs
    fun accountDataStore(backups: AutoBackups): DataStore<Preferences> = backups.preferences("account", "AniList login", secret = true)

    @Provides @Singleton @NetworkPrefs
    fun networkDataStore(backups: AutoBackups): DataStore<Preferences> = backups.preferences("networks", "network profiles")

    @Provides @Singleton
    fun speedTest(http: OkHttpClient) = SpeedTestClient(http)

    @Provides @Singleton
    fun accountStore(@ApplicationContext context: Context, @AccountPrefs store: DataStore<Preferences>, backups: AutoBackups): AccountStore =
        AccountStore(store, KeystoreSecretCipher(context, backups.loginKeyCopy))

    @Provides @Singleton
    fun aniList(@ApplicationContext context: Context, http: OkHttpClient, accounts: AccountStore): AniListClient =
        AniListClient(http, { accounts.token() }, saved = AnswerFiles(File(context.cacheDir, "anilist")))

    @Provides @Singleton
    fun addonClient(http: OkHttpClient) = StremioAddonClient(http)

    @Provides @Singleton
    fun aggregator(client: StremioAddonClient) = StreamAggregator(client)

    @Provides @Singleton
    fun mappingClient(http: OkHttpClient) = AnimeMappingClient(http)

    @Provides @Singleton
    fun animeToshoClient(http: OkHttpClient) = AnimeToshoClient(http)

    @Provides @Singleton
    fun tmdbClient(http: OkHttpClient) = TmdbClient(http)

    @Provides @Singleton
    fun aniSkipClient(http: OkHttpClient) = AniSkipClient(http)

    @Provides @Singleton
    fun chapterReader(http: OkHttpClient) = ChapterReader(http)

    @Provides @Singleton
    fun releaseClient(http: OkHttpClient) = GitHubReleaseClient(http)

    @Provides @Singleton
    fun streamServer() = LocalStreamServer()

    /**
     * Internal storage, never shared storage (externalCacheDir): there every access to libtorrent's memory-mapped files
     * goes through Android's media storage process ("Media picker"), which crashed under streaming load and took
     * Nagare down with it. Both sit on the same partition, so this costs no space.
     *
     * Not the cache folder either: Android empties that when space runs low, downloads included. Nor is it backed up.
     */
    fun torrentDir(context: Context) = File(context.noBackupFilesDir, "torrents")

    /** Moves what's kept of torrents out of the cache folder, where it was up to 0.7.31: a rename, whatever the size. */
    @VisibleForTesting
    fun moveTorrents(from: File, to: File) {
        if (!from.isDirectory) return
        if (!to.exists() && from.renameTo(to)) return
        to.mkdirs()
        from.listFiles()?.forEach { dir -> File(to, dir.name).let { if (!it.exists()) dir.renameTo(it) } }
        from.deleteRecursively()
    }

    /** The space [file] takes, in the file system's blocks: less than its length when it has holes. */
    private fun sizeOnDisk(file: File): Long =
        runCatching { minOf(file.length(), Os.stat(file.path).st_blocks * 512) }.getOrDefault(file.length())

    /** Where torrents were kept before [torrentDir], to delete. */
    fun legacyTorrentDir(context: Context) = context.externalCacheDir?.let { File(it, "torrents") }

    @Provides @Singleton
    fun torrentEngine(@ApplicationContext context: Context, server: LocalStreamServer): TorrentEngine {
        val dir = torrentDir(context)
        moveTorrents(from = File(context.cacheDir, "torrents"), to = dir)
        return TorrentEngine(
            dir,
            server,
            stateFile = File(context.filesDir, "torrent-session.state"),
            metadataDir = File(context.filesDir, "torrent-metadata"),
            onTorrentsPresent = multicastSwitch(context),
            sizeOnDisk = ::sizeOnDisk,
        )
    }

    /**
     * Lets Wi-Fi multicast through while there are torrents: many phones drop it otherwise, and with it other devices'
     * announcements (libtorrent's local peer discovery). Off the rest of the time, since it costs battery.
     */
    private fun multicastSwitch(context: Context): (Boolean) -> Unit {
        val lock by lazy {
            context.getSystemService(WifiManager::class.java)?.createMulticastLock("Nagare:peers")?.apply { setReferenceCounted(false) }
        }
        return { on ->
            // Only peers on the home network depend on it: a phone that refuses still streams from everyone else.
            runCatching { if (on) lock?.acquire() else lock?.release() }
                .onFailure { DebugLog.error("torrent", "Wi-Fi multicast lock", it) }
        }
    }

    @Provides @Singleton
    fun syncScheduler(@ApplicationContext context: Context) = SyncScheduler { WorkManager.getInstance(context) }

    @Provides @Singleton @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            // Background work (saving playback, refreshes) that fails, e.g. with a full disk, is logged; it mustn't
            // take the app down mid-episode.
            CoroutineExceptionHandler { _, e -> android.util.Log.e("Nagare", "Background work failed", e) },
    )

    @Provides
    fun syncRequester(scheduler: SyncScheduler): SyncRequester = scheduler
}
