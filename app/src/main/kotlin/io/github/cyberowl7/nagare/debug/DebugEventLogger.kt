package io.github.cyberowl7.nagare.debug

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.util.EventLogger
import io.github.cyberowl7.nagare.core.model.DebugLog

/** Media3's event logger (states, formats, decoders, load errors, dropped frames), into the debug log as well as logcat. */
@OptIn(UnstableApi::class)
class DebugEventLogger : EventLogger("NagarePlayer") {
    override fun logd(msg: String) {
        super.logd(msg)
        DebugLog.log("player") { msg }
    }

    override fun loge(msg: String) {
        super.loge(msg)
        DebugLog.log("player") { "ERROR $msg" }
    }
}
