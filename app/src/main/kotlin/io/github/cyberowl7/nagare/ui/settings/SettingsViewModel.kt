package io.github.cyberowl7.nagare.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRequester
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsState(
    val settings: AppSettings = AppSettings(),
    val account: Account? = null,
    val pendingSync: Int = 0,
    val addonCount: Int = 0,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val repo: SettingsRepository,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val engine: TorrentEngine,
    private val syncRequester: SyncRequester,
    sync: SyncRepository,
    addons: AddonRepository,
) : ViewModel() {
    val state: StateFlow<SettingsState> =
        combine(repo.settings, accounts.account, sync.pendingCount, addons.addons) { s, a, p, ad -> SettingsState(s, a, p, ad.size) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    private val _cacheSize = MutableStateFlow(0L)
    val cacheSize: StateFlow<Long> = _cacheSize.asStateFlow()

    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    init {
        refreshCacheSize()
    }

    fun update(block: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch {
            repo.block()
            engine.applySettings(repo.current().torrent)
        }
    }

    suspend fun loginUrl(): String? = accounts.loginUrl()

    fun logout() = viewModelScope.launch { accounts.logout() }

    fun syncNow() = syncRequester.requestSync()

    fun clearHistory() = viewModelScope.launch {
        library.clearHistory()
        _messages.value = "Watch history cleared"
    }

    fun clearCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) { engine.clearCache() }
        refreshCacheSize()
    }

    fun consumeMessage() {
        _messages.value = null
    }

    private fun refreshCacheSize() = viewModelScope.launch {
        _cacheSize.value = withContext(Dispatchers.IO) { engine.cacheSizeBytes() }
    }
}

data class AddonsState(val addons: List<Addon> = emptyList(), val adding: Boolean = false, val error: String? = null)

@HiltViewModel
class AddonsViewModel @Inject constructor(
    private val repo: AddonRepository,
    savedState: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {
    private val local = MutableStateFlow(AddonsState())
    val state: StateFlow<AddonsState> = combine(local, repo.addons) { l, list -> l.copy(addons = list) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AddonsState())

    /** Prefilled from a stremio:// link the user opened. */
    val initialUrl: String = savedState.get<String>("installUrl").orEmpty()

    fun add(url: String, onDone: () -> Unit) {
        if (url.isBlank()) return
        local.value = local.value.copy(adding = true, error = null)
        viewModelScope.launch {
            local.value = try {
                repo.add(url)
                onDone()
                local.value.copy(adding = false)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                local.value.copy(adding = false, error = e.message ?: "Couldn't add this addon")
            }
        }
    }

    fun remove(addon: Addon) = viewModelScope.launch { repo.remove(addon) }
    fun setEnabled(addon: Addon, enabled: Boolean) = viewModelScope.launch { repo.setEnabled(addon, enabled) }
    fun move(addon: Addon, delta: Int) = viewModelScope.launch { repo.move(addon, delta) }
    fun refresh() = viewModelScope.launch { repo.refreshAll() }
}
