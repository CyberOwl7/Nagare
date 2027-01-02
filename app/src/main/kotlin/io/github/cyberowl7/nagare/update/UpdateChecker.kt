package io.github.cyberowl7.nagare.update

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.model.AppVersion
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.GitHubReleaseClient
import io.github.cyberowl7.nagare.core.sources.LatestRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What a check for a new Nagare found. */
sealed interface UpdateCheck {
    data class Available(val release: LatestRelease) : UpdateCheck {
        /** "0.7.20" for the tag "v0.7.20". */
        val version: String get() = release.tag.removePrefix("v")
    }
    data object UpToDate : UpdateCheck
    data class Failed(val message: String) : UpdateCheck
}

/**
 * Looks for a newer Nagare on GitHub Releases, where it's published: an install from there would otherwise never hear
 * of one. On its own at most every [INTERVAL_MS] (on app start), and when asked in Settings → About. A version the
 * user chose to skip isn't offered again on its own.
 */
@Singleton
class UpdateChecker @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val client: GitHubReleaseClient,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val mutex = Mutex()

    private val _offer = MutableStateFlow<UpdateCheck.Available?>(null)

    /** A newer release to offer on screen, until it's dismissed. */
    val offer: StateFlow<UpdateCheck.Available?> = _offer.asStateFlow()

    /** This build's version without the debug build's suffix. */
    private val current: String get() = BuildConfig.VERSION_NAME.removeSuffix("-debug")

    /** On app start: checks if the last check is old enough, and offers what it finds unless it was skipped. */
    suspend fun checkIfDue() {
        // A debug build installs beside the release app: a release APK wouldn't update it.
        if (BuildConfig.DEBUG) return
        val due = withContext(Dispatchers.IO) { isDue(System.currentTimeMillis(), prefs.getLong(KEY_LAST, 0)) }
        if (!due) return
        val result = check()
        if (result is UpdateCheck.Available) {
            val skipped = withContext(Dispatchers.IO) { prefs.getString(KEY_SKIPPED, null) }
            if (result.version != skipped) _offer.value = result
        }
    }

    /** Asked for (Settings): checks now, whatever was skipped. */
    suspend fun checkNow(): UpdateCheck = check()

    /** Puts [update] on screen, whatever was skipped: asked for in Settings. */
    fun show(update: UpdateCheck.Available) {
        _offer.value = update
    }

    /** The offer was closed: [skip] keeps this version from being offered again on its own. */
    fun dismiss(skip: Boolean) {
        val shown = _offer.value ?: return
        _offer.value = null
        if (skip) prefs.edit().putString(KEY_SKIPPED, shown.version).apply()
    }

    private suspend fun check(): UpdateCheck = mutex.withLock {
        val result = attempt { client.latest() }
        // Only one that got an answer counts: started offline, Nagare asks again at the next start.
        if (result.isSuccess) withContext(Dispatchers.IO) { prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply() }
        result.fold(
            onSuccess = { release ->
                val available = release?.let { UpdateCheck.Available(it) }
                if (available != null && AppVersion.isNewer(available.version, current)) available else UpdateCheck.UpToDate
            },
            onFailure = { e ->
                Log.i(TAG, "Update check failed", e)
                UpdateCheck.Failed(e.message ?: "Couldn't reach GitHub")
            },
        )
    }

    internal companion object {
        /** Whether a check at [last] is old enough; one in the future was made while the phone's clock was wrong. */
        fun isDue(now: Long, last: Long): Boolean = now - last !in 0 until INTERVAL_MS

        private const val TAG = "NagareUpdate"
        private const val PREFS = "updates"
        private const val KEY_LAST = "last_check"
        private const val KEY_SKIPPED = "skipped_version"
        const val INTERVAL_MS = 12 * 60 * 60 * 1000L
    }
}
