package io.github.cyberowl7.nagare.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.PlayerView
import dagger.hilt.android.AndroidEntryPoint
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import io.github.cyberowl7.nagare.ui.theme.NagareTheme
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.buildWithAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen player: ExoPlayer with libass rendering for ASS/SSA subtitles (styled typesetting, karaoke) and
 * the FFmpeg audio decoder for codecs Android lacks (AC-3, E-AC-3, DTS, TrueHD).
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlayerActivity : ComponentActivity() {
    @Inject lateinit var settingsRepository: SettingsRepository

    private val vm: PlayerViewModel by viewModels()
    private lateinit var playerView: PlayerView
    private var player: ExoPlayer? = null
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(30_000)
        .setReadTimeoutMs(120_000) // torrent pieces can take a while to arrive

    private var controlsVisible by mutableStateOf(true)
    private var buffering by mutableStateOf(false)
    private var inPip by mutableStateOf(false)
    private var positionMs by mutableLongStateOf(0L)
    private var durationMs by mutableLongStateOf(0L)
    private var loadedGeneration = -1
    private var showSources by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        playerView = PlayerView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setShowSubtitleButton(true)
            setShowNextButton(false)
            setShowPreviousButton(false)
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                controlsVisible = visibility == android.view.View.VISIBLE
                if (!controlsVisible) hideSystemBars()
            })
        }

        setContent {
            NagareTheme {
                PlayerScreen()
            }
        }

        lifecycleScope.launch {
            val settings = settingsRepository.current()
            buildPlayer(settings)
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { s ->
                    val media = s.media
                    if (media != null) load(media) else if (loadedGeneration != -1) unload()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    player?.let { p ->
                        positionMs = p.currentPosition
                        durationMs = p.duration.takeIf { it != C.TIME_UNSET } ?: 0
                        if (p.isPlaying) vm.onProgress(loadedGeneration, positionMs, durationMs)
                    }
                    delay(1_000)
                }
            }
        }
    }

    private fun buildPlayer(settings: AppSettings) {
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val dataSources = DefaultDataSource.Factory(this, httpFactory)
        // Bigger buffers than the defaults (50 s): the torrent fills them as fast as the swarm allows, which rides
        // out slow patches. Playback starts after 1.5 s of data instead of 2.5 s.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 150_000, 1_500, 3_000)
            .setTargetBufferBytes(256 shl 20)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(30_000, true)
            .build()
        val p = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .buildWithAssSupport(
                context = this,
                renderType = AssRenderType.valueOf(settings.subtitleRenderMode.name),
                config = AssHandlerConfig(),
                subtitleView = playerView.subtitleView,
                dataSourceFactory = dataSources,
                extractorsFactory = DefaultExtractorsFactory(),
                renderersFactory = renderers,
            )
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .apply { settings.preferredAudioLanguage.takeIf { it.isNotBlank() }?.let { setPreferredAudioLanguage(it) } }
            .apply { settings.preferredSubtitleLanguage.takeIf { it.isNotBlank() }?.let { setPreferredTextLanguage(it) } }
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                vm.onBufferingChanged(state == Player.STATE_BUFFERING || state == Player.STATE_IDLE, p.duration.takeIf { it != C.TIME_UNSET } ?: 0)
                if (state == Player.STATE_ENDED) vm.onEnded(loadedGeneration, p.duration.coerceAtLeast(0))
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) saveProgress()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { setPictureInPictureParams(pipParams(autoEnter = isPlaying)) }
            }

            override fun onPlayerError(error: PlaybackException) {
                // The on-screen message is a guess from the error code; keep the real cause in logcat.
                Log.w(TAG, "Playback failed: ${error.errorCodeName}", error)
                vm.onPlayerError(loadedGeneration, playbackErrorMessage(error))
            }
        })
        playerView.player = p
        player = p
    }

    private fun load(media: MediaToPlay) {
        val p = player ?: return
        if (media.generation == loadedGeneration) return
        loadedGeneration = media.generation
        httpFactory.setDefaultRequestProperties(media.headers)
        p.setMediaItem(MediaItem.fromUri(media.url), vm.startPosition(media))
        p.prepare()
        p.playWhenReady = true
    }

    /** Another episode or source is being prepared: stop this one (its stream may be closing), keeping its place. */
    private fun unload() {
        saveProgress()
        player?.stop()
        loadedGeneration = -1
    }

    private fun saveProgress() {
        val p = player ?: return
        val duration = p.duration
        if (duration != C.TIME_UNSET && duration > 0) vm.onProgress(loadedGeneration, p.currentPosition, duration, force = true)
    }

    /** singleTask: asked for another episode while open (from PiP, a notification), play that one. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val request = intent.getStringExtra(EXTRA_REQUEST) ?: return
        saveProgress()
        vm.play(PlaybackRequest.decode(request))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            runCatching { enterPictureInPictureMode(pipParams(autoEnter = false)) }
        }
    }

    /** On Android 12+, the system enters PiP by itself when leaving while playing (smoother animation). */
    private fun pipParams(autoEnter: Boolean): PictureInPictureParams {
        // Where the video is on screen: the system animates from there into the PiP window.
        val videoBounds = Rect().takeIf { playerView.getGlobalVisibleRect(it) }
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .apply { videoBounds?.let(::setSourceRectHint) }
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(autoEnter) }
            .build()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        playerView.useController = !isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        saveProgress()
        // Stopped means not visible (a PiP window is only paused): pause. Not only outside PiP, because on Android
        // 8-13 closing the PiP window stops the activity before it leaves PiP mode.
        player?.pause()
    }

    override fun onDestroy() {
        saveProgress()
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun playbackErrorMessage(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        -> "The stream stopped delivering data. The torrent may have too few peers; try another stream."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> "This device can't decode this video format. Try another release, or open it in an external player."
        else -> error.localizedMessage ?: "Playback failed"
    }

    @Composable
    private fun PlayerScreen() {
        val state by vm.state.collectAsStateWithLifecycle()
        val stats by vm.stats.collectAsStateWithLifecycle()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize())
            if (inPip) return@Box

            if (controlsVisible || state.resolving || state.error != null) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                        .safeDrawingPadding()
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(state.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.current?.let {
                            Text(PlayerViewModel.describe(it), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                    if (state.candidates.size > 1) {
                        IconButton(onClick = { showSources = true }) { Icon(Icons.Filled.Layers, "Sources", tint = Color.White) }
                    }
                }
            }

            val showStats = state.isTorrent && (buffering || controlsVisible)
            when {
                state.error != null -> ErrorOverlay(state.error!!, state.nextBest, hasOthers = state.candidates.size > 1)
                state.resolving -> Status(
                    when {
                        state.loadingNext -> "Loading next episode…"
                        state.resolvingText != null && stats == null -> state.resolvingText!!
                        else -> listOfNotNull(state.resolvingText, stats.describe(resolving = true)).joinToString("\n")
                    },
                )
                buffering && state.isTorrent -> Status(stats.describe(resolving = false))
            }
            if (state.slow && state.error == null) {
                SlowBanner(state, stats, Modifier.align(Alignment.BottomCenter))
            }
            val current = stats
            if (showStats && !buffering && current != null) {
                Text(
                    current.short(),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(16.dp),
                )
            }

            val nearEnd = durationMs > 0 && durationMs - positionMs < 90_000
            if (state.hasNextEpisode && (nearEnd || controlsVisible) && state.error == null && !state.resolving) {
                FilledTonalButton(
                    onClick = vm::playNext,
                    enabled = !state.loadingNext,
                    modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 24.dp, bottom = 96.dp),
                ) {
                    Icon(Icons.Filled.SkipNext, null)
                    Text(if (state.loadingNext) "Loading…" else "Next episode", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        if (showSources && state.candidates.isNotEmpty() && !inPip) SourcesSheet(state)
    }

    /** The stream can't keep up: offer the next best one, or the whole list. */
    @Composable
    private fun SlowBanner(state: PlayerUiState, stats: StreamStats?, modifier: Modifier) {
        Surface(
            color = Color.Black.copy(alpha = 0.8f),
            shape = RoundedCornerShape(16.dp),
            modifier = modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "This stream is loading slowly" + (stats?.takeIf { it.state != StreamStats.State.FETCHING_METADATA }?.let { " (${formatRate(it.downloadRate)})" } ?: ""),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                val next = state.nextBest
                Text(
                    if (next != null) "Try ${PlayerViewModel.describe(next)}?" else "Pick another source, or keep waiting.",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (next != null) Button(onClick = vm::tryNextBest) { Text("Switch") }
                    if (state.candidates.size > 1) OutlinedButton(onClick = { showSources = true }) { Text("All sources") }
                    TextButton(onClick = vm::dismissSlow) { Text("Keep waiting") }
                }
            }
        }
    }

    @kotlin.OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SourcesSheet(state: PlayerUiState) {
        ModalBottomSheet(onDismissRequest = { showSources = false }) {
            Text("Sources", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                items(state.candidates, key = { it.key }) { stream ->
                    SourceRow(stream, current = stream.key == state.currentKey, tried = stream.key in state.tried) {
                        showSources = false
                        if (stream.key != state.currentKey) vm.switchTo(stream)
                    }
                }
            }
        }
    }

    @Composable
    private fun SourceRow(stream: Stream, current: Boolean, tried: Boolean, onClick: () -> Unit) {
        ListItem(
            supportingContent = {
                Text(
                    listOfNotNull(
                        PlayerViewModel.describe(stream),
                        stream.sizeBytes?.let { formatBytes(it) },
                        "Direct".takeIf { stream.source is StreamSource.Http },
                        "tried".takeIf { tried },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            trailingContent = { if (current) Icon(Icons.Filled.Check, "Playing") },
            modifier = Modifier.clickable(onClick = onClick),
        ) {
            Text(
                stream.fileName ?: stream.torrentName ?: stream.title.lineSequence().firstOrNull().orEmpty(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    @Composable
    private fun Status(text: String) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text(text, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }

    @Composable
    private fun ErrorOverlay(message: String, next: Stream?, hasOthers: Boolean) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                Text(message, color = Color.White, textAlign = TextAlign.Center)
                if (next != null) {
                    Button(onClick = vm::tryNextBest, modifier = Modifier.padding(top = 16.dp)) {
                        Text("Try ${PlayerViewModel.describe(next)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (hasOthers) {
                        OutlinedButton(onClick = { showSources = true }) { Text("All sources") }
                    } else {
                        OutlinedButton(onClick = { finish() }) { Text("Pick another stream") }
                    }
                    OutlinedButton(onClick = vm::retry) { Text("Retry") }
                }
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST = "request"
        private const val TAG = "NagarePlayer"

        fun intent(context: Context, request: PlaybackRequest): Intent =
            Intent(context, PlayerActivity::class.java).putExtra(EXTRA_REQUEST, request.encode())
    }
}

private fun StreamStats?.describe(resolving: Boolean): String {
    if (this == null) return if (resolving) "Starting…" else "Buffering…"
    return when (state) {
        StreamStats.State.FETCHING_METADATA -> "Finding peers…" + swarm().let { if (it.isNotEmpty()) "\n$it" else "" }
        StreamStats.State.ERROR -> error ?: "Torrent error"
        else -> "Buffering · ${formatBytes(bufferedAheadBytes)} ready\n${swarm()} · ${formatRate(downloadRate)}"
    }
}

/** "24 of 310 peers" when the trackers told us the swarm's size. */
private fun StreamStats.swarm(): String =
    if (swarmPeers > peers) "$peers of $swarmPeers peers" else "$peers peers"

private fun StreamStats.short(): String =
    "${swarm()} · ${formatRate(downloadRate)} · ${(fileProgress * 100).toInt()}%"
