package io.github.cyberowl7.nagare.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.StreamPreferences
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.torrent.TorrentSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** How ASS/SSA subtitles are drawn; mirrors ass-media's render types the app offers. */
enum class SubtitleRenderMode { OVERLAY_OPEN_GL, OVERLAY_CANVAS, EFFECTS_OPEN_GL, CUES }

enum class ThemeMode { DARK, LIGHT, SYSTEM }

enum class TabBarPosition { BOTTOM, TOP }

data class AppSettings(
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val stream: StreamPreferences = StreamPreferences(),
    val completionThreshold: Float = ProgressRules.DEFAULT_COMPLETION_THRESHOLD,
    val autoPlayNext: Boolean = true,
    val subtitleRenderMode: SubtitleRenderMode = SubtitleRenderMode.OVERLAY_OPEN_GL,
    /** ISO 639 codes, e.g. "ja" and "en". Empty = player default. */
    val preferredAudioLanguage: String = "ja",
    val preferredSubtitleLanguage: String = "en",
    val torrent: TorrentSettings = TorrentSettings(),
    val wifiOnly: Boolean = false,
    /** Overrides the AniList client id baked into the build. */
    val aniListClientId: String = "",
    val syncEnabled: Boolean = true,
    /** Dark is the default: the app is made for watching. */
    val themeMode: ThemeMode = ThemeMode.DARK,
    /** Android 12+ wallpaper colours instead of Nagare's own palette. */
    val dynamicColor: Boolean = false,
    val tabBarPosition: TabBarPosition = TabBarPosition.BOTTOM,
    /** Optional TMDB API key (v3) or read access token (v4) for higher-resolution backdrops. */
    val tmdbApiKey: String = "",
)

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
        val subtitleRenderMode = stringPreferencesKey("subtitle_render_mode")
        val audioLang = stringPreferencesKey("audio_lang")
        val subtitleLang = stringPreferencesKey("subtitle_lang")
        val maxConnections = intPreferencesKey("max_connections")
        val uploadLimit = intPreferencesKey("upload_limit_kibps")
        val keepFiles = booleanPreferencesKey("keep_files")
        val cacheLimitMb = intPreferencesKey("cache_limit_mb")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val aniListClientId = stringPreferencesKey("anilist_client_id")
        val syncEnabled = booleanPreferencesKey("sync_enabled")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val tabBarPosition = stringPreferencesKey("tab_bar_position")
        val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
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
            subtitleRenderMode = enumOr(p[K.subtitleRenderMode], d.subtitleRenderMode),
            preferredAudioLanguage = p[K.audioLang] ?: d.preferredAudioLanguage,
            preferredSubtitleLanguage = p[K.subtitleLang] ?: d.preferredSubtitleLanguage,
            torrent = TorrentSettings(
                maxConnections = p[K.maxConnections] ?: d.torrent.maxConnections,
                uploadLimitKiBps = p[K.uploadLimit] ?: d.torrent.uploadLimitKiBps,
                keepFiles = p[K.keepFiles] ?: d.torrent.keepFiles,
                cacheLimitBytes = (p[K.cacheLimitMb]?.toLong()?.shl(20)) ?: d.torrent.cacheLimitBytes,
            ),
            wifiOnly = p[K.wifiOnly] ?: d.wifiOnly,
            aniListClientId = p[K.aniListClientId] ?: d.aniListClientId,
            syncEnabled = p[K.syncEnabled] ?: d.syncEnabled,
            themeMode = enumOr(p[K.themeMode], d.themeMode),
            dynamicColor = p[K.dynamicColor] ?: d.dynamicColor,
            tabBarPosition = enumOr(p[K.tabBarPosition], d.tabBarPosition),
            tmdbApiKey = p[K.tmdbApiKey] ?: d.tmdbApiKey,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setTitleLanguage(v: TitleLanguage) = store.edit { it[K.titleLanguage] = v.name }
    suspend fun setMaxQuality(v: Quality) = store.edit { it[K.maxQuality] = v.name }
    suspend fun setPreferDualAudio(v: Boolean) = store.edit { it[K.preferDualAudio] = v }
    suspend fun setAvoidHevc(v: Boolean) = store.edit { it[K.avoidHevc] = v }
    suspend fun setPreferredGroups(v: List<String>) = store.edit { it[K.preferredGroups] = v.joinToString(",") }
    suspend fun setCompletionThreshold(v: Float) = store.edit { it[K.completionThreshold] = v.coerceIn(0.5f, 1f) }
    suspend fun setAutoPlayNext(v: Boolean) = store.edit { it[K.autoPlayNext] = v }
    suspend fun setSubtitleRenderMode(v: SubtitleRenderMode) = store.edit { it[K.subtitleRenderMode] = v.name }
    suspend fun setPreferredAudioLanguage(v: String) = store.edit { it[K.audioLang] = v.trim() }
    suspend fun setPreferredSubtitleLanguage(v: String) = store.edit { it[K.subtitleLang] = v.trim() }
    suspend fun setMaxConnections(v: Int) = store.edit { it[K.maxConnections] = v.coerceIn(20, 1000) }
    suspend fun setUploadLimit(v: Int) = store.edit { it[K.uploadLimit] = v.coerceAtLeast(0) }
    suspend fun setKeepFiles(v: Boolean) = store.edit { it[K.keepFiles] = v }
    suspend fun setCacheLimitMb(v: Int) = store.edit { it[K.cacheLimitMb] = v.coerceAtLeast(256) }
    suspend fun setWifiOnly(v: Boolean) = store.edit { it[K.wifiOnly] = v }
    suspend fun setAniListClientId(v: String) = store.edit { it[K.aniListClientId] = v.trim() }
    suspend fun setSyncEnabled(v: Boolean) = store.edit { it[K.syncEnabled] = v }
    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[K.themeMode] = v.name }
    suspend fun setDynamicColor(v: Boolean) = store.edit { it[K.dynamicColor] = v }
    suspend fun setTabBarPosition(v: TabBarPosition) = store.edit { it[K.tabBarPosition] = v.name }
    suspend fun setTmdbApiKey(v: String) = store.edit { it[K.tmdbApiKey] = v.trim() }

    private inline fun <reified T : Enum<T>> enumOr(value: String?, default: T): T =
        value?.let { v -> enumValues<T>().firstOrNull { it.name == v } } ?: default
}
