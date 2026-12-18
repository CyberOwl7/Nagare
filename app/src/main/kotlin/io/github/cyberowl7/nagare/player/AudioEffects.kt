package io.github.cyberowl7.nagare.player

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi

/** A volume boost choice: its name and its gain in millibels. */
data class SoundBoost(val label: String, val gainMb: Int)

/**
 * The player's sound effects, on its audio session: a volume boost for quiet releases ([LoudnessEnhancer]) and night
 * mode, a compressor that lifts quiet dialogue and holds back loud scenes ([DynamicsProcessing], Android 9+). An
 * effect a device refuses is left off; playback goes on without it.
 */
class AudioEffects {
    private var sessionId = NO_SESSION
    private var enhancer: LoudnessEnhancer? = null
    private var dynamics: Any? = null

    /** How much louder ([BOOST_LEVELS] index; 0 is off). */
    var boost = 0
        set(value) {
            val level = value.coerceIn(0, BOOST_LEVELS.lastIndex)
            if (level == field) return
            field = level
            apply()
        }

    var night = false
        set(value) {
            if (value == field) return
            field = value
            apply()
        }

    /** The player's audio session, once known and whenever it changes. */
    fun attach(audioSessionId: Int) {
        if (audioSessionId == sessionId) return
        release()
        sessionId = audioSessionId
        apply()
    }

    fun release() {
        runCatching { enhancer?.release() }
        enhancer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { (dynamics as? DynamicsProcessing)?.release() }
        dynamics = null
        sessionId = NO_SESSION
    }

    private fun apply() {
        if (sessionId == NO_SESSION) return
        val gain = BOOST_LEVELS[boost].gainMb
        if (gain > 0) {
            val e = enhancer ?: runCatching { LoudnessEnhancer(sessionId) }.onFailure { Log.w(TAG, "No volume boost", it) }.getOrNull()?.also { enhancer = it }
            runCatching {
                e?.setTargetGain(gain)
                e?.enabled = true
            }
        } else {
            runCatching { enhancer?.enabled = false }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) applyNight()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyNight() {
        val current = dynamics as? DynamicsProcessing
        if (!night) {
            runCatching { current?.enabled = false }
            return
        }
        val d = current ?: runCatching { nightProcessing(sessionId) }.onFailure { Log.w(TAG, "No night mode", it) }.getOrNull()?.also { dynamics = it }
        runCatching { d?.enabled = true }
    }

    companion object {
        /** No audio session yet (ExoPlayer's C.AUDIO_SESSION_ID_UNSET is 0 too, but it is an unstable API). */
        private const val NO_SESSION = 0

        private const val TAG = "NagarePlayer"

        val BOOST_LEVELS = listOf(SoundBoost("Off", 0), SoundBoost("Low", 300), SoundBoost("Medium", 600), SoundBoost("High", 1000))

        /** Whether night mode can work here. */
        val nightSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        /**
         * One full-range compressor band (4:1 above −32 dB, quick attack, slow release, +9 dB made up after it) and a
         * limiter at −2 dB so the lifted sound never clips.
         */
        @RequiresApi(Build.VERSION_CODES.P)
        private fun nightProcessing(sessionId: Int): DynamicsProcessing {
            val band = DynamicsProcessing.MbcBand(true, 20_000f, 10f, 250f, 4f, -32f, 6f, -90f, 1f, 0f, 9f)
            val mbc = DynamicsProcessing.Mbc(true, true, 1).apply { setBand(0, band) }
            val limiter = DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -2f, 0f)
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, true, 1, false, 0, true,
            ).setMbcAllChannelsTo(mbc).setLimiterAllChannelsTo(limiter).build()
            return DynamicsProcessing(0, sessionId, config)
        }
    }
}
