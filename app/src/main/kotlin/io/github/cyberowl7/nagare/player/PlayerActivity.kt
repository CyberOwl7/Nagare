package io.github.cyberowl7.nagare.player

import android.app.ActivityOptions
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dagger.hilt.android.AndroidEntryPoint
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.BackgroundPlay
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.SkipMode
import io.github.cyberowl7.nagare.core.data.SubtitleEdge
import io.github.cyberowl7.nagare.core.data.SubtitleStyle
import io.github.cyberowl7.nagare.core.data.VideoFit
import io.github.cyberowl7.nagare.core.data.repo.Translation
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Chapters
import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.model.FaithfulSubtitles
import io.github.cyberowl7.nagare.core.model.Refresher
import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.model.TrackMemory
import io.github.cyberowl7.nagare.core.model.TrackPick
import io.github.cyberowl7.nagare.core.model.UsualOpening
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.torrent.LocalStreamServer
import io.github.cyberowl7.nagare.core.torrent.StreamStats
import io.github.cyberowl7.nagare.debug.DebugEventLogger
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.formatRate
import io.github.cyberowl7.nagare.ui.components.rememberLast
import io.github.cyberowl7.nagare.ui.launchSaving
import io.github.cyberowl7.nagare.ui.theme.NagareTheme
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.File
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen player: ExoPlayer with libass rendering for ASS/SSA subtitles (styled typesetting, karaoke) and
 * the FFmpeg audio decoder for codecs Android lacks (AC-3, E-AC-3, DTS, TrueHD), under Nagare's own Compose
 * controls: track and subtitle settings, chapters, skip prompts, gestures, zoom and frame capture.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlayerActivity : ComponentActivity(), PlayerActions {
    @Inject lateinit var settingsRepository: SettingsRepository

    private val vm: PlayerViewModel by viewModels()
    private lateinit var playerView: PlayerView
    private var player: ExoPlayer? = null
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(30_000)
        .setReadTimeoutMs(120_000) // torrent pieces can take a while to arrive

    /** The playing stream's headers (an addon's proxyHeaders); sent with its requests, never to online subtitles. */
    @Volatile private var streamHeaders: Map<String, String> = emptyMap()

    /** Online subtitle files picked this sitting: another host, so the stream's headers (credentials) stay off them. */
    private val foreignUris = java.util.concurrent.ConcurrentHashMap.newKeySet<Uri>()

    private val chrome = PlayerChrome()
    /** Set from what's remembered for the show's release ([Remembered]); for a release that can't be told, kept while the player is open. */
    private val subtitleDelay = SubtitleDelay()
    private val subtitleLines = SubtitleLines()
    private val catchUpRequests = CatchUpRequests()

    /** What's remembered for the loaded media's show, once read; applied to its tracks once ([applyRemembered]). */
    private var remembered: Remembered? = null
    private var appliedRememberedFor = -1

    /** A subtitle file loaded from the phone, for the media of that generation only. */
    private var externalSubtitle: Pair<Int, MediaItem.SubtitleConfiguration>? = null
    private val subtitleLoads = ExternalSubtitleLoads(onLoaded = ::tellSubtitleLoaded, onBroken = ::dropSubtitle)

    /** The subtitles playing before a file was loaded: picked again if the file turns out broken. */
    private var subtitleBefore: TrackPick? = null
    private var subtitlesOffBefore = false

    /** [subtitleBefore] is to be picked once the tracks show up again. */
    private var restoreSubtitle = false

    /** The loaded file's track is to be picked once it shows up. */
    private var selectExternal = false
    /** The media a more faithful translation was looked for without being asked (Settings → Playback). */
    private var translationTriedFor = -1
    private var translationJob: Job? = null
    private val pickSubtitleFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::loadSubtitleFile) }

    private var sleepJob: Job? = null

    /** Volume boost (this sitting only) and night mode (a setting) on the player's sound. */
    private val audioEffects = AudioEffects()
    private var playerSession: PlayerSession? = null
    private var sessionPlayer: StepSeekPlayer? = null

    /** The picture-in-picture window's buttons ([PipControls]). */
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (player == null) return
            when (intent.getIntExtra(PipControls.EXTRA, 0)) {
                PipControls.REWIND -> seekBy(-seekStepMs())
                PipControls.FORWARD -> seekBy(seekStepMs())
                PipControls.TOGGLE -> togglePlay()
            }
        }
    }

    /** Settings → Player: Back while playing goes to picture-in-picture instead of closing. */
    private val backToPip = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = back()
    }

    /**
     * Locked: Back does nothing but show the unlock button. Added after [backToPip], so it goes first; switched in
     * [lock] and [unlock] themselves, so a Back right after locking is caught too.
     */
    private val lockedBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showUnlock()
    }

    private var unlockJob: Job? = null

    /** The video track was turned off for sound-only playback in the background. */
    private var videoOffInBackground = false

    /** On screen, or playing on as sound only: the view model's streams go into the player. Otherwise they wait. */
    private val loads = MutableStateFlow(false)
    private var settings by mutableStateOf(AppSettings())
    private var loadedGeneration = -1
    private var keepingScreenOn = false
    private var readyGeneration = -1

    /** What to do about a playback error before it's shown; see [recover]. */
    private val recovery = PlaybackRecovery()

    /** Whether the loaded media has played (or carries on a stream that had): only then are its errors ridden out. */
    @Volatile
    private var playbackStarted = false

    /** What a stream opened again after errors keeps: whether it was playing, and a subtitle file loaded for it. */
    private class Carried(val playWhenReady: Boolean, val subtitle: MediaItem.SubtitleConfiguration?)
    private var carried: Carried? = null

    /** Direct links go through the disk cache (seeking back and rewatching don't download again); torrents are on disk already. */
    private var useCache = false
    private var lastChapter: Chapter? = null

    private var doubleTapJob: Job? = null
    private var messageJob: Job? = null
    private var popupJob: Job? = null
    private var completedJob: Job? = null
    private var gestureJob: Job? = null
    private var gestureFrom = 0L
    private var gestureTarget = 0L
    private var brightness = 0.5f
    private var volume = 0f
    /** How far an episode or close swipe has gone (px), and whether it has gone far enough to act on release. */
    private var gestureTravel = 0f
    private var gestureArmed = false
    /** The speed to go back to when a touch-and-hold ends; null while not holding. */
    private var speedBeforeHold: Float? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Leaving slides the player back down the way it came, a predictive back gesture included (Android 15+), instead
        // of the system's default, which shrank it into the middle and faded it out with the video gone first.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.player_enter, R.anim.hold)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.hold, R.anim.player_exit)
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this, backToPip)
        onBackPressedDispatcher.addCallback(this, lockedBack)
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(PipControls.ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)

        playerView = PlayerView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            // Transparent around the picture, so the blurred fill (AmbientBackdrop) shows in the bars.
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }

        setContent {
            NagareTheme {
                PlayerScreen()
            }
        }

        lifecycleScope.launch {
            settings = settingsRepository.current()
            buildPlayer(settings)
            applyLook(settings)
            launch {
                settingsRepository.settings.collect {
                    val stepChanged = it.seekStepSeconds != settings.seekStepSeconds
                    settings = it
                    audioEffects.night = it.nightMode
                    if (stepChanged) sessionPlayer?.stepChanged()
                    applyLook(it)
                    backToPip.isEnabled = it.pipOnBack
                    playerSession?.update(it, vm.state.value.hasNextEpisode)
                    updatePip()
                    updateKeepScreenOn()
                }
            }
            launch {
                vm.art.collect { updateMediaMetadata() }
            }
            launch {
                // Also with the sound playing in the background: the next episode follows there too.
                combine(vm.state, loads) { s, on -> s.takeIf { on } }.filterNotNull().collect { s ->
                    val media = s.media
                    if (media != null) load(media, s.isTorrent) else if (loadedGeneration != -1) unload()
                    updateKeepScreenOn()
                    playerSession?.update(settings, s.hasNextEpisode)
                }
            }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.map { it.completedNotice }.distinctUntilChanged().filterNotNull().collect {
                        showCompletedPopup(it)
                        vm.consumeCompletedNotice()
                    }
                }
                vm.state.map { it.notice }.distinctUntilChanged().filterNotNull().collect {
                    showMessage(it)
                    vm.consumeNotice()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var tick = 0
                while (true) {
                    player?.let { p ->
                        chrome.positionMs = p.currentPosition
                        chrome.bufferedMs = p.bufferedPosition
                        chrome.durationMs = p.duration.coerceAtLeast(0)
                        if (tick % 4 == 0 && p.isPlaying) vm.onProgress(loadedGeneration, chrome.positionMs, chrome.durationMs)
                        watchMarkers()
                    }
                    tick++
                    delay(250)
                }
            }
        }
        // Sound only in the background (BackgroundPlay.AUDIO): the ticker above stops with the screen, so the progress
        // saves (and the next episode's preload from half-way) go on from here until it's back.
        lifecycleScope.launch {
            // Only while something plays: paused in the background, there's nothing to wake up for.
            snapshotFlow { chrome.isPlaying }.collectLatest { playing ->
                while (playing) {
                    delay(BACKGROUND_PROGRESS_MS)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue
                    val p = player ?: continue
                    if (p.isPlaying) vm.onProgress(loadedGeneration, p.currentPosition, p.duration.coerceAtLeast(0))
                    playRefresher(vm.state.value, p.currentPosition)
                }
            }
        }
    }

    private fun buildPlayer(settings: AppSettings) {
        val renderers = NagareRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val http = ResolvingDataSource.Factory(StreamRedirects.shared.following(httpFactory)) { spec ->
            val headers = streamHeaders
            when {
                spec.uri in foreignUris -> spec
                // Only Nagare's own server knows this one.
                !useCache && catchUpRequests.isOptional(spec.position) ->
                    spec.withAdditionalHeaders(headers + (LocalStreamServer.MAX_WAIT_HEADER to "${CatchUpRequests.MAX_WAIT_MS}"))
                headers.isEmpty() -> spec
                else -> spec.withAdditionalHeaders(headers)
            }
        }
        val upstream = DefaultDataSource.Factory(this, http)
        val cached = CacheDataSource.Factory()
            .setCache(MediaCache.get(this))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val dataSources = DataSource.Factory { if (useCache) cached.createDataSource() else upstream.createDataSource() }
        // Up to 150 s ahead (the default is 50 s), which rides out slow patches of an online stream; playback starts
        // after 1.5 s of data instead of 2.5 s. The buffer lives in the Java heap, so its size is a share of the heap:
        // a fast torrent filled a 256 MB buffer within a minute, the whole heap of a Pixel 10 Pro, and Nagare ran out
        // of memory (owner's debug log). A torrent needs little of it: its pieces are on disk, read ahead.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 150_000, 1_500, 3_000)
            .setTargetBufferBytes(playerBufferBytes(Runtime.getRuntime().maxMemory()))
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(30_000, true)
            .build()
        val step = settings.seekStepSeconds * 1000L
        // ass-media's buildWithAssSupport, spelled out so its renderer factory can shift subtitles (SubtitleDelay).
        val renderType = AssRenderType.valueOf(settings.subtitleRenderMode.name)
        val assHandler = AssHandler(renderType, AssHandlerConfig())
        val assParsers = AssSubtitleParserFactory(assHandler)
        val extractors = DefaultExtractorsFactory()
            .withSubtitleCatchUp(assParsers, assHandler, subtitleLines, catchUpRequests) { subtitleDelay.us }
        val mediaSources = DefaultMediaSourceFactory(dataSources, extractors)
            .setSubtitleParserFactory(subtitleLines.external(assParsers))
            // Many quiet retries of a dropped load before it becomes an error (see LoadRetry).
            .setLoadErrorHandlingPolicy(StreamLoadErrorPolicy({ playbackStarted }, subtitleLoads))
        val p = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            // Other apps' sound: music stops for the player, a call or another player pauses it, a notification lowers it.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            // Headphones unplugged or disconnected: pause, rather than play on from the speaker.
            .setHandleAudioBecomingNoisy(true)
            // With the screen off (sound only in the background), the processor and Wi-Fi stay on while it plays.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(step)
            .setSeekForwardIncrementMs(step)
            .setMediaSourceFactory(mediaSources)
            .setRenderersFactory(SubtitleDelayRenderersFactory(renderers, assHandler, subtitleDelay, subtitleLines))
            .build()
        if (renderType == AssRenderType.OVERLAY_CANVAS || renderType == AssRenderType.OVERLAY_OPEN_GL) {
            playerView.subtitleView?.withAssSupport(assHandler)
        }
        assHandler.init(p)
        p.addAnalyticsListener(subtitleLoads)
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                // The player view learns the picture's shape from the video size, which this mode doesn't report: the
                // video would take the whole screen, with black bars of its own over the blurred sides.
                if (renderType == AssRenderType.EFFECTS_OPEN_GL) {
                    playerView.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)?.setAspectRatio(shownSize(format).ratio)
                }
                updatePip()
            }
        })
        // Debug mode: every player event (formats, decoders, buffering, dropped frames, errors) into the debug log.
        if (DebugLog.enabled) p.addAnalyticsListener(DebugEventLogger())
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .apply { settings.preferredAudioLanguage.takeIf { it.isNotBlank() }?.let { setPreferredAudioLanguage(it) } }
            .apply { settings.preferredSubtitleLanguage.takeIf { it.isNotBlank() }?.let { setPreferredTextLanguage(it) } }
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                chrome.buffering = state == Player.STATE_BUFFERING
                val duration = p.duration.coerceAtLeast(0)
                vm.onBufferingChanged(state == Player.STATE_BUFFERING || state == Player.STATE_IDLE, duration)
                if (state == Player.STATE_READY) playbackStarted = true
                if (state == Player.STATE_READY && readyGeneration != loadedGeneration && duration > 0) {
                    readyGeneration = loadedGeneration
                    vm.onReady(loadedGeneration, duration)
                    findTranslationUnasked()
                }
                if (state == Player.STATE_ENDED) {
                    MediaCache.pin(null)
                    // A refresher isn't the episode the timer waits for.
                    val sleeping = chrome.sleep == SleepTimer.EndOfEpisode && vm.state.value.refresher == null
                    vm.onEnded(loadedGeneration, p.duration.coerceAtLeast(0), autoNext = !sleeping)
                    if (sleeping) {
                        setSleepTimer(SleepTimer.Off)
                        showMessage("Sleep timer: stopped after the episode")
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                chrome.isPlaying = isPlaying
                vm.onPlayingChanged(loadedGeneration, isPlaying)
                if (!isPlaying) saveProgress()
                updatePip()
            }

            override fun onRenderedFirstFrame() {
                chrome.firstFrame = true
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks()
                applyRemembered()
                selectExternalSubtitle()
                restoreSubtitle()
            }

            override fun onEvents(player: Player, events: Player.Events) = updateKeepScreenOn()

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                chrome.speed = playbackParameters.speed
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) = updatePip()

            override fun onAudioSessionIdChanged(audioSessionId: Int) = audioEffects.attach(audioSessionId)

            override fun onPlayerError(error: PlaybackException) {
                // The on-screen message is a guess from the error code; keep the real cause in logcat.
                Log.w(TAG, "Playback failed: ${error.errorCodeName}", error)
                recover(p, error)
            }
        })
        playerView.player = p
        player = p
        audioEffects.night = settings.nightMode
        audioEffects.attach(p.audioSessionId)
        sessionPlayer = StepSeekPlayer(p, ::seekStepMs, ::seekBy)
        playerSession = PlayerSession(this, sessionPlayer!!, onNext = vm::playNext, onClose = ::finish).also { it.update(settings, vm.state.value.hasNextEpisode) }
    }

    /**
     * A stream hiccup that got past the load retries: prepared again where it was, or the stream opened again, as
     * Retry would ([PlaybackRecovery]); the error shows only when that doesn't help.
     */
    private fun recover(p: ExoPlayer, error: PlaybackException) {
        val generation = loadedGeneration
        DebugLog.log("player") { "error ${error.errorCodeName} (media $generation): ${causeChain(error)}" }
        // The previous media failing while another is prepared isn't this one's error.
        if (!vm.isCurrent(generation)) return vm.onPlayerError(generation, playbackErrorMessage(error))
        // An error before anything played (a dead link, a host that's down) shows at once, as before.
        when (val action = recovery.onError(playbackStarted && recoverable(error))) {
            PlaybackRecovery.Action.REPREPARE -> {
                val wait = PlaybackRecovery.REPREPARE_DELAY_MS
                DebugLog.log("player") { "recovering: preparing media $generation again in $wait ms" }
                lifecycleScope.launch {
                    delay(wait)
                    // Unless something else was loaded meanwhile, or it already recovered.
                    if (player === p && loadedGeneration == generation && p.playerError != null) p.prepare()
                }
            }
            PlaybackRecovery.Action.REOPEN -> {
                DebugLog.log("player") { "recovering: opening the stream of media $generation again" }
                saveProgress()
                val subtitle = externalSubtitle?.takeIf { it.first == generation }?.second
                carried = Carried(p.playWhenReady, subtitle)
                if (!vm.reconnect(generation)) {
                    carried = null
                    vm.onPlayerError(generation, playbackErrorMessage(error))
                }
            }
            PlaybackRecovery.Action.GIVE_UP -> {
                DebugLog.log("player") { "not recovering from ${error.errorCodeName}: $action" }
                vm.onPlayerError(generation, playbackErrorMessage(error))
            }
        }
    }

    /** The error and its causes, for the debug log. */
    private fun causeChain(error: Throwable): String =
        generateSequence(error) { it.cause.takeIf { c -> c !== it } }.take(4).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message}" }

    /**
     * Errors worth trying again: the source's (dropped connections, timeouts, bad responses), a malformed container
     * (bytes that weren't right yet) and a decoder that failed on such bytes or lost its resources. Not a format the
     * device can't decode, a container it doesn't support, or a URL it may not open.
     */
    private fun recoverable(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        -> true
        else -> false
    }

    /** The seek step as set now; the player's own increments are fixed when it's built. */
    private fun seekStepMs(): Long = settings.seekStepSeconds * 1000L

    /** The notification's title and picture for what's loaded (the art may arrive after the stream). */
    private fun mediaItem(url: String): MediaItem = MediaItem.Builder()
        .setUri(url)
        .setMediaMetadata(PlayerSession.metadata(vm.state.value.title, vm.art.value, settings.notification.artwork))
        .setSubtitleConfigurations(listOfNotNull(externalSubtitle?.takeIf { it.first == loadedGeneration }?.second))
        .build()

    private fun updateMediaMetadata() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val url = item.localConfiguration?.uri?.toString() ?: return
        // Same stream, new metadata: ExoPlayer swaps it in without interrupting playback.
        runCatching { p.replaceMediaItem(p.currentMediaItemIndex, mediaItem(url)) }
    }

    private fun load(media: MediaToPlay, isTorrent: Boolean) {
        val p = player ?: return
        if (media.generation == loadedGeneration) return
        loadedGeneration = media.generation
        // A stream opened again after errors carries on as it was; anything else starts afresh.
        val carry = carried.takeIf { media.reconnected }
        carried = null
        playbackStarted = media.reconnected
        if (!media.reconnected) recovery.reset()
        externalSubtitle = carry?.subtitle?.let { media.generation to it }
        selectExternal = carry?.subtitle != null
        restoreSubtitle = false
        remembered = null
        loadRemembered(media.generation)
        useCache = !isTorrent
        // What's downloaded of this episode stays in the cache until it ends or the player closes.
        MediaCache.pin(if (isTorrent) null else media.url)
        // Of the episode before; a reconnect is the same episode.
        if (!media.reconnected) {
            chrome.handledSkips = emptySet()
            chrome.dismissedSkips = emptySet()
            chrome.nextDismissed = false
            chrome.openingSkippedFromMs = null
            chrome.onlineSubtitles = null
            chrome.translations = null
            chrome.noTranslation = null
        }
        translationJob?.cancel()
        chrome.findingTranslation = false
        lastChapter = null
        streamHeaders = media.headers
        chrome.firstFrame = false
        subtitleLines.clear()
        p.setMediaItem(mediaItem(media.url), vm.startPosition(media))
        p.prepare()
        // Paused (by the user, the sleep timer) stays paused.
        p.playWhenReady = carry?.playWhenReady ?: true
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
        if (duration > 0) vm.onProgress(loadedGeneration, p.currentPosition, duration, force = true)
    }

    private fun refreshTracks() {
        val p = player ?: return
        chrome.audio = PlayerTracks.options(p.currentTracks, C.TRACK_TYPE_AUDIO)
        chrome.subtitles = PlayerTracks.options(p.currentTracks, C.TRACK_TYPE_TEXT)
        chrome.video = PlayerTracks.options(p.currentTracks, C.TRACK_TYPE_VIDEO)
        chrome.subtitlesOff = PlayerTracks.subtitlesOff(p)
        catchUpRequests.wanted = !chrome.subtitlesOff && chrome.subtitles.none { it.external && it.selected }
    }

    /** Reads what's remembered for [generation]'s show: its subtitle delay applies at once, its tracks once known. */
    private fun loadRemembered(generation: Int) {
        lifecycleScope.launch {
            val r = vm.remembered(generation) ?: return@launch
            if (generation != loadedGeneration) return@launch
            remembered = r
            chrome.subtitleDelayRemembered = r.release != null
            // A release that can't be told apart keeps the delay of the player's earlier episodes, as before.
            if (r.release != null) setSubtitleDelay(r.playback.delayFor(r.release))
            applyRemembered()
        }
    }

    /**
     * Once per media: the audio and subtitle tracks the user picked for this show, where this release has a track
     * that clearly matches ([TrackMemory]); otherwise the automatic pick stays.
     */
    private fun applyRemembered() {
        val p = player ?: return
        val r = remembered ?: return
        if (r.generation != loadedGeneration || appliedRememberedFor == loadedGeneration) return
        val tracks = p.currentTracks
        if (tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO || it.type == C.TRACK_TYPE_TEXT }) return
        appliedRememberedFor = loadedGeneration
        val saved = r.playback
        saved.audio?.let { PlayerTracks.applyRemembered(p, PlayerTracks.options(tracks, C.TRACK_TYPE_AUDIO), it) }
        // Subtitles turned off earlier in this sitting come back on for the remembered track.
        if (saved.subtitlesOff) PlayerTracks.turnSubtitlesOff(p)
        else saved.subtitle?.let { PlayerTracks.applyRemembered(p, PlayerTracks.options(tracks, C.TRACK_TYPE_TEXT), it) }
        refreshTracks()
        findTranslationUnasked()
    }

    /** The user picked [option] in the tracks panel: played, and remembered for the show (not a loaded file). */
    private fun pickTrack(option: TrackOption) {
        val p = player ?: return
        PlayerTracks.select(p, option)
        if (option.external) return
        when (option.type) {
            C.TRACK_TYPE_AUDIO -> vm.rememberAudio(option.pick)
            C.TRACK_TYPE_TEXT -> vm.rememberSubtitle(option.pick)
        }
    }

    /** Adds the subtitle file at [uri] to the episode playing, and picks it. */
    private fun loadSubtitleFile(uri: Uri) {
        if (!canAddSubtitle()) {
            showMessage("Wait for the episode to start, then load the file")
            return
        }
        val name = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitles"
        val mime = subtitleMimeType(name) ?: run {
            showMessage("Pick an .ass, .ssa, .srt or .vtt file")
            return
        }
        addSubtitle(uri, mime, "File · " + name.substringBeforeLast('.'))
    }

    /** Asks the addons for this episode's subtitles (and lists the stream's own); the tracks panel shows them. */
    private fun findSubtitlesOnline() {
        val generation = loadedGeneration
        chrome.findingSubtitles = true
        lifecycleScope.launch {
            val found = vm.findSubtitles()
            chrome.findingSubtitles = false
            if (loadedGeneration != generation) return@launch
            found.onSuccess { chrome.onlineSubtitles = it }
                .onFailure { showMessage("Couldn't find subtitles: ${it.message}") }
        }
    }

    /** Loads [link] like a file from the phone (it replaces one loaded before). */
    private fun loadOnlineSubtitle(link: SubtitleLink) {
        val uri = link.url.toUri()
        foreignUris += uri
        addSubtitle(uri, onlineSubtitleMimeType(link.url), "${subtitleLanguage(link.lang)} · ${link.addonName}")
    }

    /**
     * Settings → Playback → Prefer faithful translations: once per media, when it plays and the show's remembered
     * tracks were applied. Not over subtitles the user chose for the show, turned off or loaded, nor for another language.
     */
    private fun findTranslationUnasked() {
        val generation = loadedGeneration
        if (!settings.faithfulSubtitles || vm.state.value.refresher != null || generation == -1 || translationTriedFor == generation) return
        if (readyGeneration != generation || appliedRememberedFor != generation) return
        translationTriedFor = generation
        val showing = chrome.subtitles.firstOrNull { it.selected }
        if (!FaithfulSubtitles.mayReplace(settings.preferredSubtitleLanguage, showing != null, showing?.language)) return
        if (remembered?.playback?.subtitle != null || chrome.subtitlesOff || externalSubtitle?.first == generation) return
        findTranslation(asked = false)
    }

    /**
     * Swaps the subtitles for a translation closer to the Japanese: the file's own honorifics track if it has one, else
     * one from another release ([PlayerViewModel.findTranslation]). When not [asked] for by hand, it only speaks up if it
     * found one, and only takes one whose timing was checked.
     */
    private fun findTranslation(asked: Boolean) {
        val p = player ?: return
        if (!canAddSubtitle()) {
            if (asked) showMessage("Wait for the episode to start, then look for a translation")
            return
        }
        val showing = chrome.subtitles.firstOrNull { it.selected }
        val honorifics = chrome.subtitles.firstOrNull { !it.external && FaithfulSubtitles.isEnglishHonorifics(it.language, it.label, it.forced) }
        if (honorifics != null && !(asked && honorifics.selected)) {
            if (honorifics.selected) return
            if (asked) pickTrack(honorifics) else PlayerTracks.select(p, honorifics)
            showMessage("Switched to this file's subtitles with honorifics")
            return
        }
        val generation = loadedGeneration
        translationJob?.cancel()
        chrome.findingTranslation = true
        translationJob = lifecycleScope.launch {
            val found = vm.findTranslation(showing?.takeIf { !it.external }?.label)
            chrome.findingTranslation = false
            if (loadedGeneration != generation) return@launch
            val results = found.getOrElse {
                if (asked) showMessage("Couldn't look for a translation: ${it.message}")
                return@launch
            }
            chrome.translations = results.others
            val best = results.best
            chrome.noTranslation = if (best == null) results.search.whyNone() else null
            // What the user picked meanwhile stays.
            val unchanged = chrome.subtitles.firstOrNull { it.selected }?.let { it.group == showing?.group && it.index == showing?.index } ?: (showing == null)
            when {
                best != null && (asked || best.timed && unchanged && !chrome.subtitlesOff) -> loadTranslation(best)
                asked && results.others.isEmpty() -> showMessage(results.search.whyNone())
                asked -> showMessage(results.search.whyNone() + ". Other fan translations are listed to try")
            }
        }
    }

    /** Loads [translation] in place of the subtitles playing. */
    private fun loadTranslation(translation: Translation) {
        val generation = loadedGeneration
        lifecycleScope.launch {
            val file = attempt { withContext(Dispatchers.IO) { TranslationFiles.write(cacheDir, translation) } }.getOrElse {
                showMessage("Couldn't save the subtitles: ${it.message}")
                return@launch
            }
            if (loadedGeneration != generation) return@launch
            addSubtitle(file.toUri(), subtitleMimeType(file.name) ?: return@launch, translation.name + if (translation.timed) "" else " (timing not checked)")
        }
    }

    /** Whether an episode is loaded and playing far enough to take a subtitle file. */
    private fun canAddSubtitle() = player?.currentMediaItem != null && loadedGeneration != -1

    /** Adds the subtitles at [uri] to the episode playing, prepared again where it was, and picks them once they show. */
    private fun addSubtitle(uri: Uri, mime: String, label: String) {
        if (!canAddSubtitle()) return
        val p = player ?: return
        val current = p.currentMediaItem ?: return
        val config = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setId(PlayerTracks.EXTERNAL_ID)
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        // Of a file loaded over another one, what played before the first.
        if (externalSubtitle?.first != loadedGeneration) {
            subtitleBefore = chrome.subtitles.firstOrNull { it.selected }?.pick
            subtitlesOffBefore = chrome.subtitlesOff
        }
        externalSubtitle = loadedGeneration to config
        subtitleLoads.added(uri)
        selectExternal = true
        restoreSubtitle = false
        // Same stream, now with the file: prepared again where it was.
        val position = p.currentPosition
        val playing = p.playWhenReady
        subtitleLines.clear()
        p.setMediaItem(current.buildUpon().setSubtitleConfigurations(listOf(config)).build(), position)
        p.prepare()
        p.playWhenReady = playing
        chrome.panel = Panel.NONE
    }

    private fun tellSubtitleLoaded() {
        // Its track may not be listed yet: a small file loads sooner than the episode is prepared.
        showMessage("Subtitles loaded: ${externalSubtitle?.second?.label ?: return}")
    }

    /** The added subtitle file can't be loaded: taken out again, and what played before it picked. */
    private fun dropSubtitle() {
        val p = player ?: return
        if (externalSubtitle?.first != loadedGeneration) return
        val current = p.currentMediaItem ?: return
        DebugLog.log("player") { "the added subtitles can't be loaded, taken out again" }
        externalSubtitle = null
        selectExternal = false
        restoreSubtitle = true
        val position = p.currentPosition
        val playing = p.playWhenReady
        subtitleLines.clear()
        p.setMediaItem(current.buildUpon().setSubtitleConfigurations(emptyList()).build(), position)
        p.prepare()
        p.playWhenReady = playing
        showMessage("Those subtitles couldn't be loaded")
    }

    /** After [dropSubtitle], once the episode's own tracks show up: what played before the file. */
    private fun restoreSubtitle() {
        if (!restoreSubtitle) return
        val p = player ?: return
        val tracks = p.currentTracks
        if (tracks.isEmpty || PlayerTracks.options(tracks, C.TRACK_TYPE_TEXT).any { it.external }) return
        restoreSubtitle = false
        if (subtitlesOffBefore) PlayerTracks.turnSubtitlesOff(p)
        else subtitleBefore?.let { PlayerTracks.applyRemembered(p, PlayerTracks.options(tracks, C.TRACK_TYPE_TEXT), it) }
        refreshTracks()
    }

    /** Once the loaded file's track shows up: picks it. */
    private fun selectExternalSubtitle() {
        if (!selectExternal) return
        val p = player ?: return
        val option = PlayerTracks.options(p.currentTracks, C.TRACK_TYPE_TEXT).firstOrNull { it.external } ?: return
        selectExternal = false
        PlayerTracks.select(p, option)
        refreshTracks()
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** Starts, changes or stops ([SleepTimer.Off]) the sleep timer. */
    private fun setSleepTimer(timer: SleepTimer) {
        sleepJob?.cancel()
        sleepJob = null
        player?.volume = 1f
        chrome.sleep = timer
        if (timer !is SleepTimer.After) return
        sleepJob = lifecycleScope.launch {
            while (true) {
                val left = timer.endsAt - SystemClock.elapsedRealtime()
                chrome.sleepLeftMs = left.coerceAtLeast(0)
                // The last seconds fade the sound out, so it doesn't stop with a jolt.
                player?.volume = if (left < SLEEP_FADE_MS) (left.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f) else 1f
                if (left <= 0) break
                delay(if (left < SLEEP_FADE_MS) 100 else 1_000)
            }
            player?.pause()
            player?.volume = 1f
            chrome.sleep = SleepTimer.Off
            sleepJob = null
            showMessage("Sleep timer: paused")
        }
    }

    private fun startSleepTimer(minutes: Int) {
        setSleepTimer(SleepTimer.After(minutes, SystemClock.elapsedRealtime() + minutes * 60_000L))
        showMessage("Pausing in $minutes minutes")
    }

    /** Subtitle style and picture fit from the settings. */
    private fun applyLook(s: AppSettings) {
        playerView.resizeMode = when (s.videoFit) {
            VideoFit.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            VideoFit.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            VideoFit.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        val view = playerView.subtitleView ?: return
        val style = s.subtitleStyle
        val edge = when (style.edge) {
            SubtitleEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
            SubtitleEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            SubtitleEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        }
        view.setStyle(
            CaptionStyleCompat(
                style.textColor,
                style.backgroundColor,
                android.graphics.Color.TRANSPARENT,
                edge,
                android.graphics.Color.BLACK,
                if (style.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT,
            ),
        )
        // A style the user changed wins over the colours a subtitle file sets; the default leaves them alone.
        view.setApplyEmbeddedStyles(style == SubtitleStyle())
        view.setApplyEmbeddedFontSizes(false)
        view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.scale)
        view.setBottomPaddingFraction(style.bottomOffset)
    }

    /** Auto-skips, and pops up the chapter's name when a new one starts. */
    private fun watchMarkers() {
        val s = vm.state.value
        val position = chrome.positionMs
        if (s.refresher != null) return playRefresher(s, position)
        val chapter = Chapters.at(s.chapters, position)
        if (chapter != lastChapter) {
            val previous = lastChapter
            lastChapter = chapter
            if (chapter != null && s.chapters.size > 1 && (previous != null || position > 1_000)) {
                val n = s.chapters.indexOf(chapter) + 1
                showChapterPopup("Chapter $n of ${s.chapters.size}" + chapter.title.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
            }
        }
        if (settings.skipMode == SkipMode.AUTO && chrome.isPlaying) {
            pendingSkip(s.skips, position, chrome.handledSkips)?.let { segment ->
                chrome.handledSkips = chrome.handledSkips + segment
                player?.seekTo(segment.endMs)
                showMessage("Skipped the ${segment.type.label}", "Undo") { player?.seekTo(segment.startMs) }
            }
        }
    }

    /** Takes the refresher from one scene to the next, and on to its episode after the last. */
    private fun playRefresher(s: PlayerUiState, positionMs: Long) {
        val scenes = s.refresher?.scenes ?: return
        // Not while another source of it is being loaded: the position is the one before's.
        if (s.media?.generation != loadedGeneration || !chrome.isPlaying) return
        when (val step = Refresher.step(scenes, positionMs)) {
            Refresher.Step.Play -> Unit
            is Refresher.Step.Jump -> player?.seekTo(step.ms)
            Refresher.Step.Done -> vm.finishRefresher()
        }
    }

    private fun showChapterPopup(text: String) {
        chrome.chapterPopup = text
        popupJob = popupJob.restartAfter(3_000) { chrome.chapterPopup = null }
    }

    private fun showCompletedPopup(text: String) {
        chrome.completedPopup = text
        completedJob = completedJob.restartAfter(3_000) { chrome.completedPopup = null }
    }

    private fun showMessage(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        chrome.message = PlayerMessage(text, action, onAction?.let { run -> { chrome.message = null; run() } })
        messageJob = messageJob.restartAfter(if (action != null) 6_000L else 3_000L) { chrome.message = null }
    }

    // --- PlayerActions ---

    /** Back (the top bar's or the system's): to picture-in-picture while playing, when set so; otherwise closes. */
    override fun back() {
        if (settings.pipOnBack && player?.isPlaying == true && !chrome.inPip && supportsPip()) enterPip() else finish()
    }

    private fun supportsPip() = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) overridePendingTransition(R.anim.hold, R.anim.player_exit)
    }

    override fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
        touched()
    }

    override fun seekBy(deltaMs: Long) {
        val p = player ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    override fun seekTo(positionMs: Long) {
        val p = player ?: return
        val duration = p.duration.takeIf { it > 0 }
        val target = positionMs.coerceAtLeast(0).let { if (duration != null) it.coerceAtMost((duration - 500).coerceAtLeast(0)) else it }
        p.seekTo(target)
        chrome.positionMs = target
        touched()
    }

    override fun doubleTapSeek(deltaMs: Long) {
        // Taps on the same side add up; the other side starts over.
        chrome.doubleTapMs = if (chrome.doubleTapMs != 0L && (chrome.doubleTapMs > 0) == (deltaMs > 0)) chrome.doubleTapMs + deltaMs else deltaMs
        seekBy(deltaMs)
        doubleTapJob = doubleTapJob.restartAfter(800) { chrome.doubleTapMs = 0 }
    }

    override fun open(panel: Panel) {
        if (panel == Panel.TRACKS) refreshTracks()
        chrome.panel = panel
        touched()
    }

    override fun screenshot() {
        val p = player ?: return
        val surface = playerView.videoSurfaceView as? SurfaceView
        val size = pictureSize(p)
        if (surface == null || size.width <= 0 || size.height <= 0) {
            showMessage("No video frame to save yet")
            return
        }
        val name = vm.state.value.title + " " + formatClock(p.currentPosition).replace(':', '.')
        lifecycleScope.launch {
            try {
                val bitmap = FrameCapture.grab(surface, (size.width * size.pixelWidthHeightRatio).roundToInt(), size.height)
                val uri = try {
                    FrameCapture.save(this@PlayerActivity, bitmap, name)
                } finally {
                    bitmap.recycle()
                }
                val where = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "Frame saved to Pictures/Nagare" else "Frame saved"
                showMessage(where, "Share") { runCatching { startActivity(FrameCapture.shareIntent(uri)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Frame capture failed", e)
                showMessage("Couldn't save the frame" + (e.message?.let { ": $it" } ?: ""))
            }
        }
    }

    override fun enterPip() {
        if (!supportsPip()) {
            showMessage("Picture in picture isn't available on this device")
            return
        }
        startPip()
    }

    private fun startPip() = runCatching { enterPictureInPictureMode(pipParams(autoEnter = false)) }

    override fun playNext() {
        if (vm.state.value.hasNextEpisode) vm.playNext() else showMessage("No next episode")
    }

    override fun playPrevious() {
        vm.playPrevious()?.let(::showMessage)
    }

    private fun skip(segment: SkipSegment) {
        chrome.handledSkips = chrome.handledSkips + segment
        seekTo(segment.endMs)
    }

    override fun toggleControls() {
        chrome.controlsVisible = !chrome.controlsVisible
        if (!chrome.controlsVisible) hideSystemBars()
        touched()
    }

    override fun hideControls(): Boolean {
        if (!chrome.controlsVisible) return false
        toggleControls()
        return true
    }

    /** "Skip opening" where no opening is marked: as far as one usually lasts, and back again with Undo. */
    private fun skipUsualOpening() {
        val from = player?.currentPosition ?: return
        chrome.openingSkippedFromMs = from
        seekTo(from + UsualOpening.SKIP_MS)
        showMessage("Skipped ${formatClock(UsualOpening.SKIP_MS)}", "Undo") {
            chrome.openingSkippedFromMs = null
            seekTo(from)
        }
    }

    override fun touched() {
        chrome.interaction++
    }

    override fun lock() {
        chrome.panel = Panel.NONE
        chrome.controlsVisible = false
        chrome.locked = true
        lockedBack.isEnabled = true
        hideSystemBars()
        showUnlock()
    }

    override fun unlock() {
        unlockJob?.cancel()
        chrome.locked = false
        chrome.unlockShown = false
        lockedBack.isEnabled = false
        chrome.controlsVisible = true
        touched()
    }

    override fun showUnlock() {
        if (!chrome.locked) return
        chrome.unlockShown = true
        unlockJob = unlockJob.restartAfter(UNLOCK_SHOWN_MS) { chrome.unlockShown = false }
    }

    override fun toggleKeepScreenOn() {
        val on = !settings.keepScreenOn
        // At once, so a second tap before the save comes back flips it back.
        settings = settings.copy(keepScreenOn = on)
        updateKeepScreenOn()
        save { setKeepScreenOn(on) }
        showMessage(if (on) "The screen stays on while the player is open" else "The screen may sleep while paused")
    }

    override fun gestureStart(kind: GestureKind) {
        when (kind) {
            GestureKind.SEEK -> {
                gestureFrom = player?.currentPosition ?: 0
                gestureTarget = gestureFrom
            }
            GestureKind.BRIGHTNESS -> {
                val current = window.attributes.screenBrightness
                brightness = if (current >= 0) current else runCatching {
                    Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                }.getOrDefault(0.5f)
            }
            GestureKind.VOLUME -> {
                val audio = getSystemService(AudioManager::class.java)
                volume = audio?.let { it.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) } ?: 0f
            }
            GestureKind.EPISODE, GestureKind.CLOSE -> {
                gestureTravel = 0f
                gestureArmed = false
            }
        }
        gestureJob?.cancel()
    }

    override fun gestureDrag(kind: GestureKind, dx: Float, dy: Float, width: Float, height: Float) {
        when (kind) {
            GestureKind.SEEK -> {
                val duration = chrome.durationMs.takeIf { it > 0 } ?: return
                // The full width is 90 s (less for short videos), so a swipe can land on a precise moment.
                val range = minOf(SWIPE_SEEK_RANGE_MS, duration)
                gestureTarget = (gestureTarget + (dx / width * range).toLong()).coerceIn(0, duration)
                chrome.gesture = GestureFeedback.Seek(gestureTarget, gestureTarget - gestureFrom)
            }
            GestureKind.BRIGHTNESS -> {
                brightness = (brightness - dy / (height * 0.8f)).coerceIn(0.01f, 1f)
                window.attributes = window.attributes.apply { screenBrightness = brightness }
                chrome.gesture = GestureFeedback.Brightness(brightness)
            }
            GestureKind.VOLUME -> {
                val audio = getSystemService(AudioManager::class.java) ?: return
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                volume = (volume - dy / (height * 0.8f)).coerceIn(0f, 1f)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * max).roundToInt(), 0)
                chrome.gesture = GestureFeedback.Volume(volume)
            }
            GestureKind.EPISODE -> {
                gestureTravel += dx
                gestureArmed = abs(gestureTravel) >= width * ACTION_SWIPE_SHARE
                val label = if (gestureTravel >= 0) "Next episode" else "Previous episode"
                chrome.gesture = GestureFeedback.Action(label, gestureArmed)
            }
            GestureKind.CLOSE -> {
                gestureTravel = (gestureTravel + dy).coerceAtLeast(0f)
                gestureArmed = gestureTravel >= height * ACTION_SWIPE_SHARE
                chrome.gesture = GestureFeedback.Action("Close the player", gestureArmed)
            }
        }
    }

    override fun gestureEnd(kind: GestureKind) {
        when (kind) {
            GestureKind.SEEK -> if (gestureTarget != gestureFrom) seekTo(gestureTarget)
            // Let go short of the mark: nothing happens.
            GestureKind.EPISODE -> if (gestureArmed) {
                if (gestureTravel > 0) playNext() else playPrevious()
            }
            GestureKind.CLOSE -> if (gestureArmed) {
                finish()
                return
            }
            else -> {}
        }
        clearGestureSoon()
    }

    override val holding get() = speedBeforeHold != null

    override fun holdStart(): Boolean {
        val target = settings.gestures.holdSpeed
        if (target <= 0f || player?.isPlaying != true || speedBeforeHold != null) return false
        speedBeforeHold = chrome.speed
        setSpeed(target)
        gestureJob?.cancel()
        chrome.gesture = GestureFeedback.Action("${speedLabel(target)} while held", armed = true)
        return true
    }

    override fun holdEnd() {
        val before = speedBeforeHold ?: return
        speedBeforeHold = null
        setSpeed(before)
        clearGestureSoon()
    }

    override fun pinch(zoomChange: Float) {
        setZoom(chrome.zoom * zoomChange)
        chrome.gesture = GestureFeedback.Zoom(chrome.zoom)
        clearGestureSoon()
    }

    /** Cancels this job and runs [block] after [ms]: how the player's brief overlays clear themselves. */
    private fun Job?.restartAfter(ms: Long, block: () -> Unit): Job {
        this?.cancel()
        return lifecycleScope.launch {
            delay(ms)
            block()
        }
    }

    private fun clearGestureSoon() {
        gestureJob = gestureJob.restartAfter(600) { chrome.gesture = null }
    }

    /** Shifts subtitles by [ms] (later when positive), within [SubtitleDelay.LIMIT_MS]. */
    private fun setSubtitleDelay(ms: Long) {
        val d = ms.coerceIn(-SubtitleDelay.LIMIT_MS, SubtitleDelay.LIMIT_MS)
        subtitleDelay.ms = d
        chrome.subtitleDelayMs = d
    }

    override fun pan(dx: Float, dy: Float) {
        if (chrome.zoom <= 1f) return
        movePicture(chrome.panX + dx, chrome.panY + dy)
    }

    /** Zooms the picture only; subtitles stay where they are, and readable. */
    private fun setZoom(level: Float) {
        val z = level.coerceIn(1f, MAX_ZOOM)
        chrome.zoom = z
        playerView.videoSurfaceView?.apply {
            scaleX = z
            scaleY = z
        }
        // Zooming out pulls a moved picture back in, so no black edge shows.
        movePicture(chrome.panX, chrome.panY)
    }

    /** Moves the zoomed picture to ([x], [y]) px from the middle, no further than its edges allow. */
    private fun movePicture(x: Float, y: Float) {
        val view = playerView.videoSurfaceView ?: return
        val (maxX, maxY) = panLimits(view.width, view.height, chrome.zoom)
        chrome.panX = x.coerceIn(-maxX, maxX)
        chrome.panY = y.coerceIn(-maxY, maxY)
        view.translationX = chrome.panX
        view.translationY = chrome.panY
    }

    private fun setSpeed(speed: Float) {
        player?.setPlaybackSpeed(speed)
        chrome.speed = speed
    }

    /** The top bar's actions, also listed in the More panel. */
    private fun menu(state: PlayerUiState) =
        playerMenu(state.chapters.isNotEmpty(), state.candidates.size > 1, settings.keepScreenOn, this, sleepOn = chrome.sleep != SleepTimer.Off)

    private fun save(block: suspend SettingsRepository.() -> Unit) {
        lifecycleScope.launchSaving { settingsRepository.block() }
    }

    /** singleTask: asked for another episode while open (from PiP, a notification), play that one. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val request = intent.getStringExtra(EXTRA_REQUEST) ?: return
        saveProgress()
        vm.play(PlaybackRequest.decode(request))
    }

    /** Keyboards, remotes and game pads: space/K play or pause, J/L and the arrows seek, media keys work. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Locked: no key does anything but the volume keys (the system's own).
        if (chrome.locked && keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) {
            showUnlock()
            return true
        }
        val handled = when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                togglePlay()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> player?.play() != null
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player?.pause() != null
            KeyEvent.KEYCODE_J -> seekKey(-10_000)
            KeyEvent.KEYCODE_L -> seekKey(10_000)
            KeyEvent.KEYCODE_MEDIA_REWIND -> seekKey(-30_000)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seekKey(30_000)
            KeyEvent.KEYCODE_MEDIA_NEXT -> vm.state.value.hasNextEpisode.also { if (it) vm.playNext() }
            // With the controls hidden, the arrows seek and OK shows them; with them up, the arrows move focus.
            KeyEvent.KEYCODE_DPAD_LEFT -> !chrome.controlsVisible && seekKey(-10_000)
            KeyEvent.KEYCODE_DPAD_RIGHT -> !chrome.controlsVisible && seekKey(10_000)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN ->
                (!chrome.controlsVisible).also { if (it) chrome.controlsVisible = true }
            else -> false
        }
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun seekKey(deltaMs: Long): Boolean {
        seekBy(deltaMs)
        chrome.controlsVisible = true
        return true
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true && settings.backgroundPlay == BackgroundPlay.PIP && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            startPip()
        }
    }

    private fun updatePip() {
        val p = player ?: return
        runCatching { setPictureInPictureParams(pipParams(autoEnter = p.isPlaying && settings.backgroundPlay == BackgroundPlay.PIP)) }
    }

    /** On Android 12+, the system enters PiP by itself when leaving while playing (smoother animation). */
    private fun pipParams(autoEnter: Boolean): PictureInPictureParams {
        // Where the video is on screen: the system animates from there into the PiP window.
        val videoBounds = Rect().takeIf { playerView.getGlobalVisibleRect(it) }
        // The video's own shape, within what Android allows for PiP (2.39:1 at most either way).
        val ratio = player?.let(::pictureSize)?.ratio?.takeIf { it > 0 }?.coerceIn(1 / 2.39f, 2.39f) ?: (16 / 9f)
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).roundToInt(), 1000))
            .apply { videoBounds?.let(::setSourceRectHint) }
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(autoEnter) }
            // Without buttons of its own, the window shows the media session's play/pause.
            .setActions(if (settings.pipSeekButtons) PipControls.actions(this, player?.isPlaying == true, settings.seekStepSeconds) else emptyList())
            .build()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        chrome.inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) chrome.panel = Panel.NONE
    }

    override fun onStart() {
        super.onStart()
        loads.value = true
        if (videoOffInBackground) {
            videoOffInBackground = false
            player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build() }
        }
    }

    override fun onStop() {
        super.onStop()
        loads.value = false
        saveProgress()
        val p = player ?: return
        // Stopped means not visible (a PiP window is only paused). Closing the PiP window stops the activity too (on
        // Android 8-13 before it leaves PiP mode): that pauses. Otherwise, as set: sound only, or pause.
        if (!isFinishing && !chrome.inPip && settings.backgroundPlay == BackgroundPlay.AUDIO && p.playWhenReady) {
            videoOffInBackground = true
            loads.value = true
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        } else {
            p.pause()
        }
    }

    override fun onDestroy() {
        sleepJob?.cancel()
        saveProgress()
        if (isFinishing) MediaCache.pin(null)
        runCatching { unregisterReceiver(pipReceiver) }
        audioEffects.release()
        playerSession?.release()
        playerSession = null
        sessionPlayer = null
        player?.release()
        player = null
        super.onDestroy()
    }

    /**
     * On while a stream is being found (the player is idle then) and while playing or buffering towards it; paused,
     * ended or failed, the screen may sleep. The window's flag, not the player view's: a view's keepScreenOn only
     * counts while the view is attached and shown, and this one lives inside Compose (the screen went off mid-episode).
     */
    private fun updateKeepScreenOn() {
        val p = player
        val playing = p != null && p.playWhenReady && p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED
        val on = settings.keepScreenOn || vm.state.value.resolving || playing
        if (on == keepingScreenOn) return
        keepingScreenOn = on
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        DebugLog.log("player") { "screen ${if (on) "stays on" else "may sleep"}" }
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

    /**
     * The skip prompt, the next-episode button and the refresher's. The position ticks four times a second for as long as
     * a video plays: only what it decides ([PromptCues]) is read here, and the pills read it themselves as they're drawn.
     */
    @Composable
    private fun BoxScope.EndPrompts(state: PlayerUiState, busy: Boolean, up: State<Float>) {
        val c = chrome
        val subtitled = !c.subtitlesOff && c.subtitles.any { it.selected }
        val place = Modifier.align(Alignment.BottomEnd).evenSafePadding().padding(end = 32.dp, bottom = PROMPT_BOTTOM)
            .aboveBar(up, if (subtitled) aboveSubtitles(settings.subtitleStyle.bottomOffset) else 0.dp)
        val run = state.refresher
        if (run != null) {
            return RefresherPill(run, { if (busy) 0L else c.positionMs }, vm::finishRefresher, place)
        }
        val cues by remember(state.skips) { derivedStateOf { c.promptCues(state.skips) } }
        val pending = cues.skip.takeIf { settings.skipMode == SkipMode.ASK && !busy }
        SkipPrompt(pending, { c.positionMs }, ::skip, onDismiss = c::dismissSkip, place)
        // Inside an ending whose prompt was swiped away, the user is watching it: no other prompt takes its place.
        NextPrompt(
            visible = pending == null && !cues.inDismissedSkip && !c.nextDismissed && state.hasNextEpisode && !state.notTheEpisode && cues.nearEnd && !c.controlsVisible && !busy,
            loading = state.loadingNext,
            onNext = vm::playNext,
            onDismiss = { c.nextDismissed = true },
            modifier = place,
        )
        // From the loading screen on: taken there, the episode needn't start first.
        val refresher = state.refresherOffer.takeIf { state.error == null && pending == null && (busy || cues.atStart) }
        UsualOpeningPrompt(
            visible = state.usualOpening && settings.skipMode != SkipMode.OFF && c.controlsVisible && !busy && pending == null && refresher == null &&
                cues.usualOpening,
            onSkip = ::skipUsualOpening,
            modifier = place,
        )
        RefresherPrompt(
            episode = refresher,
            onStart = vm::startRefresher,
            onDismiss = vm::dismissRefresher,
            modifier = place,
        )
    }

    @Composable
    private fun PlayerScreen() {
        // The torrent's numbers (vm.stats) change every second: what shows them reads them itself, so that only it is
        // drawn again and not the whole screen.
        val state by vm.state.collectAsStateWithLifecycle()
        val c = chrome
        // The controls hide after a few seconds of playing untouched.
        LaunchedEffect(c.controlsVisible, c.interaction, c.isPlaying, c.panel) {
            if (c.controlsVisible && c.isPlaying && c.panel == Panel.NONE) {
                delay(CONTROLS_TIMEOUT_MS)
                c.controlsVisible = false
                hideSystemBars()
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Behind the video: a blurred copy of the picture in the black bars (fit mode only; not in PiP).
            if (settings.ambientFill && settings.videoFit == VideoFit.FIT && !c.inPip) {
                AmbientBackdrop({ playerView.videoSurfaceView as? SurfaceView }, playing = c.isPlaying, frameRate = { player?.videoFormat?.frameRate ?: -1f })
            }
            AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize())
            // Until the first picture: the show's art and logo instead of black (also between episodes).
            val art by vm.art.collectAsStateWithLifecycle()
            val loading = (state.resolving || !c.firstFrame) && state.error == null
            if (loading) Loading(state, art, showStatus = !c.inPip)
            if (c.inPip) return@Box
            // Locked: only the unlock button reacts (the video plays on underneath).
            if (c.locked) {
                LockedOverlay(c, this@PlayerActivity)
                TopPopups(c)
                return@Box
            }

            PlayerTouchArea(this@PlayerActivity, settings.gestures, Modifier.fillMaxSize())
            DoubleTapBadge(
                c.doubleTapMs,
                Modifier.align(if (c.doubleTapMs < 0) Alignment.CenterStart else Alignment.CenterEnd).evenSafePadding().padding(horizontal = 48.dp),
            )

            val busy = loading || state.error != null
            AnimatedVisibility(c.controlsVisible || busy, enter = QuickShow, exit = QuickHide) {
                // The loading screen's art isn't dimmed.
                Box(Modifier.fillMaxSize().background(if (busy) Color.Transparent else ControlsDim)) {
                    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().topScrim().evenSafePadding()) {
                        TopBar(
                            title = state.title,
                            subtitle = state.current?.let { PlayerViewModel.describe(it) },
                            menu = menu(state),
                            actions = this@PlayerActivity,
                        )
                    }
                    if (!busy) {
                        CenterControls(c, this@PlayerActivity, Modifier.align(Alignment.Center).evenSafePadding(vertical = true))
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().bottomScrim().evenSafePadding()) {
                            Bottom(state)
                        }
                    }
                }
            }

            when {
                state.error != null -> ErrorOverlay(state.error!!, state.nextBest, hasOthers = state.candidates.size > 1)
                loading -> Unit // the loading screen says it
                // With the controls up, the play button spins, and the torrent's numbers go under the top bar.
                c.buffering -> Buffering(state.isTorrent, underBar = c.controlsVisible, slow = state.slow)
            }
            if (state.slow && state.error == null) {
                SlowBanner(state, Modifier.align(Alignment.TopCenter).evenSafePadding().padding(top = 72.dp))
            }

            // What floats at the bottom moves out of the bar's way as it shows, and back.
            val up = animateFloatAsState(if (c.controlsVisible) 1f else 0f, tween(if (c.controlsVisible) SHOW_MS else HIDE_MS), label = "above the bar")
            EndPrompts(state, busy, up)
            TopPopups(c)
            GestureIndicator(c.gesture, Modifier.align(Alignment.Center))
            MessageBar(c.message, Modifier.align(Alignment.BottomCenter).evenSafePadding().padding(start = 24.dp, end = 24.dp, bottom = 32.dp).aboveBar(up))

            Panels(state)
        }
    }

    /** The brief notes at the top: the episode is completed, else a new chapter's name. */
    @Composable
    private fun BoxScope.TopPopups(c: PlayerChrome) {
        val place = Modifier.align(Alignment.TopCenter).evenSafePadding().padding(top = if (c.controlsVisible) 76.dp else 24.dp)
        ChapterPopup(c.chapterPopup.takeIf { c.completedPopup == null && !c.locked }, place)
        CompletedPopup(c.completedPopup, place)
    }

    @Composable
    private fun Panels(state: PlayerUiState) {
        val c = chrome
        val shown = rememberLast(c.panel.takeIf { it != Panel.NONE }) ?: Panel.NONE
        val close = { c.panel = Panel.NONE }
        SidePanel(
            visible = c.panel != Panel.NONE,
            title = when (shown) {
                Panel.TRACKS -> "Audio & subtitles"
                Panel.SUBTITLE_STYLE -> "Subtitle style"
                Panel.PLAYBACK -> "Playback"
                Panel.GESTURES -> "Gestures"
                Panel.MORE -> "More"
                Panel.CHAPTERS -> "Chapters"
                Panel.SOURCES -> "Sources"
                Panel.SLEEP -> "Sleep timer"
                Panel.NONE -> ""
            },
            onDismiss = close,
            onBack = when (shown) {
                Panel.SUBTITLE_STYLE -> ({ c.panel = Panel.TRACKS })
                Panel.GESTURES -> ({ c.panel = Panel.PLAYBACK })
                else -> null
            },
        ) {
            when (shown) {
                Panel.TRACKS -> tracksPanel(
                    c,
                    onSelect = ::pickTrack,
                    onSubtitlesOff = {
                        player?.let { PlayerTracks.turnSubtitlesOff(it) }
                        vm.rememberSubtitlesOff()
                    },
                    onStyle = { c.panel = Panel.SUBTITLE_STYLE },
                    onSubtitleDelay = { ms ->
                        setSubtitleDelay(ms)
                        vm.rememberDelay(loadedGeneration, subtitleDelay.ms)
                    },
                    onLoadFile = { runCatching { pickSubtitleFile.launch(arrayOf("*/*")) }.onFailure { showMessage("No file picker on this device") } },
                    onFindOnline = ::findSubtitlesOnline,
                    onPickOnline = ::loadOnlineSubtitle,
                    onFindTranslation = { findTranslation(asked = true) },
                    onPickTranslation = ::loadTranslation,
                )
                Panel.SUBTITLE_STYLE -> subtitleStylePanel(settings.subtitleStyle) { s -> save { setSubtitleStyle(s) } }
                Panel.PLAYBACK -> playbackPanel(
                    c,
                    fit = settings.videoFit,
                    skipMode = settings.skipMode,
                    hasSources = state.candidates.size > 1,
                    onSpeed = ::setSpeed,
                    onFit = { f -> save { setVideoFit(f) } },
                    onZoom = ::setZoom,
                    onSkipMode = { m -> save { setSkipMode(m) } },
                    onGesturePage = { c.panel = Panel.GESTURES },
                    onSources = { c.panel = Panel.SOURCES },
                    night = settings.nightMode,
                    onBoost = { level ->
                        c.boost = level
                        audioEffects.boost = level
                    },
                    onNight = { on ->
                        // At once; the setting follows.
                        settings = settings.copy(nightMode = on)
                        audioEffects.night = on
                        save { setNightMode(on) }
                    },
                )
                Panel.GESTURES -> gesturesPanel(settings.gestures) { g -> save { setPlayerGestures(g) } }
                Panel.CHAPTERS -> chaptersPanel(state.chapters, c.positionMs) { ms ->
                    seekTo(ms)
                    close()
                }
                Panel.SLEEP -> sleepPanel(c, onSet = { t ->
                    setSleepTimer(t)
                    if (t == SleepTimer.EndOfEpisode) showMessage("Pausing when this episode ends")
                }, onMinutes = ::startSleepTimer)
                Panel.SOURCES -> sourcesPanel(state) { stream ->
                    close()
                    if (stream.key != state.currentKey) vm.switchTo(stream)
                }
                // Each opens its own panel or acts; picture in picture closes this first (panels aren't drawn in PiP).
                Panel.MORE -> morePanel(menu(state).map { a ->
                    a.copy(run = { close(); a.run() })
                })
                Panel.NONE -> Unit
            }
        }
    }

    /** The stream can't keep up: offer the next best one, or the whole list. */
    @Composable
    private fun SlowBanner(state: PlayerUiState, modifier: Modifier) {
        val stats by vm.stats.collectAsStateWithLifecycle()
        Surface(
            color = Color.Black.copy(alpha = 0.8f),
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            modifier = modifier.padding(16.dp).widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "This stream is loading slowly" + (stats?.takeIf { it.state != StreamStats.State.FETCHING_METADATA }?.let { " (${formatRate(it.downloadRate)})" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                )
                val next = state.nextBest
                QuietText(
                    if (next != null) "Try ${PlayerViewModel.describe(next)}?" else "Pick another source, or keep waiting.",
                    Modifier.padding(top = 2.dp),
                    Color.White.copy(alpha = 0.8f),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (next != null) Button(onClick = vm::tryNextBest) { Text("Switch") }
                    if (state.candidates.size > 1) OutlinedButton(onClick = { open(Panel.SOURCES) }) { Text("All sources") }
                    TextButton(onClick = vm::dismissSlow) { Text("Keep waiting") }
                }
            }
        }
    }

    private fun loadingStatus(state: PlayerUiState, stats: StreamStats?): String? = when {
        state.loadingNext -> "Loading the episode…"
        state.resolving && state.resolvingText != null && stats == null -> state.resolvingText
        state.resolving -> listOfNotNull(state.resolvingText, stats.describe(resolving = true)).joinToString("\n")
        state.isTorrent -> stats.describe(resolving = false)
        else -> null
    }

    @Composable
    private fun Loading(state: PlayerUiState, art: ShowArt, showStatus: Boolean) {
        val stats by vm.stats.collectAsStateWithLifecycle()
        LoadingSplash(art, PlaybackRequest.split(state.title).first, status = if (showStatus) loadingStatus(state, stats) else null)
    }

    @Composable
    private fun Bottom(state: PlayerUiState) {
        val stats by vm.stats.collectAsStateWithLifecycle()
        BottomBar(
            chrome = chrome,
            chapters = state.chapters,
            skips = state.skips,
            stats = stats?.takeIf { state.isTorrent }?.short(),
            hasNext = state.hasNextEpisode,
            loadingNext = state.loadingNext,
            completed = state.completed,
            actions = this,
        )
    }

    @Composable
    private fun BoxScope.Buffering(isTorrent: Boolean, underBar: Boolean, slow: Boolean) {
        val stats by vm.stats.collectAsStateWithLifecycle()
        BufferingStatus(if (isTorrent) stats.describe(resolving = false) else null, underBar, slow)
    }

    @Composable
    private fun ErrorOverlay(message: String, next: io.github.cyberowl7.nagare.core.model.Stream?, hasOthers: Boolean) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).evenSafePadding(vertical = true), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp).widthIn(max = 560.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(40.dp), tint = Color.White.copy(alpha = 0.8f))
                Text("Couldn't play this", Modifier.padding(top = 12.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(message, Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                if (next != null) {
                    Button(onClick = vm::tryNextBest, modifier = Modifier.padding(top = 16.dp)) {
                        Text("Try ${PlayerViewModel.describe(next)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (hasOthers) {
                        OutlinedButton(onClick = { open(Panel.SOURCES) }) { Text("All sources") }
                    } else {
                        OutlinedButton(onClick = { finish() }) { Text("Pick another stream") }
                    }
                    OutlinedButton(onClick = { recovery.reset(); vm.retry() }) { Text("Retry") }
                }
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST = "request"
        private const val TAG = "NagarePlayer"
        private const val CONTROLS_TIMEOUT_MS = 3_000L

        /** How long the unlock button stays after a touch on the locked player. */
        private const val UNLOCK_SHOWN_MS = 3_000L
        private const val SWIPE_SEEK_RANGE_MS = 90_000L
        /** An episode or close swipe acts once it has crossed this share of the screen. */
        private const val ACTION_SWIPE_SHARE = 0.2f
        private const val MAX_ZOOM = 4f
        /** How long the sleep timer fades the sound out before pausing. */
        private const val SLEEP_FADE_MS = 10_000L
        /** How often progress is reported while only the sound plays in the background (saves are throttled to one per 5 s). */
        private const val BACKGROUND_PROGRESS_MS = 1_000L

        fun intent(context: Context, request: PlaybackRequest): Intent =
            Intent(context, PlayerActivity::class.java).putExtra(EXTRA_REQUEST, request.encode())

        /** The player slides up over the screen it's opened from, which stays put (no fade, no zoom). */
        fun openAnimation(context: Context): Bundle? =
            ActivityOptions.makeCustomAnimation(context, R.anim.player_enter, R.anim.hold).toBundle()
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

/** "24 of 310 peers (120 seeders, 190 leechers)" when the trackers told us the swarm's size. */
private fun StreamStats.swarm(): String {
    val connected = if (swarmPeers > peers) "$peers of $swarmPeers peers" else "$peers peers"
    val counts = listOfNotNull(swarmSeeders.takeIf { it >= 0 }?.let { "$it seeders" }, swarmLeechers.takeIf { it >= 0 }?.let { "$it leechers" })
    return if (counts.isEmpty()) connected else "$connected (${counts.joinToString(", ")})"
}

private fun StreamStats.short(): String =
    "${swarm()} · ↓ ${formatRate(downloadRate)} ↑ ${formatRate(uploadRate)} · ${(fileProgress * 100).toInt()}%"

/** The player's buffer for a Java heap of [maxHeapBytes]: a quarter of it, between 32 and 128 MB. */
internal fun playerBufferBytes(maxHeapBytes: Long): Int = (maxHeapBytes / 4).coerceIn(32L shl 20, 128L shl 20).toInt()

/** The MIME type of a subtitle file by its name's extension; null for a kind the player can't load. */
internal fun subtitleMimeType(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
    "ass", "ssa" -> androidx.media3.common.MimeTypes.TEXT_SSA
    "srt" -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
    "vtt" -> androidx.media3.common.MimeTypes.TEXT_VTT
    "ttml", "dfxp", "xml" -> androidx.media3.common.MimeTypes.APPLICATION_TTML
    else -> null
}

/** An online subtitle's MIME type, from its URL's extension; SubRip when it has none (what subtitle addons serve). */
internal fun onlineSubtitleMimeType(url: String): String =
    subtitleMimeType(url.substringBefore('?').substringAfterLast('/')) ?: androidx.media3.common.MimeTypes.APPLICATION_SUBRIP

/**
 * How far a picture of [width]×[height] px zoomed by [zoom] can move from the middle each way before an edge comes in:
 * half of what the zoom adds.
 */
internal fun panLimits(width: Int, height: Int, zoom: Float): Pair<Float, Float> {
    val extra = (zoom - 1f).coerceAtLeast(0f) / 2f
    return width * extra to height * extra
}
