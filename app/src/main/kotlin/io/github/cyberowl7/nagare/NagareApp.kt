package io.github.cyberowl7.nagare

import android.app.Application
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import dagger.hilt.android.HiltAndroidApp
import io.github.cyberowl7.nagare.core.data.backup.BackupManager
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.di.DataModule
import io.github.cyberowl7.nagare.core.data.sync.SyncScheduler
import io.github.cyberowl7.nagare.debug.DebugMode
import io.github.cyberowl7.nagare.net.NetworkSpeedTracker
import io.github.cyberowl7.nagare.notify.ReleaseNotifier
import io.github.cyberowl7.nagare.notify.ReleaseScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.cyberowl7.nagare.core.data.net.RequestPacer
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

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // A restore staged in Settings → Data replaces the database and settings before anything opens them.
        BackupManager.applyPending(base)
    }

    override fun onCreate() {
        // First, so a crash while Hilt injects is kept too.
        CrashLog.install(this)
        super.onCreate()
        debugMode.start()
        // Torrents moved off shared storage (see DataModule.torrentDir); free what the old folder holds.
        appScope.launch(Dispatchers.IO) { DataModule.legacyTorrentDir(this@NagareApp)?.takeIf { it.exists() }?.deleteRecursively() }
        // The fast disk engine is the default; after Nagare crashed in it, the plain one takes over (Settings).
        appScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (settings.current().torrent.threadedDiskIo) {
                CrashLog.torrentNativeCrashAfter(this@NagareApp, settings.fastDiskCheckedAt())?.let { settings.fallBackFromFastDisk(it) }
            }
            settings.setFastDiskCheckedAt(now)
        }
        syncScheduler.schedulePeriodic()
        syncScheduler.requestSync()
        ReleaseNotifier.ensureChannel(this)
        // Per-network rate limits apply to background downloads too, so this starts with the app, not with a screen.
        networks.start()
        appScope.launch { settings.settings.map { it.rateLimits }.distinctUntilChanged().collect { pacer.limits = it } }
        // Keep the release watcher in line with Settings → Notifications; check at once after a change.
        appScope.launch {
            settings.settings.map { it.alerts }.distinctUntilChanged().collect { alerts -> releaseScheduler.apply(alerts) }
        }
        appScope.launch {
            settings.settings.map { it.alerts }.distinctUntilChanged().drop(1).collect { if (it.enabled) releaseScheduler.checkNow() }
        }
    }

    /** Coil with the artwork cache size from Settings → Storage (read once; a change applies after a restart). */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Artwork goes through the app's HTTP client, so it's paced like everything else (RequestPacer), and only a
        // few download at once so a list's images arrive in order. Read once; a change applies after a restart.
        val parallel = runBlocking { withTimeoutOrNull(1_000) { settings.current().rateLimits.artworkParallel } }
            ?: AppSettings().rateLimits.artworkParallel
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp.get() })) }
            .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(parallel.coerceIn(1, 16)))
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
    }

    companion object {
        /** Coil's default location, so artwork cached before this setting existed is kept. */
        fun imageCacheDir(context: Context) = context.cacheDir.resolve("image_cache")
    }
}
