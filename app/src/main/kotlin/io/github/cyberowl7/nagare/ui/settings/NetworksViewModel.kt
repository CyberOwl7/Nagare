package io.github.cyberowl7.nagare.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.NetworkProfileStore
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.LimitSuggestion
import io.github.cyberowl7.nagare.core.model.NetworkOutlook
import io.github.cyberowl7.nagare.core.model.NetworkProfile
import io.github.cyberowl7.nagare.core.model.NetworkSpeeds
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.net.CurrentNetwork
import io.github.cyberowl7.nagare.net.NetworkSpeedTracker
import io.github.cyberowl7.nagare.net.SpeedTestState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NetworksState(
    val current: CurrentNetwork? = null,
    val profile: NetworkProfile? = null,
    val outlook: NetworkOutlook? = null,
    val suggestion: LimitSuggestion? = null,
    /** Fewest seeders for a smooth stream, per quality; null = the network is too slow for it. */
    val smoothSeeders: List<Pair<Quality, Int?>> = emptyList(),
    val others: List<NetworkProfile> = emptyList(),
    val test: SpeedTestState = SpeedTestState.Idle,
    /** A torrent streams now: a speed test would measure what's left of the line. */
    val streaming: Boolean = false,
)

@HiltViewModel
class NetworksViewModel @Inject constructor(
    private val tracker: NetworkSpeedTracker,
    private val store: NetworkProfileStore,
    settings: SettingsRepository,
    engine: TorrentEngine,
) : ViewModel() {
    private val maxQuality = settings.settings.map { it.stream.maxQuality }.distinctUntilChanged()
    private val streaming = engine.stats.map { it != null }.distinctUntilChanged()

    val state: StateFlow<NetworksState> = combine(
        combine(tracker.current, tracker.profile, tracker.outlook, ::Triple),
        store.profiles,
        tracker.test,
        streaming,
        maxQuality,
    ) { (current, profile, outlook), all, test, streaming, maxQuality ->
        NetworksState(
            current = current,
            profile = profile,
            outlook = outlook,
            suggestion = profile?.let { NetworkSpeeds.suggestLimits(it, outlook.capacity, maxQuality.takeIf { q -> q != Quality.UNKNOWN } ?: Quality.P1080) },
            smoothSeeders = listOf(Quality.P720, Quality.P1080, Quality.P2160).map { q ->
                q to NetworkSpeeds.seedersForSmooth(q, outlook.capacity, outlook.seedFactor, profile?.downloadLimitKiBps)
            },
            others = all.filter { it.id != current?.id },
            test = test,
            streaming = streaming,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworksState())

    fun runTest() = tracker.runTest()

    fun cancelTest() = tracker.cancelTest()

    fun rename(id: String, name: String) = viewModelScope.launch { store.rename(id, name) }

    /** KiB/s, 0 = unlimited; a null upload limit leaves it to Settings → Torrents. */
    fun setLimits(id: String, downloadKiBps: Int?, uploadKiBps: Int?) = viewModelScope.launch { store.setLimits(id, downloadKiBps, uploadKiBps) }

    fun forget(id: String) = viewModelScope.launch { store.forget(id) }
}
