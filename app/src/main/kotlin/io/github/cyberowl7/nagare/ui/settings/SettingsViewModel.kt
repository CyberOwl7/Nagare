package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.ui.components.AppFormats
import io.github.cyberowl7.nagare.update.UpdateCheck
import io.github.cyberowl7.nagare.update.UpdateChecker
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.debug.DebugMode
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.notify.DownloadWorker
import io.github.cyberowl7.nagare.notify.ReleaseScheduler
import android.content.Context
import android.net.Uri
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.backup.AutoBackupRunner
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.data.backup.BackupException
import io.github.cyberowl7.nagare.core.data.backup.BackupManager
import io.github.cyberowl7.nagare.core.data.backup.DatabaseCopy
import io.github.cyberowl7.nagare.core.data.backup.SourceList
import java.io.IOException
import coil3.SingletonImageLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class SettingsState(
    val settings: AppSettings = AppSettings(),
    val account: Account? = null,
    val pendingSync: Int = 0,
    val addonCount: Int = 0,
    /** False until the stored values arrive (the screen shows the app's copy of the settings meanwhile). */
    val loaded: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val repo: SettingsRepository,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val engine: TorrentEngine,
    private val releaseScheduler: ReleaseScheduler,
    private val debug: DebugMode,
    @param:ApplicationContext private val context: Context,
    private val backups: BackupManager,
    private val autoBackups: AutoBackups,
    private val autoBackup: AutoBackupRunner,
    private val updates: UpdateChecker,
    sync: SyncRepository,
    addons: AddonRepository,
) : ViewModel() {
    val state: StateFlow<SettingsState> =
        combine(repo.settings, accounts.account, sync.pendingCount, addons.addons) { s, a, p, ad -> SettingsState(s, a, p, ad.size, loaded = true) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    private val _diskUsage = MutableStateFlow(DiskUsage())
    val diskUsage: StateFlow<DiskUsage> = _diskUsage.asStateFlow()

    /** Settings → About: looks for a newer release now. */
    suspend fun checkForUpdates(): UpdateCheck = updates.checkNow()

    /** Opens the update dialog (MainActivity), which downloads and installs it. */
    fun showUpdate(update: UpdateCheck.Available) = updates.show(update)

    /** Bundles the debug log with Android's exit record and logcat ([DebugMode.export]), to share. */
    suspend fun exportDebugLog(): File = withContext(Dispatchers.IO) { debug.export() }

    fun clearDebugLog() = viewModelScope.launch {
        withContext(Dispatchers.IO) { debug.clear() }
        refreshCacheSize()
    }

    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    fun update(block: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch {
            val before = repo.current().torrent
            repo.block()
            val after = repo.current().torrent
            if (after == before) return@launch
            engine.applySettings(after)
            // A lower cache limit applies right away.
            if (after.cacheLimitBytes < before.cacheLimitBytes) {
                withContext(Dispatchers.IO) { engine.trimCache() }
                refreshCacheSize()
            }
        }
    }

    fun clearHistory() = viewModelScope.launch {
        library.clearHistory()
        autoBackup.forgetCleared()
        _messages.value = "Watch history cleared"
    }

    fun clearCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) { engine.clearCache() }
        refreshCacheSize()
    }

    fun clearImageCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        refreshCacheSize()
    }

    /** Turning background downloads off also drops the ones queued or running. */
    fun setAutoDownload(on: Boolean) {
        viewModelScope.launch {
            repo.setAutoDownload(on)
            if (!on) DownloadWorker.cancelAll(context)
        }
    }

    fun checkReleasesNow() {
        releaseScheduler.checkNow()
        _messages.value = "Checking for new episodes…"
    }

    /** A restore checked and staged: it applies when Nagare restarts ([restartNagare]). */
    private val _restoreReady = MutableStateFlow<String?>(null)
    val restoreReady: StateFlow<String?> = _restoreReady.asStateFlow()

    private val _canUndoRestore = MutableStateFlow(backups.canUndo())
    val canUndoRestore: StateFlow<Boolean> = _canUndoRestore.asStateFlow()

    /** The automatic copies of the database, newest first. */
    val databaseCopies: Flow<List<DatabaseCopy>> = flow { emit(autoBackups.database.all()) }.flowOn(Dispatchers.IO)

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _backupSavedAt = MutableStateFlow<Long?>(null)

    /** When a backup was last saved from this page: the message is gone in two seconds, easily missed behind the file picker. */
    val backupSavedAt: StateFlow<Long?> = _backupSavedAt.asStateFlow()

    fun exportBackup(uri: Uri) = backupJob {
        _backupSavedAt.value = null
        val files = context.contentResolver
        backups.exportTo("${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID})", { files.openOutputStream(uri, "wt") }, { files.openInputStream(uri) })
        _backupSavedAt.value = System.currentTimeMillis()
        _messages.value = "Backup saved"
    }

    fun restoreBackup(uri: Uri) = backupJob {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open the file")
        val manifest = input.use { backups.stageRestore(it) }
        val made = if (manifest.createdAt > 0) AppFormats.from(repo.current(), context).dateTime(manifest.createdAt) else "an unknown date"
        _restoreReady.value = "The backup from $made (Nagare ${manifest.appVersion.ifBlank { "?" }}) is checked. " +
            "Nagare restarts to put it in place; what's here now is kept, so the restore can be undone."
    }

    fun restoreCopy(copy: DatabaseCopy) = backupJob {
        backups.stageCopy(copy)
        _restoreReady.value = "The copy from ${AppFormats.from(repo.current(), context).dateTime(copy.madeAt)} is checked. " +
            "Nagare restarts to put it in place; what's here now is kept, so this can be undone."
    }

    fun undoRestore() = backupJob {
        backups.stageUndo()
        _restoreReady.value = "Nagare restarts with the data from before the last restore."
    }

    /** Leaves the staged restore unapplied. */
    fun cancelRestore() {
        backups.cancelPending()
        _restoreReady.value = null
    }

    private fun backupJob(block: suspend () -> Unit) = viewModelScope.launch {
        if (_backupBusy.value) return@launch
        _backupBusy.value = true
        try {
            attempt { block() }.onFailure { e ->
                _messages.value = (e as? BackupException)?.message ?: "Backup failed: ${e.message ?: e.javaClass.simpleName}"
            }
        } finally {
            _backupBusy.value = false
            _canUndoRestore.value = backups.canUndo()
        }
    }

    fun consumeMessage() {
        _messages.value = null
    }

    /** Measures the caches again. Each Settings page has its own copy, so also when a page comes back into view. */
    fun refreshCacheSize() = viewModelScope.launch {
        _diskUsage.value = withContext(Dispatchers.IO) {
            DiskUsage(
                episodes = engine.cacheSizeBytes(),
                images = runCatching { SingletonImageLoader.get(context).diskCache?.size }.getOrNull() ?: 0L,
                debugLog = debug.logBytes(),
            )
        }
    }
}

/** Bytes on disk per cache, as the Settings page shows them. */
data class DiskUsage(val episodes: Long = 0, val images: Long = 0, val debugLog: Long = 0)

data class AddonsState(
    val addons: List<Addon> = emptyList(),
    /** An addon is being checked, or a list of them read or written. */
    val adding: Boolean = false,
    /** Why the link in the field couldn't be added. */
    val error: String? = null,
    /** How the last add, import or export went. */
    val notice: SourceNotice? = null,
    /** False until the stored addons arrive. */
    val loaded: Boolean = false,
) {
    /** Episodes can play: an addon that's on gives streams for them. */
    val ready: Boolean get() = addons.any { it.enabled && it.providesAnime }
}

@HiltViewModel
class AddonsViewModel @Inject constructor(
    private val repo: AddonRepository,
    @param:ApplicationContext private val context: Context,
    savedState: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {
    private val local = MutableStateFlow(AddonsState())
    val state: StateFlow<AddonsState> = combine(local, repo.addons) { l, list -> l.copy(addons = list, loaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AddonsState())

    /** Prefilled from a stremio:// link the user opened. */
    val initialUrl: String = savedState.get<String>("installUrl").orEmpty()

    fun add(url: String, onDone: () -> Unit) {
        if (url.isBlank() || local.value.adding) return
        local.value = local.value.copy(adding = true, error = null, notice = null)
        viewModelScope.launch {
            local.value = attempt {
                val addon = repo.add(url)
                onDone()
                local.value.copy(adding = false, notice = SourceNotice.added(addon))
            }.getOrElse { local.value.copy(adding = false, error = it.message ?: "Couldn't add this addon") }
        }
    }

    /** Saves the sources to the file at [uri], for [import] on another install. */
    fun export(uri: Uri) = fileJob("Couldn't save the list") {
        val text = repo.export()
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Couldn't open the file")
            out.use { it.write(text.encodeToByteArray()) }
        }
        SourceNotice("Your sources are saved. Keep the file to yourself: links can have your debrid key in them.")
    }

    fun import(uri: Uri) = fileJob("Couldn't read the list") {
        val bytes = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open the file")
            // One byte over the limit is enough to know the file is too large.
            input.use { it.buffered().readUpTo(SourceList.MAX_BYTES + 1) }
        }
        SourceNotice.imported(repo.import(SourceList.read(bytes)))
    }

    private fun fileJob(failed: String, block: suspend () -> SourceNotice) {
        if (local.value.adding) return
        local.value = local.value.copy(adding = true, error = null, notice = null)
        viewModelScope.launch {
            val notice = attempt { block() }.getOrElse { e ->
                SourceNotice((e as? BackupException)?.message ?: "$failed: ${e.message ?: e.javaClass.simpleName}", problem = true)
            }
            local.value = local.value.copy(adding = false, notice = notice)
        }
    }

    fun remove(addon: Addon) = viewModelScope.launch { repo.remove(addon) }
    fun setEnabled(addon: Addon, enabled: Boolean) = viewModelScope.launch { repo.setEnabled(addon, enabled) }
    fun move(addon: Addon, delta: Int) = viewModelScope.launch { repo.move(addon, delta) }
    fun refresh() = viewModelScope.launch { repo.refreshAll() }
}
