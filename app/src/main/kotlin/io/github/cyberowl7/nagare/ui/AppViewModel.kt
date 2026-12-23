package io.github.cyberowl7.nagare.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.launcher.ContinueEntry
import io.github.cyberowl7.nagare.launcher.ContinueLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** App-wide state the shell needs before any screen: theme, tab bar, and the show for the floating "continue" bar. */
@OptIn(FlowPreview::class)
@HiltViewModel
class AppViewModel @Inject constructor(
    settings: SettingsRepository,
    activity: ActivityRepository,
    addons: AddonRepository,
    launcher: ContinueLauncher,
) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The show most recently watched with episodes left: what the floating bar offers to continue. */
    val continueShow: StateFlow<UnfinishedShow?> = activity.feed.map { it.unfinished.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _offerSourceSetup = MutableStateFlow(false)

    /** True on a launch without a stream source, until the page about it was closed once: nothing plays without one. */
    val offerSourceSetup: StateFlow<Boolean> = _offerSourceSetup.asStateFlow()

    fun sourceSetupOffered() {
        _offerSourceSetup.value = false
    }

    init {
        viewModelScope.launch {
            _offerSourceSetup.value = attempt { !settings.sourceSetupSeen() && !addons.hasInstalledStreamSource() }.getOrDefault(false)
        }
        // The launcher's shortcuts and widget follow the same list while the app runs; a moment after it settles,
        // since a playing episode saves its progress every few seconds.
        combine(activity.feed.map { it.unfinished }, settings.settings.map { it.titleLanguage }) { shows, lang -> ContinueEntry.of(shows, lang) }
            .distinctUntilChanged()
            .debounce(2_000)
            .onEach { launcher.update(it) }
            .flowOn(Dispatchers.Default)
            .launchIn(viewModelScope)
    }
}
