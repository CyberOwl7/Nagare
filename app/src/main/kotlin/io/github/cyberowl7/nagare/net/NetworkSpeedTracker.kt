package io.github.cyberowl7.nagare.net

import io.github.cyberowl7.nagare.core.data.NetworkProfileStore
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.NetworkOutlook
import io.github.cyberowl7.nagare.core.model.NetworkProfile
import io.github.cyberowl7.nagare.core.model.SpeedSample
import io.github.cyberowl7.nagare.core.model.SustainedRate
import io.github.cyberowl7.nagare.core.sources.SpeedTestClient
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** A speed test's progress. */
sealed interface SpeedTestState {
    data object Idle : SpeedTestState
    data class Running(val uploading: Boolean, val bytesPerSec: Long) : SpeedTestState
    data class Done(val sample: SpeedSample) : SpeedTestState
    data class Failed(val message: String) : SpeedTestState
}

/**
 * Ties networks to torrent streaming: notes each network used, gives the torrent engine that network's rate limits,
 * tells it when the device's address changes, records the speed streams sustain on it, and runs speed tests against it.
 * Started with the app.
 */
@Singleton
class NetworkSpeedTracker @Inject constructor(
    private val monitor: NetworkMonitor,
    private val store: NetworkProfileStore,
    private val engine: TorrentEngine,
    private val speedTest: SpeedTestClient,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    val current: StateFlow<CurrentNetwork?> get() = monitor.current

    /** The profile of the network in use; null until Android reports one, or before it's stored. */
    val profile: StateFlow<NetworkProfile?> = combine(monitor.current, store.profiles) { network, list ->
        network?.let { n -> list.firstOrNull { it.id == n.id } }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** What the network in use promises, to judge streams by. */
    val outlook: StateFlow<NetworkOutlook> = combine(monitor.current, profile) { network, p ->
        NetworkOutlook.of(p, System.currentTimeMillis(), network?.systemDownBytesPerSec, network?.systemUpBytesPerSec)
    }.stateIn(scope, SharingStarted.Eagerly, NetworkOutlook.of(null, System.currentTimeMillis()))

    private val _test = MutableStateFlow<SpeedTestState>(SpeedTestState.Idle)
    val test: StateFlow<SpeedTestState> = _test.asStateFlow()
    private var testJob: Job? = null

    private var started = false
    private var session: StreamSession? = null

    @Synchronized
    fun start() {
        if (started) return
        started = true
        monitor.start()
        scope.launch {
            // Capability updates (bandwidth estimates) come often; store a network only when it or its name changes.
            monitor.current.filterNotNull().distinctUntilChangedBy { Triple(it.id, it.autoName, it.metered) }
                .collect { store.seen(it.id, it.kind, it.autoName, it.metered) }
        }
        scope.launch {
            profile.map { it?.downloadLimitKiBps to it?.uploadLimitKiBps }.distinctUntilChanged()
                .collect { (down, up) -> engine.setNetworkLimits(down, up) }
        }
        scope.launch {
            monitor.current.mapNotNull { it?.addresses?.ifEmpty { null } }.distinctUntilChanged()
                .collect { engine.networkChanged() }
        }
        scope.launch { engine.stats.collect(::onStats) }
    }

    /** Measures the network in use against the speed-test servers and keeps the result with it. */
    fun runTest() {
        if (testJob?.isActive == true) return
        val network = monitor.current.value ?: run {
            _test.value = SpeedTestState.Failed("No network")
            return
        }
        testJob = scope.launch {
            try {
                _test.value = SpeedTestState.Running(uploading = false, bytesPerSec = 0)
                val down = speedTest.download { _test.value = SpeedTestState.Running(false, it) }
                _test.value = SpeedTestState.Running(uploading = true, bytesPerSec = 0)
                val up = speedTest.upload { _test.value = SpeedTestState.Running(true, it) }
                if (monitor.current.value?.id != network.id) {
                    _test.value = SpeedTestState.Failed("The network changed during the test")
                    return@launch
                }
                val sample = SpeedSample(System.currentTimeMillis(), SpeedSample.Source.TEST, down.bytesPerSec, up.bytesPerSec)
                store.record(network.id, sample)
                _test.value = SpeedTestState.Done(sample)
            } catch (e: CancellationException) {
                _test.value = SpeedTestState.Idle
                throw e
            } catch (e: Exception) {
                _test.value = SpeedTestState.Failed(e.message?.takeIf { it.isNotBlank() } ?: "The speed test failed")
            }
        }
    }

    fun cancelTest() {
        testJob?.cancel()
    }

    /** Follows the active stream second by second; when it ends (or the network changes) keeps what it sustained. */
    private suspend fun onStats(stats: StreamStats?) {
        val network = monitor.current.value
        val live = stats?.takeIf { it.state != StreamStats.State.ERROR }
        val running = session
        // A new stream starts its clock again.
        if (running != null && (live == null || network == null || running.networkId != network.id || live.elapsedMs < running.lastElapsedMs)) {
            session = null
            running.sample()?.let { store.record(running.networkId, it) }
        }
        if (live == null || network == null || live.state == StreamStats.State.FETCHING_METADATA) return
        val s = session ?: StreamSession(network.id, profile.value?.downloadLimitKiBps).also { session = it }
        s.add(live)
    }

    private class StreamSession(val networkId: String, private val downloadLimitKiBps: Int?) {
        private val down = SustainedRate()
        private val up = SustainedRate()
        private var seeders: Int? = null
        private var leechers: Int? = null
        var lastElapsedMs = 0L
            private set

        fun add(stats: StreamStats) {
            down.add(stats.downloadRate)
            up.add(stats.uploadRate)
            stats.swarmSeeders.takeIf { it >= 0 }?.let { seeders = it }
            stats.swarmLeechers.takeIf { it >= 0 }?.let { leechers = it }
            lastElapsedMs = stats.elapsedMs
        }

        /** Null for a stream too short to tell, or one that downloaded nothing (it was on disk already). */
        fun sample(): SpeedSample? {
            if (down.count < MIN_SECONDS || down.best <= 0) return null
            val limit = downloadLimitKiBps?.takeIf { it > 0 }?.let { it * 1024L }
            return SpeedSample(
                atMs = System.currentTimeMillis(),
                source = SpeedSample.Source.STREAM,
                downBytesPerSec = down.best,
                upBytesPerSec = up.best,
                seeders = seeders,
                leechers = leechers,
                capped = limit != null && down.best >= limit * 0.9,
            )
        }
    }

    private companion object {
        const val MIN_SECONDS = 15
    }
}
