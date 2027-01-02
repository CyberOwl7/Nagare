package io.github.cyberowl7.nagare

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import dagger.hilt.android.HiltAndroidApp
import io.github.cyberowl7.nagare.core.data.backup.AutoBackupRunner
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.data.backup.BackupManager
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.launcher.ContinueRefreshWorker
import io.github.cyberowl7.nagare.core.data.di.DataModule
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.Downloads
import io.github.cyberowl7.nagare.core.data.sync.SyncScheduler
import io.github.cyberowl7.nagare.debug.DebugMode
import io.github.cyberowl7.nagare.net.NetworkSpeedTracker
import io.github.cyberowl7.nagare.notify.ReleaseNotifier
import io.github.cyberowl7.nagare.notify.ReleaseScheduler
import io.github.cyberowl7.nagare.ui.SaveFailures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.cyberowl7.nagare.core.data.net.RequestPacer
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

@HiltAndroidApp
class NagareApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var syncScheduler: SyncScheduler

    @Inject lateinit var releaseScheduler: ReleaseScheduler

    @Inject lateinit var settings: SettingsRepository

    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    @Inject lateinit var networks: NetworkSpeedTracker

    @Inject lateinit var debugMode: DebugMode

    @Inject lateinit var pacer: RequestPacer

    @Inject lateinit var okHttp: dagger.Lazy<OkHttpClient>

    @Inject lateinit var autoBackup: dagger.Lazy<AutoBackupRunner>

    @Inject lateinit var downloads: dagger.Lazy<Downloads>

    @Inject lateinit var torrents: dagger.Lazy<TorrentEngine>

    /** Runs artwork downloads; set from Settings in [onCreate], without blocking start-up to read them. */
    private val artworkDispatcher = Dispatcher().also { limitArtwork(it, AppSettings().rateLimits.artworkParallel) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // A restore staged in Settings → Data replaces the database and settings before anything opens them.
        BackupManager.applyPending(base)
        // And a database that's gone or was found damaged comes back from its automatic copy.
        runCatching { AutoBackups.repairAtStart(base) }.onFailure { Log.e("NagareBackup", "Couldn't repair the database", it) }
    }

    override fun onCreate() {
        // First, so a crash while Hilt injects is kept too.
        CrashLog.install(this)
        super.onCreate()
        debugMode.start()
        appScope.launch(Dispatchers.Main) {
            SaveFailures.failures.collect { Toast.makeText(this@NagareApp, R.string.save_failed, Toast.LENGTH_LONG).show() }
        }
        // Torrents moved off shared storage (see DataModule.torrentDir); free what the old folder holds.
        appScope.launch(Dispatchers.IO) { DataModule.legacyTorrentDir(this@NagareApp)?.takeIf { it.exists() }?.deleteRecursively() }
        appScope.launch(Dispatchers.IO) {
            downloads.get().keepOlder()
            torrents.get().tidy(settings.current().torrent)
        }
        // The fast disk engine is the default; after Nagare crashed in it, the plain one takes over (Settings).
        appScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (settings.current().torrent.threadedDiskIo) {
                CrashLog.torrentNativeCrashAfter(this@NagareApp, settings.fastDiskCheckedAt())?.let { settings.fallBackFromFastDisk(it) }
            }
            settings.setFastDiskCheckedAt(now)
        }
        // Off the main thread: starting WorkManager opens its database, which held up the first screen.
        appScope.launch(Dispatchers.IO) {
            syncScheduler.schedulePeriodic()
            syncScheduler.requestSync()
            // The widget and launcher shortcuts follow the library while the app is closed too.
            ContinueRefreshWorker.schedule(this@NagareApp)
            ReleaseNotifier.ensureChannel(this@NagareApp)
        }
        // Per-network rate limits apply to background downloads too, so this starts with the app, not with a screen.
        networks.start()
        appScope.launch {
            settings.settings.map { it.rateLimits }.distinctUntilChanged().collect {
                pacer.limits = it
                limitArtwork(artworkDispatcher, it.artworkParallel)
            }
        }
        // The automatic copies: once the start is over (an update may have changed things), and each time Nagare is left.
        appScope.launch {
            delay(AUTO_BACKUP_DELAY_MS)
            autoBackup.get().run()
        }
        registerActivityLifecycleCallbacks(LeavingScreen { appScope.launch { autoBackup.get().run() } })
        // Keep the release watcher in line with Settings → Notifications; check at once after a change.
        appScope.launch {
            settings.settings.map { it.alerts }.distinctUntilChanged().collect { alerts -> releaseScheduler.apply(alerts) }
        }
        appScope.launch {
            settings.settings.map { it.alerts }.distinctUntilChanged().drop(1).collect { if (it.enabled) releaseScheduler.checkNow() }
        }
    }

    /** Coil with the artwork cache size from Settings → Storage (read once; a change applies after a restart). */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { artworkClient(okHttp.get(), artworkDispatcher) })) }
            .diskCache {
                // Here, not above: Coil builds the disk cache lazily on its own IO thread, so reading the setting
                // doesn't block the main thread at start-up.
                val mb = runBlocking { withTimeoutOrNull(1_000) { settings.current().imageCacheMb } } ?: AppSettings().imageCacheMb
                DiskCache.Builder()
                    .directory(imageCacheDir(context))
                    .maxSizeBytes(mb.toLong() shl 20)
                    .build()
            }
            .build()

    companion object {
        private const val AUTO_BACKUP_DELAY_MS = 15_000L

        /**
         * Artwork's HTTP client: the app's, so it's paced like everything else (RequestPacer), but without its HTTP
         * cache (Coil keeps its own, and artwork would push API responses out of it), and with its own [dispatcher]
         * so only a few downloads run at once and a list's images arrive in order. Cached artwork never waits for it.
         */
        fun artworkClient(app: OkHttpClient, dispatcher: Dispatcher): OkHttpClient =
            app.newBuilder().cache(null).dispatcher(dispatcher).build()

        /** Settings → Network → Artwork downloads at once; applies at once, also to downloads already waiting. */
        fun limitArtwork(dispatcher: Dispatcher, parallel: Int) {
            val n = parallel.coerceIn(1, 16)
            dispatcher.maxRequestsPerHost = n
            dispatcher.maxRequests = n
        }

        /** Coil's default location, so artwork cached before this setting existed is kept. */
        fun imageCacheDir(context: Context) = context.cacheDir.resolve("image_cache")
    }
}
