package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import io.github.cyberowl7.nagare.core.model.FaithfulSubtitles
import io.github.cyberowl7.nagare.core.model.TrackMemory
import io.github.cyberowl7.nagare.core.model.TrackPick
import java.util.Locale

/** One audio, subtitle or video track the user can pick. */
data class TrackOption(
    val type: Int,
    val group: Tracks.Group?,
    val index: Int,
    val title: String,
    val detail: String,
    val selected: Boolean,
    /** As the file names it, for remembering the pick ([TrackMemory]). */
    val language: String? = null,
    val label: String? = null,
    val forced: Boolean = false,
    /** A subtitle file loaded from the phone ([PlayerTracks.EXTERNAL_ID]), not one of the stream's own. */
    val external: Boolean = false,
) {
    /** How [TrackMemory] compares it. */
    val candidate: TrackMemory.Candidate get() = TrackMemory.Candidate(language, label, forced)

    /** What to remember when the user picks it. */
    val pick: TrackPick get() = TrackMemory.pickOf(language, label, forced)
}

@OptIn(UnstableApi::class)
object PlayerTracks {
    /** The id given to a subtitle file loaded from the phone. */
    const val EXTERNAL_ID = "nagare-external-subtitle"

    /**
     * Plays the track [pick] remembers among [type]'s [options], if one matches ([TrackMemory.match]) and isn't playing
     * already. True if it switched.
     */
    fun applyRemembered(player: Player, options: List<TrackOption>, pick: TrackPick): Boolean {
        val own = options.filterNot { it.external }
        val i = TrackMemory.match(pick, own.map { it.candidate }) ?: return false
        val option = own[i]
        if (option.selected && !(option.type == C.TRACK_TYPE_TEXT && subtitlesOff(player))) return false
        select(player, option)
        return true
    }

    /** The tracks of [type] (C.TRACK_TYPE_AUDIO, _TEXT or _VIDEO) the device can play, as pickable options. */
    fun options(tracks: Tracks, type: Int): List<TrackOption> {
        val out = mutableListOf<TrackOption>()
        var n = 0
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i, /* allowExceedsCapabilities = */ true)) continue
                n++
                val f = group.getTrackFormat(i)
                out += TrackOption(
                    type = type,
                    group = group,
                    index = i,
                    title = title(f.language, f.label, n, type),
                    detail = detail(
                        mime = f.sampleMimeType ?: f.containerMimeType,
                        codecs = f.codecs,
                        channels = f.channelCount,
                        width = f.width,
                        height = f.height,
                        forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                        default = f.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
                        label = f.label,
                        language = f.language,
                    ),
                    selected = group.isTrackSelected(i),
                    language = f.language,
                    label = f.label,
                    forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                    external = f.id?.contains(EXTERNAL_ID) == true,
                )
            }
        }
        return out
    }

    /** Plays [option]'s track for its type, instead of the automatic pick. */
    fun select(player: Player, option: TrackOption) {
        val group = option.group ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(option.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.index))
            .build()
    }

    /** Turns subtitles off (or back on with the automatic pick). */
    fun setSubtitlesOff(player: Player, off: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, off)
            .build()
    }

    fun subtitlesOff(player: Player): Boolean = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes

    /** "English", "Japanese · Commentary", or "Track 2" when the file names no language. */
    fun title(language: String?, label: String?, number: Int, type: Int): String {
        val lang = languageName(language)
        val own = label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(lang, ignoreCase = true) }
        val honorifics = "Honorifics".takeIf { TrackMemory.normalizeLanguage(language) == FaithfulSubtitles.HONORIFICS_LANGUAGE }
        val name = if (own?.contains("honorific", ignoreCase = true) == true) own else listOfNotNull(own, honorifics).joinToString(" · ").ifEmpty { null }
        return when {
            lang != null && name != null -> "$lang · $name"
            lang != null -> lang
            name != null -> name
            else -> (if (type == C.TRACK_TYPE_TEXT) "Subtitles " else "Track ") + number
        }
    }

    /** "AAC · 5.1", "ASS · forced", "1920×1080 · HEVC". */
    fun detail(
        mime: String?,
        codecs: String?,
        channels: Int,
        width: Int,
        height: Int,
        forced: Boolean,
        default: Boolean,
        label: String? = null,
        language: String? = null,
    ): String = listOfNotNull(
        if (width > 0 && height > 0) "$width×$height" else null,
        codecName(mime, codecs),
        channelsName(channels),
        "forced".takeIf { forced || label?.contains("forced", ignoreCase = true) == true || language?.contains("forced") == true },
        "default".takeIf { default },
    ).distinct().joinToString(" · ")

    fun languageName(code: String?): String? {
        val c = code?.trim()?.takeIf { it.isNotEmpty() && it != C.LANGUAGE_UNDETERMINED && it != "und" } ?: return null
        // Middle English, by the code, is how releases tag their English track with honorifics.
        val locale = Locale.forLanguageTag(if (TrackMemory.normalizeLanguage(c) == FaithfulSubtitles.HONORIFICS_LANGUAGE) "en" else c)
        val name = locale.getDisplayLanguage(Locale.getDefault()).takeIf { it.isNotBlank() && !it.equals(c, ignoreCase = true) } ?: return c
        val region = locale.getDisplayCountry(Locale.getDefault()).takeIf { it.isNotBlank() }
        return name.replaceFirstChar { it.titlecase(Locale.getDefault()) } + (region?.let { " ($it)" } ?: "")
    }

    private fun channelsName(channels: Int): String? = when {
        channels <= 0 || channels == Format.NO_VALUE -> null
        channels == 1 -> "mono"
        channels == 2 -> "stereo"
        channels == 6 -> "5.1"
        channels == 8 -> "7.1"
        else -> "$channels ch"
    }

    private fun codecName(mime: String?, codecs: String?): String? = when (mime) {
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_AC3 -> "AC-3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MP3"
        MimeTypes.TEXT_SSA, "text/x-ass" -> "ASS"
        MimeTypes.APPLICATION_SUBRIP -> "SRT"
        MimeTypes.TEXT_VTT -> "WebVTT"
        MimeTypes.APPLICATION_PGS -> "PGS"
        MimeTypes.APPLICATION_VOBSUB -> "VobSub"
        MimeTypes.APPLICATION_TTML -> "TTML"
        MimeTypes.VIDEO_H264 -> "H.264"
        MimeTypes.VIDEO_H265 -> "HEVC"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP9 -> "VP9"
        null -> codecs?.substringBefore('.')?.uppercase()
        else -> mime.substringAfter('/').removePrefix("x-").uppercase()
    }
}
