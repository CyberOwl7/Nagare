package io.github.cyberowl7.nagare.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.AppVersion
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.GitHubReleaseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** How far the download of a new Nagare is. */
sealed interface UpdateDownload {
    data object None : UpdateDownload

    /** [progress] is 0..1, or null while the size isn't known. */
    data class Running(val progress: Float?) : UpdateDownload
    data class Ready(val apk: File) : UpdateDownload

    /** [refused]: it arrived, but isn't Nagare, so it mustn't be fetched some other way either. */
    data class Failed(val message: String, val refused: Boolean = false) : UpdateDownload
}

/**
 * Downloads a new Nagare and hands it to Android's installer, which asks before it installs. To replace the installed
 * app, Android only accepts an APK signed with its key; one that calls itself another app it would install as a new one,
 * whoever signed it. So only an APK of Nagare itself gets that far.
 */
@Singleton
class UpdateInstaller @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val client: GitHubReleaseClient,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val dir get() = File(context.cacheDir, DIR)
    private var job: Job? = null

    /** The address Android's installer reads the APK at. Replaced in tests on Windows, where FileProvider knows no path. */
    @VisibleForTesting
    internal var shareUri: (File) -> Uri = { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }

    private val _download = MutableStateFlow<UpdateDownload>(UpdateDownload.None)
    val download: StateFlow<UpdateDownload> = _download.asStateFlow()

    /** Downloads [update]'s APK, unless it's here already. Call on the main thread, as [cancel]. */
    fun start(update: UpdateCheck.Available) {
        if (job?.isActive == true) return
        _download.value = UpdateDownload.Running(null)
        job = scope.launch(Dispatchers.IO) {
            val job = coroutineContext[Job]
            val apk = File(dir, PREFIX + update.version.replace(Regex("[^A-Za-z0-9.-]"), "_") + SUFFIX)
            val result = attempt {
                if (!client.isComplete(apk, update.release)) {
                    client.download(update.release, apk) { if (job?.isActive == true) _download.value = UpdateDownload.Running(it) }
                }
            }
            val isNagare = result.isSuccess && packageIn(apk) == APP_ID
            if (result.isSuccess && !isNagare) apk.delete()
            ensureActive()
            _download.value = result.fold(
                onSuccess = {
                    if (isNagare) UpdateDownload.Ready(apk) else UpdateDownload.Failed("This file isn't Nagare, so it was deleted.", refused = true)
                },
                onFailure = { e ->
                    Log.i(TAG, "Update download failed", e)
                    UpdateDownload.Failed(e.message ?: "Couldn't reach GitHub")
                },
            )
        }
    }

    /** The app in [apk], by its package name; null when it's no APK. */
    private fun packageIn(apk: File): String? = context.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName

    /** Stops a download, and forgets a finished or failed one (its file stays for the next [start]). */
    fun cancel() {
        job?.cancel()
        job = null
        _download.value = UpdateDownload.None
    }

    /** Opens Android's "update this app?" for [apk]; false when that can't be shown, or the file is gone. */
    fun install(context: Context, apk: File): Boolean = apk.isFile && runCatching {
        val uri = shareUri(apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.onFailure { Log.w(TAG, "Couldn't open the installer", it) }.isSuccess

    /** Deletes downloads that are installed by now, and what a killed one left. */
    fun cleanUp() {
        if (job?.isActive == true) return
        dir.listFiles()?.forEach { file ->
            val version = file.name.removePrefix(PREFIX).removeSuffix(SUFFIX)
            if (!AppVersion.isNewer(version, BuildConfig.VERSION_NAME.removeSuffix("-debug"))) file.delete()
        }
    }

    private companion object {
        const val TAG = "NagareUpdate"

        /** The released app's, also in a debug build, which offers the same releases. */
        val APP_ID = BuildConfig.APPLICATION_ID.removeSuffix(".debug")

        /** Under the cache, where the FileProvider shares it (res/xml/file_paths.xml). */
        const val DIR = "updates"
        const val PREFIX = "nagare-"
        const val SUFFIX = ".apk"
    }
}
