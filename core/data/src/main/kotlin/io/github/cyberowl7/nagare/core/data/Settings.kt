package io.github.cyberowl7.nagare.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.cyberowl7.nagare.core.model.FeedLayout
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.Refresher
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.ReleaseAlertSettings
import io.github.cyberowl7.nagare.core.model.StreamPreferences
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.torrent.TorrentSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** How ASS/SSA subtitles are drawn; mirrors ass-media's render types the app offers. */
enum class SubtitleRenderMode { OVERLAY_OPEN_GL, OVERLAY_CANVAS, EFFECTS_OPEN_GL, CUES }

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/**
 * The app's colours: [NAGARE] its own sakura pink, [DYNAMIC] Material You (Android 12+; Nagare's before that), the
 * rest Slimstream's colour themes (as in Ultraviolet), [SEASONAL] following the season (see ui/theme/Palettes).
 */
enum class ColourTheme {
    NAGARE, DYNAMIC,
    SEASONAL, WINTER, SPRING, SUMMER, AUTUMN,
    FOREST, OCEAN, LAVENDER, BERRY, MIDNIGHT, RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE, PINK, CAMINO, GRAY, EINK,
    ;

    companion object {
        val SEASONS = listOf(WINTER, SPRING, SUMMER, AUTUMN)
    }
}

/** Where the seasons are counted from, for [ColourTheme.SEASONAL]: [AUTO] guesses from the time zone. */
enum class Hemisphere { AUTO, NORTH, SOUTH }

/** The app's typeface: Android's own, or one of its generic families. */
enum class AppFont { SYSTEM, SANS_SERIF, SERIF, MONOSPACE, CURSIVE }

/** Text size steps, in percent of the phone's own font size. */
val TEXT_SCALE_PRESETS = listOf(85, 100, 115, 130, 150)

/** Where the floating tab bar sits (the old docked and floating bottom bars both read as BOTTOM). */
enum class TabBarPosition { BOTTOM, TOP }

/** The start screen's tabs, in their order on the tab bar (stored by name, so the order can change). */
enum class HomeTab { ACTIVITY, DISCOVER, LIBRARY }

/** The order of the library's lists. */
enum class LibrarySort { UPDATED, TITLE, SCORE, AIRING }

/** What the player does when Nagare leaves the screen while playing (Home, another app, the screen turning off). */
enum class BackgroundPlay {
    /** Keeps playing in a picture-in-picture window. */
    PIP,
    /** Keeps playing the sound only (the video track is off until Nagare comes back). */
    AUDIO,
    /** Pauses. */
    PAUSE,
}

/** The player's media notification (and lock screen controls). */
data class PlayerNotification(
    /** Shown while the player is open; background audio shows it anyway (Android requires it). */
    val enabled: Boolean = true,
    val seekButtons: Boolean = true,
    val nextButton: Boolean = true,
    val stopButton: Boolean = true,
    /** The show's banner or cover in the notification. */
    val artwork: Boolean = true,
)

/** What a sideways swipe on the video does. */
enum class SideSwipe {
    OFF,
    /** Scrubs through the episode with the finger. */
    SEEK,
    /** Right: the next episode; left: the previous one. */
    EPISODES,
}

/** What an up-and-down swipe on one half of the video does. */
enum class UpDownSwipe {
    OFF,
    BRIGHTNESS,
    VOLUME,
    /** Down closes the player; up does nothing. */
    CLOSE,
}

/** What a double tap on the left or right third of the video does. */
enum class SideDoubleTap {
    OFF,
    /** Back or forward 5 s (taps add up). */
    SEEK,
    /** The same in steps of 10 s. */
    SEEK_10,
    /** Left: the previous episode; right: the next one. */
    EPISODES,
}

/**
 * The player's touch gestures, each changeable or off on its own. The defaults are what the player always did;
 * closing and changing episodes by gesture are opt-in.
 */
data class PlayerGestures(
    /** Swipes at all (each one's action below); off leaves taps, hold and pinch. */
    val swipes: Boolean = true,
    val sideSwipe: SideSwipe = SideSwipe.SEEK,
    val leftSwipe: UpDownSwipe = UpDownSwipe.BRIGHTNESS,
    val rightSwipe: UpDownSwipe = UpDownSwipe.VOLUME,
    val sideDoubleTap: SideDoubleTap = SideDoubleTap.SEEK,
    /** Double tap in the middle third: play or pause. */
    val middleDoubleTapPlays: Boolean = true,
    val pinchZoom: Boolean = true,
    /** Touch and hold the video to play at this speed until let go; 0 = off. */
    val holdSpeed: Float = 0f,
)

/** Speeds offered for touch-and-hold ([PlayerGestures.holdSpeed]); 0 is off. */
val HOLD_SPEEDS = listOf(0f, 1.5f, 2f, 3f)

/** Seek steps offered for the notification and picture-in-picture buttons, in seconds. */
val SEEK_STEP_PRESETS_S = listOf(5, 10, 15, 30)

/** After how many hours a refresher of the previous episode is offered; 0 = never. */
val REFRESHER_PRESETS_H = listOf(0, 6, 12, 24, 72, 168)

/**
 * Request pacing, to stay under services' limits instead of running into them. AniList allows 90 requests a minute
 * (30 while degraded); 0 means unpaced.
 */
data class RateLimits(
    val aniListPerMinute: Int = 30,
    /** Every other host (ani.zip, TMDB, artwork servers), each paced on its own. */
    val otherPerSecond: Int = 8,
    /** Artwork downloads at once; fewer means they arrive in list order (episode 1's thumbnail, then 2's, …). */
    val artworkParallel: Int = 2,
)

val ANILIST_PER_MINUTE_PRESETS = listOf(20, 30, 60, 90, 0)
val OTHER_PER_SECOND_PRESETS = listOf(2, 4, 8, 16, 0)
val ARTWORK_PARALLEL_PRESETS = listOf(1, 2, 4, 8)
val SCHEDULE_PAST_DAYS_PRESETS = listOf(0, 3, 7, 14, 30)

/** Choices for how many shows "Continue watching" lists at once; 0 is "All". */
val CONTINUE_LIMIT_PRESETS = listOf(3, 5, 7, 10, 0)

/** 12- or 24-hour times; SYSTEM follows the phone's own setting (not just the language's habit). */
enum class ClockFormat { SYSTEM, H12, H24 }

/** How dates are written. */
enum class DateStyle { SYSTEM, ISO, DAY_MONTH_YEAR, MONTH_DAY_YEAR }

/** Whether the player offers, or does by itself, skipping openings, endings, recaps and previews. */
enum class SkipMode { OFF, ASK, AUTO }

/** How the video fills the screen; a pinch zooms further. */
enum class VideoFit { FIT, CROP, STRETCH }

enum class SubtitleEdge { NONE, OUTLINE, SHADOW }

/**
 * How plain-text subtitles (SRT, WebVTT, and ASS in the CUES render mode) look. ASS drawn by libass keeps its own
 * typesetting, except for [scale] and [bottomOffset] where the renderer allows it.
 */
data class SubtitleStyle(
    /** Text size relative to the default. */
    val scale: Float = 1f,
    /** ARGB. */
    val textColor: Int = 0xFFFFFFFF.toInt(),
    /** ARGB; 0 = no box behind the text. */
    val backgroundColor: Int = 0,
    val edge: SubtitleEdge = SubtitleEdge.OUTLINE,
    /** Distance from the bottom, as a fraction of the video's height. */
    val bottomOffset: Float = 0.08f,
    val bold: Boolean = false,
)

/** How big and dense the interface is. */
enum class UiSize(val scale: Float) { COMPACT(0.88f), STANDARD(1f), COMFY(1.12f) }

data class AppSettings(
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val stream: StreamPreferences = StreamPreferences(),
    val completionThreshold: Float = ProgressRules.DEFAULT_COMPLETION_THRESHOLD,
    val autoPlayNext: Boolean = true,
    /** Offer a refresher of the previous episode when it was watched at least this many hours ago; 0 = never. */
    val refresherAfterHours: Int = Refresher.DEFAULT_AFTER_HOURS,
    val subtitleRenderMode: SubtitleRenderMode = SubtitleRenderMode.OVERLAY_OPEN_GL,
    /** ISO 639 codes, e.g. "ja" and "en". Empty = player default. */
    val preferredAudioLanguage: String = "ja",
    val preferredSubtitleLanguage: String = "en",
    /** Replace an episode's English subtitles with a translation closer to the Japanese, when one is found. */
    val faithfulSubtitles: Boolean = false,
    /** The fast (threaded) disk engine is the default; [fastDiskFallbackAt] turns it off after it crashed. */
    val torrent: TorrentSettings = TorrentSettings(threadedDiskIo = true),
    /** When the fast disk engine was turned off because Nagare crashed in it (epoch ms); 0 = it's in use. */
    val fastDiskFallbackAt: Long = 0,
    val wifiOnly: Boolean = false,
    /** Overrides the AniList client id baked into the build. */
    val aniListClientId: String = "",
    val syncEnabled: Boolean = true,
    /** Dark is the default: the app is made for watching. */
    val themeMode: ThemeMode = ThemeMode.DARK,
    val colourTheme: ColourTheme = ColourTheme.NAGARE,
    /** Dark mode on near-black surfaces faintly tinted with the accent (the colour themes have grey-ish ones). */
    val blackDark: Boolean = true,
    val hemisphere: Hemisphere = Hemisphere.AUTO,
    val font: AppFont = AppFont.SYSTEM,
    /** Text size in the app, on top of the phone's own font size (percent). */
    val textScale: Int = 100,
    val tabBarPosition: TabBarPosition = TabBarPosition.BOTTOM,
    val defaultTab: HomeTab = HomeTab.ACTIVITY,
    val librarySort: LibrarySort = LibrarySort.UPDATED,
    /**
     * Sideways swipes on the start screen are split by where they start: the half on the tab bar's side changes
     * tabs, the other the tab's pages. True turns that around.
     */
    val swipeZonesInverted: Boolean = false,
    /** Fill the player's black bars with a blurred copy of the picture. */
    val ambientFill: Boolean = true,
    /** Discover's rows scroll sideways; off (the default), each shows what fits and "See all" opens the rest. */
    val discoverRowScroll: Boolean = false,
    val backgroundPlay: BackgroundPlay = BackgroundPlay.PIP,
    /** Back while playing goes to picture-in-picture instead of closing the player. */
    val pipOnBack: Boolean = false,
    /** Seek buttons in the picture-in-picture window (otherwise only play/pause). */
    val pipSeekButtons: Boolean = true,
    /**
     * The player keeps the screen on while it's open, paused included (its top bar's button). Off, the screen stays
     * on only while playing or loading.
     */
    val keepScreenOn: Boolean = false,
    /** Night mode: loud scenes are evened out with quiet dialogue (a compressor on the player's sound, Android 9+). */
    val nightMode: Boolean = false,
    /** How far the notification's and the picture-in-picture window's seek buttons jump, in seconds. */
    val seekStepSeconds: Int = 10,
    val notification: PlayerNotification = PlayerNotification(),
    /** Optional TMDB API key (v3) or read access token (v4) for higher-resolution backdrops. */
    val tmdbApiKey: String = "",
    /** Start the best stream right away when an episode is tapped; a long press still shows the list. */
    val autoPickStream: Boolean = true,
    /** Offer other sources in the player when a stream loads too slowly. */
    val slowStreamPrompt: Boolean = true,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val dateStyle: DateStyle = DateStyle.SYSTEM,
    val uiSize: UiSize = UiSize.STANDARD,
    /** A floating "continue watching" bar above Discover and Library. */
    val floatingContinue: Boolean = true,
    /** How many shows Activity's "Continue watching" lists before "Show all"; 0 lists every one. */
    val continueLimit: Int = 7,
    /** A draggable scroll handle on Activity's right edge for jumping through long lists. */
    val fastScrollbar: Boolean = true,
    /** Blur unwatched episodes' thumbnails and descriptions, so they don't spoil what's coming. */
    val spoilerBlur: Boolean = true,
    /** Schedule times as "In 3 hours" rather than the clock time. */
    val scheduleRelative: Boolean = false,
    /** Schedule with the closest airing at the bottom, later ones above and past ones below it. */
    val scheduleBottomUp: Boolean = true,
    /** How many days of past airings the schedule shows when scrolled back. */
    val schedulePastDays: Int = 7,
    /** The schedule lists every airing show, not only the ones on the user's lists. */
    val scheduleAllShows: Boolean = false,
    val rateLimits: RateLimits = RateLimits(),
    val discoverFeed: FeedLayout = FeedLayout(),
    /** Disk cache for artwork, in MiB; applies after a restart. */
    val imageCacheMb: Int = 512,
    val alerts: ReleaseAlertSettings = ReleaseAlertSettings(),
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val skipMode: SkipMode = SkipMode.ASK,
    val videoFit: VideoFit = VideoFit.FIT,
    val gestures: PlayerGestures = PlayerGestures(),
    /** Settings → Debug: records what the player and torrent engine do, to share when something goes wrong. */
    val debugMode: Boolean = false,
)

enum class ShowFlag { HIDDEN, IGNORED, REMIND }

/**
 * Per-show marks: [hidden] shows are left out of Discover (rows, search, grids); [ignored] ones out of Activity's
 * continue watching and upcoming episodes, and out of release alerts; [remind] ones get release alerts even when not
 * in a list status that has them; [muted] ones get none.
 */
data class ShowFlags(
    val hidden: Set<Int> = emptySet(),
    val ignored: Set<Int> = emptySet(),
    val remind: Set<Int> = emptySet(),
    val muted: Set<Int> = emptySet(),
)

/** Presets offered for the torrent cache, in MiB; 0 = no limit. */
val TORRENT_CACHE_PRESETS_MB = listOf(1024, 2048, 4096, 8192, 16384, 32768, 65536, 0)

/** Presets offered for the artwork cache, in MiB. */
val IMAGE_CACHE_PRESETS_MB = listOf(128, 256, 512, 1024, 2048)

@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {
    private object K {
        val titleLanguage = stringPreferencesKey("title_language")
        val maxQuality = stringPreferencesKey("max_quality")
        val preferDualAudio = booleanPreferencesKey("prefer_dual_audio")
        val avoidHevc = booleanPreferencesKey("avoid_hevc")
        val preferredGroups = stringPreferencesKey("preferred_groups")
        val completionThreshold = floatPreferencesKey("completion_threshold")
        val autoPlayNext = booleanPreferencesKey("auto_play_next")
        val refresherAfter = intPreferencesKey("refresher_after_h")
        val subtitleRenderMode = stringPreferencesKey("subtitle_render_mode")
        val audioLang = stringPreferencesKey("audio_lang")
        val subtitleLang = stringPreferencesKey("subtitle_lang")
        val faithfulSubtitles = booleanPreferencesKey("faithful_subtitles")
        val maxConnections = intPreferencesKey("max_connections")
        val uploadLimit = intPreferencesKey("upload_limit_kibps")
        val keepFiles = booleanPreferencesKey("keep_files")
        val cacheLimitMb = intPreferencesKey("cache_limit_mb")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val aniListClientId = stringPreferencesKey("anilist_client_id")
        val syncEnabled = booleanPreferencesKey("sync_enabled")
        val themeMode = stringPreferencesKey("theme_mode")
        /** Before [colourTheme]: true meant Material You. Read once, for the colour theme's default. */
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val colourTheme = stringPreferencesKey("colour_theme")
        val blackDark = booleanPreferencesKey("black_dark")
        val hemisphere = stringPreferencesKey("hemisphere")
        val font = stringPreferencesKey("font")
        val textScale = intPreferencesKey("text_scale")
        val tabBarPosition = stringPreferencesKey("tab_bar_position")
        val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
        val publicTrackers = booleanPreferencesKey("public_trackers")
        val preload = booleanPreferencesKey("preload_next")
        val autoPickStream = booleanPreferencesKey("auto_pick_stream")
        val slowStreamPrompt = booleanPreferencesKey("slow_stream_prompt")
        val sourceSetupSeen = booleanPreferencesKey("source_setup_seen")
        val clockFormat = stringPreferencesKey("clock_format")
        val dateStyle = stringPreferencesKey("date_style")
        val uiSize = stringPreferencesKey("ui_size")
        val floatingContinue = booleanPreferencesKey("floating_continue")
        val continueLimit = intPreferencesKey("continue_limit")
        val fastScrollbar = booleanPreferencesKey("fast_scrollbar")
        val spoilerBlur = booleanPreferencesKey("spoiler_blur")
        val scheduleRelative = booleanPreferencesKey("schedule_relative")
        val scheduleBottomUp = booleanPreferencesKey("schedule_bottom_up")
        val schedulePastDays = intPreferencesKey("schedule_past_days")
        val scheduleAllShows = booleanPreferencesKey("schedule_all_shows")
        val aniListPerMinute = intPreferencesKey("anilist_per_minute")
        val otherPerSecond = intPreferencesKey("other_per_second")
        val artworkParallel = intPreferencesKey("artwork_parallel")
        val discoverFeed = stringPreferencesKey("discover_feed")
        val discoverHideInLibrary = booleanPreferencesKey("discover_hide_in_library")
        val imageCacheMb = intPreferencesKey("image_cache_mb")
        val alertOnAir = booleanPreferencesKey("alert_on_air")
        val alertRemindBefore = intPreferencesKey("alert_remind_before_min")
        val alertStreamable = booleanPreferencesKey("alert_streamable")
        val alertMinQuality = stringPreferencesKey("alert_min_quality")
        val alertMinSeeders = intPreferencesKey("alert_min_seeders")
        val alertGroupsOnly = booleanPreferencesKey("alert_groups_only")
        val alertStatuses = stringPreferencesKey("alert_statuses")
        val alertInterval = intPreferencesKey("alert_interval_min")
        val mutedAlerts = stringSetPreferencesKey("muted_alerts")
        val hiddenShows = stringSetPreferencesKey("hidden_shows")
        val ignoredShows = stringSetPreferencesKey("ignored_shows")
        val remindShows = stringSetPreferencesKey("remind_shows")
        val alertAutoDownload = booleanPreferencesKey("alert_auto_download")
        val alertDownloadCharging = booleanPreferencesKey("alert_download_charging")
        val subScale = floatPreferencesKey("sub_scale")
        val subColor = intPreferencesKey("sub_color")
        val subBackground = intPreferencesKey("sub_background")
        val subEdge = stringPreferencesKey("sub_edge")
        val subOffset = floatPreferencesKey("sub_offset")
        val subBold = booleanPreferencesKey("sub_bold")
        val skipMode = stringPreferencesKey("skip_mode")
        val videoFit = stringPreferencesKey("video_fit")
        val playerGestures = booleanPreferencesKey("player_gestures")
        val gestureSideSwipe = stringPreferencesKey("gesture_side_swipe")
        val gestureLeftSwipe = stringPreferencesKey("gesture_left_swipe")
        val gestureRightSwipe = stringPreferencesKey("gesture_right_swipe")
        val gestureSideDoubleTap = stringPreferencesKey("gesture_side_double_tap")
        val gestureMiddleDoubleTap = booleanPreferencesKey("gesture_middle_double_tap")
        val gesturePinchZoom = booleanPreferencesKey("gesture_pinch_zoom")
        val gestureHoldSpeed = floatPreferencesKey("gesture_hold_speed")
        val debugMode = booleanPreferencesKey("debug_mode")
        // A new key: the old one ("mapped_disk_io_test") was debug mode's crash test, off unless turned on.
        val fastDiskEngine = booleanPreferencesKey("fast_disk_engine")
        val fastDiskFallbackAt = longPreferencesKey("fast_disk_fallback_at")
        val fastDiskCheckedAt = longPreferencesKey("fast_disk_checked_at")
        val defaultTab = stringPreferencesKey("default_tab")
        val librarySort = stringPreferencesKey("library_sort")
        val recentSearches = stringPreferencesKey("recent_searches")
        val swipeZonesInverted = booleanPreferencesKey("swipe_zones_inverted")
        val ambientFill = booleanPreferencesKey("ambient_fill")
        val discoverRowScroll = booleanPreferencesKey("discover_row_scroll")
        val backgroundPlay = stringPreferencesKey("background_play")
        val pipOnBack = booleanPreferencesKey("pip_on_back")
        val pipSeekButtons = booleanPreferencesKey("pip_seek_buttons")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val nightMode = booleanPreferencesKey("night_mode")
        val seekStep = intPreferencesKey("seek_step_s")
        val notifEnabled = booleanPreferencesKey("notif_enabled")
        val notifSeek = booleanPreferencesKey("notif_seek")
        val notifNext = booleanPreferencesKey("notif_next")
        val notifStop = booleanPreferencesKey("notif_stop")
        val notifArtwork = booleanPreferencesKey("notif_artwork")
    }

    val settings: Flow<AppSettings> = store.data.map { p ->
        val d = AppSettings()
        AppSettings(
            titleLanguage = enumOr(p[K.titleLanguage], d.titleLanguage),
            stream = StreamPreferences(
                maxQuality = enumOr(p[K.maxQuality], d.stream.maxQuality),
                preferDualAudio = p[K.preferDualAudio] ?: d.stream.preferDualAudio,
                avoidHevc = p[K.avoidHevc] ?: d.stream.avoidHevc,
                preferredGroups = p[K.preferredGroups]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: d.stream.preferredGroups,
            ),
            completionThreshold = p[K.completionThreshold] ?: d.completionThreshold,
            autoPlayNext = p[K.autoPlayNext] ?: d.autoPlayNext,
            refresherAfterHours = p[K.refresherAfter] ?: d.refresherAfterHours,
            subtitleRenderMode = enumOr(p[K.subtitleRenderMode], d.subtitleRenderMode),
            preferredAudioLanguage = p[K.audioLang] ?: d.preferredAudioLanguage,
            preferredSubtitleLanguage = p[K.subtitleLang] ?: d.preferredSubtitleLanguage,
            faithfulSubtitles = p[K.faithfulSubtitles] ?: d.faithfulSubtitles,
            torrent = TorrentSettings(
                maxConnections = p[K.maxConnections] ?: d.torrent.maxConnections,
                uploadLimitKiBps = p[K.uploadLimit] ?: d.torrent.uploadLimitKiBps,
                keepFiles = p[K.keepFiles] ?: d.torrent.keepFiles,
                cacheLimitBytes = p[K.cacheLimitMb]?.let { if (it == 0) Long.MAX_VALUE else it.toLong() shl 20 } ?: d.torrent.cacheLimitBytes,
                publicTrackers = p[K.publicTrackers] ?: d.torrent.publicTrackers,
                preload = p[K.preload] ?: d.torrent.preload,
                // After a crash in it, the plain engine until turned on again.
                threadedDiskIo = (p[K.fastDiskEngine] ?: d.torrent.threadedDiskIo) && (p[K.fastDiskFallbackAt] ?: 0L) == 0L,
            ),
            fastDiskFallbackAt = p[K.fastDiskFallbackAt] ?: d.fastDiskFallbackAt,
            defaultTab = enumOr(p[K.defaultTab], d.defaultTab),
            librarySort = enumOr(p[K.librarySort], d.librarySort),
            swipeZonesInverted = p[K.swipeZonesInverted] ?: d.swipeZonesInverted,
            ambientFill = p[K.ambientFill] ?: d.ambientFill,
            discoverRowScroll = p[K.discoverRowScroll] ?: d.discoverRowScroll,
            backgroundPlay = enumOr(p[K.backgroundPlay], d.backgroundPlay),
            pipOnBack = p[K.pipOnBack] ?: d.pipOnBack,
            pipSeekButtons = p[K.pipSeekButtons] ?: d.pipSeekButtons,
            keepScreenOn = p[K.keepScreenOn] ?: d.keepScreenOn,
            nightMode = p[K.nightMode] ?: d.nightMode,
            seekStepSeconds = p[K.seekStep] ?: d.seekStepSeconds,
            notification = PlayerNotification(
                enabled = p[K.notifEnabled] ?: d.notification.enabled,
                seekButtons = p[K.notifSeek] ?: d.notification.seekButtons,
                nextButton = p[K.notifNext] ?: d.notification.nextButton,
                stopButton = p[K.notifStop] ?: d.notification.stopButton,
                artwork = p[K.notifArtwork] ?: d.notification.artwork,
            ),
            wifiOnly = p[K.wifiOnly] ?: d.wifiOnly,
            aniListClientId = p[K.aniListClientId] ?: d.aniListClientId,
            syncEnabled = p[K.syncEnabled] ?: d.syncEnabled,
            themeMode = enumOr(p[K.themeMode], d.themeMode),
            colourTheme = enumOr(p[K.colourTheme], if (p[K.dynamicColor] == true) ColourTheme.DYNAMIC else d.colourTheme),
            blackDark = p[K.blackDark] ?: d.blackDark,
            hemisphere = enumOr(p[K.hemisphere], d.hemisphere),
            font = enumOr(p[K.font], d.font),
            textScale = (p[K.textScale] ?: d.textScale).coerceIn(50, 200),
            tabBarPosition = enumOr(p[K.tabBarPosition], d.tabBarPosition),
            tmdbApiKey = p[K.tmdbApiKey] ?: d.tmdbApiKey,
            autoPickStream = p[K.autoPickStream] ?: d.autoPickStream,
            slowStreamPrompt = p[K.slowStreamPrompt] ?: d.slowStreamPrompt,
            clockFormat = enumOr(p[K.clockFormat], d.clockFormat),
            dateStyle = enumOr(p[K.dateStyle], d.dateStyle),
            uiSize = enumOr(p[K.uiSize], d.uiSize),
            floatingContinue = p[K.floatingContinue] ?: d.floatingContinue,
            continueLimit = p[K.continueLimit] ?: d.continueLimit,
            fastScrollbar = p[K.fastScrollbar] ?: d.fastScrollbar,
            spoilerBlur = p[K.spoilerBlur] ?: d.spoilerBlur,
            scheduleRelative = p[K.scheduleRelative] ?: d.scheduleRelative,
            scheduleBottomUp = p[K.scheduleBottomUp] ?: d.scheduleBottomUp,
            schedulePastDays = p[K.schedulePastDays] ?: d.schedulePastDays,
            scheduleAllShows = p[K.scheduleAllShows] ?: d.scheduleAllShows,
            rateLimits = RateLimits(
                aniListPerMinute = p[K.aniListPerMinute] ?: d.rateLimits.aniListPerMinute,
                otherPerSecond = p[K.otherPerSecond] ?: d.rateLimits.otherPerSecond,
                artworkParallel = p[K.artworkParallel] ?: d.rateLimits.artworkParallel,
            ),
            discoverFeed = FeedLayout.parse(p[K.discoverFeed], p[K.discoverHideInLibrary] ?: d.discoverFeed.hideInLibrary),
            imageCacheMb = p[K.imageCacheMb] ?: d.imageCacheMb,
            alerts = ReleaseAlertSettings(
                onAir = p[K.alertOnAir] ?: d.alerts.onAir,
                remindBeforeMinutes = p[K.alertRemindBefore] ?: d.alerts.remindBeforeMinutes,
                whenStreamable = p[K.alertStreamable] ?: d.alerts.whenStreamable,
                minQuality = enumOr(p[K.alertMinQuality], d.alerts.minQuality),
                minSeeders = p[K.alertMinSeeders] ?: d.alerts.minSeeders,
                preferredGroupsOnly = p[K.alertGroupsOnly] ?: d.alerts.preferredGroupsOnly,
                statuses = p[K.alertStatuses]?.split(',')?.mapNotNull { ListStatus.parse(it) }?.toSet() ?: d.alerts.statuses,
                checkIntervalMinutes = p[K.alertInterval] ?: d.alerts.checkIntervalMinutes,
                autoDownload = p[K.alertAutoDownload] ?: d.alerts.autoDownload,
                downloadWhileChargingOnly = p[K.alertDownloadCharging] ?: d.alerts.downloadWhileChargingOnly,
            ),
            subtitleStyle = SubtitleStyle(
                scale = p[K.subScale] ?: d.subtitleStyle.scale,
                textColor = p[K.subColor] ?: d.subtitleStyle.textColor,
                backgroundColor = p[K.subBackground] ?: d.subtitleStyle.backgroundColor,
                edge = enumOr(p[K.subEdge], d.subtitleStyle.edge),
                bottomOffset = p[K.subOffset] ?: d.subtitleStyle.bottomOffset,
                bold = p[K.subBold] ?: d.subtitleStyle.bold,
            ),
            skipMode = enumOr(p[K.skipMode], d.skipMode),
            videoFit = enumOr(p[K.videoFit], d.videoFit),
            gestures = PlayerGestures(
                swipes = p[K.playerGestures] ?: d.gestures.swipes,
                sideSwipe = enumOr(p[K.gestureSideSwipe], d.gestures.sideSwipe),
                leftSwipe = enumOr(p[K.gestureLeftSwipe], d.gestures.leftSwipe),
                rightSwipe = enumOr(p[K.gestureRightSwipe], d.gestures.rightSwipe),
                sideDoubleTap = enumOr(p[K.gestureSideDoubleTap], d.gestures.sideDoubleTap),
                middleDoubleTapPlays = p[K.gestureMiddleDoubleTap] ?: d.gestures.middleDoubleTapPlays,
                pinchZoom = p[K.gesturePinchZoom] ?: d.gestures.pinchZoom,
                holdSpeed = p[K.gestureHoldSpeed] ?: d.gestures.holdSpeed,
            ),
            debugMode = p[K.debugMode] ?: d.debugMode,
        )
    }.distinctUntilChanged()

    /** Shows whose release notifications the user turned off on their page. */
    val mutedAlerts: Flow<Set<Int>> get() = showFlags.map { it.muted }.distinctUntilChanged()

    /** Shows the user marked (the action card): hidden from Discover, ignored by Activity and alerts, reminded of. */
    val showFlags: Flow<ShowFlags> = store.data.map { p ->
        fun ids(k: Preferences.Key<Set<String>>) = p[k].orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        ShowFlags(hidden = ids(K.hiddenShows), ignored = ids(K.ignoredShows), remind = ids(K.remindShows), muted = ids(K.mutedAlerts))
    }.distinctUntilChanged()

    /** Sets [flag] on or off for [ids]. Reminding unmutes a show's alerts; ending a reminder mutes them. */
    suspend fun setShowFlag(flag: ShowFlag, ids: Collection<Int>, on: Boolean) = store.edit { p ->
        val key = when (flag) {
            ShowFlag.HIDDEN -> K.hiddenShows
            ShowFlag.IGNORED -> K.ignoredShows
            ShowFlag.REMIND -> K.remindShows
        }
        val add = ids.map { it.toString() }.toSet()
        p[key] = if (on) p[key].orEmpty() + add else p[key].orEmpty() - add
        if (flag == ShowFlag.REMIND) p[K.mutedAlerts] = if (on) p[K.mutedAlerts].orEmpty() - add else p[K.mutedAlerts].orEmpty() + add
    }

    /** What was searched for on Discover, the latest first. */
    val recentSearches: Flow<List<String>> = store.data.map { it[K.recentSearches].searches() }.distinctUntilChanged()

    /** Puts [query] first among the recent searches, once whatever its case, keeping the last [RECENT_SEARCHES]. */
    suspend fun addRecentSearch(query: String) {
        val q = query.trim().replace('\n', ' ')
        if (q.isEmpty()) return
        store.edit { p ->
            val before = p[K.recentSearches].searches().filterNot { it.equals(q, ignoreCase = true) }
            p[K.recentSearches] = (listOf(q) + before).take(RECENT_SEARCHES).joinToString("\n")
        }
    }

    suspend fun clearRecentSearches() = store.edit { it.remove(K.recentSearches) }

    private fun String?.searches(): List<String> = orEmpty().split('\n').filter { it.isNotEmpty() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setTitleLanguage(v: TitleLanguage) = store.edit { it[K.titleLanguage] = v.name }
    suspend fun setMaxQuality(v: Quality) = store.edit { it[K.maxQuality] = v.name }
    suspend fun setPreferDualAudio(v: Boolean) = store.edit { it[K.preferDualAudio] = v }
    suspend fun setAvoidHevc(v: Boolean) = store.edit { it[K.avoidHevc] = v }
    suspend fun setPreferredGroups(v: List<String>) = store.edit { it[K.preferredGroups] = v.joinToString(",") }
    suspend fun setCompletionThreshold(v: Float) = store.edit { it[K.completionThreshold] = v.coerceIn(0.5f, 1f) }
    suspend fun setAutoPlayNext(v: Boolean) = store.edit { it[K.autoPlayNext] = v }
    suspend fun setRefresherAfterHours(v: Int) = store.edit { it[K.refresherAfter] = v.coerceAtLeast(0) }
    suspend fun setSubtitleRenderMode(v: SubtitleRenderMode) = store.edit { it[K.subtitleRenderMode] = v.name }
    suspend fun setPreferredAudioLanguage(v: String) = store.edit { it[K.audioLang] = v.trim() }
    suspend fun setFaithfulSubtitles(v: Boolean) = store.edit { it[K.faithfulSubtitles] = v }
    suspend fun setPreferredSubtitleLanguage(v: String) = store.edit { it[K.subtitleLang] = v.trim() }
    suspend fun setMaxConnections(v: Int) = store.edit { it[K.maxConnections] = v.coerceIn(20, 1000) }
    suspend fun setUploadLimit(v: Int) = store.edit { it[K.uploadLimit] = v.coerceAtLeast(0) }
    suspend fun setKeepFiles(v: Boolean) = store.edit { it[K.keepFiles] = v }
    /** 0 = no limit. */
    suspend fun setCacheLimitMb(v: Int) = store.edit { it[K.cacheLimitMb] = if (v <= 0) 0 else v.coerceAtLeast(256) }
    suspend fun setWifiOnly(v: Boolean) = store.edit { it[K.wifiOnly] = v }
    suspend fun setAniListClientId(v: String) = store.edit { it[K.aniListClientId] = v.trim() }
    suspend fun setSyncEnabled(v: Boolean) = store.edit { it[K.syncEnabled] = v }
    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[K.themeMode] = v.name }
    suspend fun setColourTheme(v: ColourTheme) = store.edit { it[K.colourTheme] = v.name }
    suspend fun setBlackDark(v: Boolean) = store.edit { it[K.blackDark] = v }
    suspend fun setHemisphere(v: Hemisphere) = store.edit { it[K.hemisphere] = v.name }
    suspend fun setFont(v: AppFont) = store.edit { it[K.font] = v.name }
    suspend fun setTextScale(v: Int) = store.edit { it[K.textScale] = v.coerceIn(50, 200) }
    suspend fun setTabBarPosition(v: TabBarPosition) = store.edit { it[K.tabBarPosition] = v.name }
    suspend fun setTmdbApiKey(v: String) = store.edit { it[K.tmdbApiKey] = v.trim() }
    suspend fun setPublicTrackers(v: Boolean) = store.edit { it[K.publicTrackers] = v }
    suspend fun setPreload(v: Boolean) = store.edit { it[K.preload] = v }
    suspend fun setAutoPickStream(v: Boolean) = store.edit { it[K.autoPickStream] = v }
    suspend fun setSlowStreamPrompt(v: Boolean) = store.edit { it[K.slowStreamPrompt] = v }

    /** Whether the first launch's "add a source" page was closed once: it isn't put up by itself again. */
    suspend fun sourceSetupSeen(): Boolean = store.data.first()[K.sourceSetupSeen] ?: false
    suspend fun setSourceSetupSeen() = store.edit { it[K.sourceSetupSeen] = true }

    suspend fun setClockFormat(v: ClockFormat) = store.edit { it[K.clockFormat] = v.name }
    suspend fun setDateStyle(v: DateStyle) = store.edit { it[K.dateStyle] = v.name }
    suspend fun setUiSize(v: UiSize) = store.edit { it[K.uiSize] = v.name }
    suspend fun setFloatingContinue(v: Boolean) = store.edit { it[K.floatingContinue] = v }
    suspend fun setContinueLimit(v: Int) = store.edit { it[K.continueLimit] = v.coerceAtLeast(0) }
    suspend fun setFastScrollbar(v: Boolean) = store.edit { it[K.fastScrollbar] = v }
    suspend fun setSpoilerBlur(v: Boolean) = store.edit { it[K.spoilerBlur] = v }
    suspend fun setScheduleRelative(v: Boolean) = store.edit { it[K.scheduleRelative] = v }
    suspend fun setScheduleBottomUp(v: Boolean) = store.edit { it[K.scheduleBottomUp] = v }
    suspend fun setSchedulePastDays(v: Int) = store.edit { it[K.schedulePastDays] = v.coerceIn(0, 90) }
    suspend fun setScheduleAllShows(v: Boolean) = store.edit { it[K.scheduleAllShows] = v }
    suspend fun setRateLimits(v: RateLimits) = store.edit {
        it[K.aniListPerMinute] = v.aniListPerMinute.coerceAtLeast(0)
        it[K.otherPerSecond] = v.otherPerSecond.coerceAtLeast(0)
        it[K.artworkParallel] = v.artworkParallel.coerceIn(1, 16)
    }
    suspend fun setDiscoverFeed(v: FeedLayout) = store.edit {
        it[K.discoverFeed] = v.serialize()
        it[K.discoverHideInLibrary] = v.hideInLibrary
    }
    suspend fun resetDiscoverFeed() = store.edit {
        it.remove(K.discoverFeed)
        it.remove(K.discoverHideInLibrary)
    }
    suspend fun setImageCacheMb(v: Int) = store.edit { it[K.imageCacheMb] = v.coerceIn(64, 16384) }
    suspend fun setAlertOnAir(v: Boolean) = store.edit { it[K.alertOnAir] = v }
    suspend fun setAlertRemindBefore(minutes: Int) = store.edit { it[K.alertRemindBefore] = minutes.coerceIn(0, 24 * 60) }
    suspend fun setAlertStreamable(v: Boolean) = store.edit { it[K.alertStreamable] = v }
    suspend fun setAlertMinQuality(v: Quality) = store.edit { it[K.alertMinQuality] = v.name }
    suspend fun setAlertMinSeeders(v: Int) = store.edit { it[K.alertMinSeeders] = v.coerceIn(0, 10_000) }
    suspend fun setAlertGroupsOnly(v: Boolean) = store.edit { it[K.alertGroupsOnly] = v }
    suspend fun setAlertStatuses(v: Set<ListStatus>) = store.edit { it[K.alertStatuses] = v.joinToString(",") { s -> s.name } }
    suspend fun setAlertInterval(minutes: Int) = store.edit { it[K.alertInterval] = minutes.coerceIn(15, 24 * 60) }
    /**
     * Turning background downloads on also turns on keeping played files (the cache limit applies). The engine keeps
     * what was downloaded in the background either way.
     */
    suspend fun setAutoDownload(v: Boolean) = store.edit {
        it[K.alertAutoDownload] = v
        if (v) it[K.keepFiles] = true
    }
    suspend fun setDownloadWhileChargingOnly(v: Boolean) = store.edit { it[K.alertDownloadCharging] = v }
    suspend fun setSubtitleStyle(v: SubtitleStyle) = store.edit {
        it[K.subScale] = v.scale.coerceIn(0.5f, 2.5f)
        it[K.subColor] = v.textColor
        it[K.subBackground] = v.backgroundColor
        it[K.subEdge] = v.edge.name
        it[K.subOffset] = v.bottomOffset.coerceIn(0f, 0.4f)
        it[K.subBold] = v.bold
    }
    suspend fun setSkipMode(v: SkipMode) = store.edit { it[K.skipMode] = v.name }
    suspend fun setVideoFit(v: VideoFit) = store.edit { it[K.videoFit] = v.name }
    suspend fun setDebugMode(v: Boolean) = store.edit { it[K.debugMode] = v }
    /** Turning the fast disk engine on also ends a fallback after a crash. */
    suspend fun setThreadedDiskIo(v: Boolean) = store.edit {
        it[K.fastDiskEngine] = v
        if (v) it.remove(K.fastDiskFallbackAt)
    }

    /** Nagare crashed in the fast disk engine at [atMs]: the plain one is used until it's turned on again. */
    suspend fun fallBackFromFastDisk(atMs: Long) = store.edit { it[K.fastDiskFallbackAt] = atMs }

    /** Up to when Android's exit records were checked for crashes in the fast disk engine. */
    suspend fun fastDiskCheckedAt(): Long = store.data.first()[K.fastDiskCheckedAt] ?: 0L
    suspend fun setFastDiskCheckedAt(atMs: Long) = store.edit { it[K.fastDiskCheckedAt] = atMs }
    suspend fun setDefaultTab(v: HomeTab) = store.edit { it[K.defaultTab] = v.name }
    suspend fun setLibrarySort(v: LibrarySort) = store.edit { it[K.librarySort] = v.name }
    suspend fun setSwipeZonesInverted(v: Boolean) = store.edit { it[K.swipeZonesInverted] = v }
    suspend fun setAmbientFill(v: Boolean) = store.edit { it[K.ambientFill] = v }
    suspend fun setDiscoverRowScroll(v: Boolean) = store.edit { it[K.discoverRowScroll] = v }
    suspend fun setBackgroundPlay(v: BackgroundPlay) = store.edit { it[K.backgroundPlay] = v.name }
    suspend fun setPipOnBack(v: Boolean) = store.edit { it[K.pipOnBack] = v }
    suspend fun setPipSeekButtons(v: Boolean) = store.edit { it[K.pipSeekButtons] = v }
    suspend fun setKeepScreenOn(v: Boolean) = store.edit { it[K.keepScreenOn] = v }
    suspend fun setNightMode(v: Boolean) = store.edit { it[K.nightMode] = v }
    suspend fun setSeekStepSeconds(v: Int) = store.edit { it[K.seekStep] = v.coerceIn(1, 120) }
    suspend fun setPlayerGestures(v: PlayerGestures) = store.edit {
        it[K.playerGestures] = v.swipes
        it[K.gestureSideSwipe] = v.sideSwipe.name
        it[K.gestureLeftSwipe] = v.leftSwipe.name
        it[K.gestureRightSwipe] = v.rightSwipe.name
        it[K.gestureSideDoubleTap] = v.sideDoubleTap.name
        it[K.gestureMiddleDoubleTap] = v.middleDoubleTapPlays
        it[K.gesturePinchZoom] = v.pinchZoom
        it[K.gestureHoldSpeed] = v.holdSpeed
    }

    suspend fun setPlayerNotification(v: PlayerNotification) = store.edit {
        it[K.notifEnabled] = v.enabled
        it[K.notifSeek] = v.seekButtons
        it[K.notifNext] = v.nextButton
        it[K.notifStop] = v.stopButton
        it[K.notifArtwork] = v.artwork
    }
    /** Turns a show's alerts off (which is also how a reminder ends) or on. */
    suspend fun setAlertsMuted(anilistId: Int, muted: Boolean) =
        if (muted) setShowFlag(ShowFlag.REMIND, listOf(anilistId), on = false)
        else store.edit { it[K.mutedAlerts] = it[K.mutedAlerts].orEmpty() - anilistId.toString() }

    private inline fun <reified T : Enum<T>> enumOr(value: String?, default: T): T =
        value?.let { v -> enumValues<T>().firstOrNull { it.name == v } } ?: default

    private companion object {
        const val RECENT_SEARCHES = 8
    }
}
