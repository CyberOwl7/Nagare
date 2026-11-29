package io.github.cyberowl7.nagare.core.model

/**
 * Debug mode's event log (Settings → Debug). While it's off [sink] is null and [log] neither builds its message nor
 * does anything else; while it's on, the app's sink keeps each line with its time and thread.
 */
object DebugLog {
    fun interface Sink {
        fun write(tag: String, message: String)
    }

    @Volatile
    var sink: Sink? = null

    val enabled: Boolean get() = sink != null

    inline fun log(tag: String, message: () -> String) {
        sink?.write(tag, message())
    }

    fun error(tag: String, message: String, e: Throwable? = null) {
        val s = sink ?: return
        s.write(tag, if (e == null) message else "$message: ${e.stackTraceToString()}")
    }
}
