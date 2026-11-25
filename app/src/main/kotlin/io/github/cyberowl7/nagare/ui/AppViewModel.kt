package io.github.cyberowl7.nagare.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** App-wide state the shell needs before any screen: theme, tab bar, and the show for the floating "continue" bar. */
@HiltViewModel
class AppViewModel @Inject constructor(settings: SettingsRepository, activity: ActivityRepository) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The show most recently watched with episodes left: what the floating bar offers to continue. */
    val continueShow: StateFlow<UnfinishedShow?> = activity.feed.map { it.unfinished.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
