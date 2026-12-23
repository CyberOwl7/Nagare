package io.github.cyberowl7.nagare.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.anilist.AniListAuth
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.SyncStatus
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.describe
import io.github.cyberowl7.nagare.core.data.repo.message
import io.github.cyberowl7.nagare.core.model.ListImport
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AniListUiState(
    val account: Account? = null,
    val status: SyncStatus = SyncStatus(),
    val pendingSync: Int = 0,
    val syncEnabled: Boolean = true,
    /** The client id typed in Settings (empty = the built-in one). */
    val userClientId: String = "",
    val hasBuiltInClientId: Boolean = false,
    /** What's running right now ("Syncing…"), or null. */
    val busy: String? = null,
) {
    val canLogIn: Boolean get() = hasBuiltInClientId || AniListAuth.isValidClientId(userClientId)
    val loggedIn: Boolean get() = account != null && !account.needsReauth
}

/** The login page's progress. */
sealed interface LoginState {
    data object Idle : LoginState
    data object Working : LoginState
    data class Done(val name: String) : LoginState
    data class Failed(val message: String) : LoginState
}

@HiltViewModel
class AniListViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val sync: SyncRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val busy = MutableStateFlow<String?>(null)

    val state: StateFlow<AniListUiState> = combine(
        accounts.account,
        accounts.syncStatus,
        sync.pendingCount,
        settings.settings,
        busy,
    ) { account, status, pending, s, b ->
        AniListUiState(account, status, pending, s.syncEnabled, s.aniListClientId, accounts.hasBuiltInClientId, b)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AniListUiState(hasBuiltInClientId = accounts.hasBuiltInClientId))

    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login: StateFlow<LoginState> = _login.asStateFlow()

    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    fun consumeMessage() {
        _messages.value = null
    }

    suspend fun loginUrl(): String? = accounts.loginUrl()

    suspend fun browserLoginUrl(): String? = accounts.browserLoginUrl()

    /** From the in-app login page: AniList redirected with a token (or an error). */
    fun completeLogin(redirect: String) = runLogin { accounts.completeLogin(redirect) }

    /** From the in-app login page: a page tried to log in with a token AniList didn't send for this login. */
    fun refuseLogin() {
        if (_login.value == LoginState.Working) return
        _login.value = LoginState.Failed(
            "This login didn't come from AniList's approval page, so Nagare ignored it. Try again, and don't tap other " +
                "links on AniList while logging in.",
        )
    }

    fun loginWithToken(text: String) = runLogin { accounts.loginWithToken(text) }

    fun resetLogin() {
        _login.value = LoginState.Idle
    }

    private fun runLogin(block: suspend () -> Account) {
        if (_login.value == LoginState.Working) return
        _login.value = LoginState.Working
        viewModelScope.launch {
            _login.value = attempt {
                LoginState.Done(block().name).also { _messages.value = "Logged in as ${it.name}. Syncing your list…" }
            }.getOrElse { LoginState.Failed(it.message ?: "Couldn't log in") }
        }
    }

    fun syncNow() = task("Syncing…") { sync.sync().message() }

    /** Downloads the account's list: [ListImport.Mode.MERGE] syncs, [ListImport.Mode.REPLACE] copies AniList exactly. */
    fun download(mode: ListImport.Mode) = task("Downloading your AniList list…") { sync.downloadFromAniList(mode).message() }

    /** Imports [userName]'s public list; with [follow], keeps importing it every few hours while logged out. */
    fun import(userName: String, mode: ListImport.Mode, follow: Boolean) {
        val name = userName.trim().removePrefix("https://anilist.co/user/").trim('/', '@', ' ')
        if (name.isEmpty()) {
            _messages.value = "Enter an AniList user name"
            return
        }
        task("Importing $name's list…") {
            val result = sync.importFrom(name, mode)
            accounts.follow(if (follow) result.userName else null)
            result.message()
        }
    }

    fun stopFollowing() = viewModelScope.launch { accounts.follow(null) }

    fun logout() = viewModelScope.launch {
        accounts.logout()
        _login.value = LoginState.Idle
        _messages.value = "Logged out. Your library stays on this device."
    }

    fun setClientId(id: String) = viewModelScope.launch {
        val trimmed = id.trim()
        if (trimmed.isNotEmpty() && !AniListAuth.isValidClientId(trimmed)) {
            _messages.value = "A client ID is the number shown on the client's page on AniList"
            return@launch
        }
        settings.setAniListClientId(trimmed)
        if (trimmed.isNotEmpty()) _messages.value = "Client ID saved. You can log in now."
    }

    fun setSyncEnabled(enabled: Boolean) = viewModelScope.launch { settings.setSyncEnabled(enabled) }

    private fun task(label: String, block: suspend () -> String) {
        if (busy.value != null) return
        busy.value = label
        viewModelScope.launch {
            _messages.value = try {
                attempt { block() }.getOrElse(::describe)
            } finally {
                busy.update { null }
            }
        }
    }
}
