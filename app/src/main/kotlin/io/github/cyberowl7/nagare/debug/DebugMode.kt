package io.github.cyberowl7.nagare.debug

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.CrashLog
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.model.Secrets
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Settings → Debug. While on, [DebugLog] lines go to a file that survives a crash (each is written out within a moment,
 * and a process killed by a signal keeps what it wrote), the torrent's numbers are logged every 2 s, and [export]
 * bundles that with Android's record of recent exits and the app's logcat, to share: without the keys that addresses
 * and errors can have in them ([Secrets]).
 */
@Singleton
class DebugMode @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val engine: TorrentEngine,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val dir = File(context.filesDir, "debug")
    private var file: FileSink? = null
    private var statsJob: Job? = null

    fun start() {
        scope.launch {
            settings.settings.map { it.debugMode }.distinctUntilChanged().collect { on -> if (on) enable() else disable() }
        }
    }

    @Synchronized
    private fun enable() {
        if (file != null) return
        val sink = FileSink(dir).also { file = it }
        DebugLog.sink = sink
        DebugLog.log("app") { "debug mode on · ${describeBuild()}" }
        // Only what bears on playback: the rest holds keys (TMDB, AniList client) that don't belong in a shared log.
        scope.launch {
            val s = settings.current()
            DebugLog.log("app") {
                "settings: torrent ${s.torrent}, stream ${s.stream}, subtitles ${s.subtitleRenderMode}, autoPick ${s.autoPickStream}, " +
                    "slowStreamPrompt ${s.slowStreamPrompt}, wifiOnly ${s.wifiOnly}"
            }
        }
        statsJob = scope.launch {
            while (isActive) {
                engine.stats.value?.let { st -> DebugLog.log("stats") { st.toString() } }
                delay(2_000)
            }
        }
    }

    @Synchronized
    private fun disable() {
        val sink = file ?: return
        DebugLog.log("app") { "debug mode off" }
        statsJob?.cancel()
        DebugLog.sink = null
        sink.close()
        file = null
    }

    /** Size of the debug log on disk. */
    fun logBytes(): Long = dir.listFiles()?.sumOf(File::length) ?: 0

    fun clear() {
        file?.truncate()
        File(dir, FileSink.OLD).delete()
        if (file == null) File(dir, FileSink.CURRENT).delete()
    }

    /** Everything worth sending in one text file: build, recent exits, the last crash, the debug log, logcat. Off the main thread. */
    fun export(): File {
        val out = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively(); mkdirs() }
            .resolve("nagare-debug-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt")
        file?.flush()
        out.bufferedWriter().use { w ->
            w.appendLine("== Nagare debug report ==").appendLine(describeBuild()).appendLine()
            w.appendLine("== Recent exits (Android's record, newest first) ==").appendLine(Secrets.redact(CrashLog.exitHistory(context))).appendLine()
            CrashLog.pending(context)?.let { w.appendLine("== Last crash report ==").appendLine(it).appendLine() }
            w.appendLine("== Debug log ==")
            listOf(FileSink.OLD, FileSink.CURRENT).map { File(dir, it) }.filter(File::isFile).forEach { f ->
                f.forEachLine { w.appendLine(Secrets.redact(it)) }
            }
            w.appendLine().appendLine("== logcat (this app's lines) ==")
            logcat().lineSequence().forEach { w.appendLine(Secrets.redact(it)) }
        }
        return out
    }

    private fun logcat(): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "5000").redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor(5, TimeUnit.SECONDS)
        text
    }.getOrElse { "logcat unavailable: ${it.message}" }

    private fun describeBuild() =
        "Nagare ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · ${Build.SUPPORTED_ABIS.joinToString()}"

    companion object {
        /** Under the cache, where the FileProvider shares it (res/xml/file_paths.xml). */
        const val EXPORT_DIR = "debug-share"
    }
}

/**
 * Appends timestamped lines to [CURRENT] on its own thread, written out as soon as the queue is empty; past [maxBytes]
 * the file becomes [OLD] and a new one starts, so the log keeps the latest 2 × [maxBytes].
 */
internal class FileSink(private val dir: File, private val maxBytes: Long = 4L shl 20) : DebugLog.Sink {
    /** Asks the writer to signal once everything queued before it is in the file (and to empty the file first). */
    private class Marker(val truncate: Boolean) { val done = CountDownLatch(1) }

    private val queue = LinkedBlockingQueue<Any>()
    private val dropped = AtomicInteger()
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var running = true

    private val writer = Thread(::run, "nagare-debug-log").apply { isDaemon = true; start() }

    override fun write(tag: String, message: String) {
        if (!running) return
        if (queue.size > MAX_QUEUED) {
            dropped.incrementAndGet()
            return
        }
        val stamp = synchronized(time) { time.format(Date()) }
        queue.put("$stamp [${Thread.currentThread().name}] $tag: $message\n")
    }

    /** Waits (up to a second) until what's queued so far is in the file. */
    fun flush() = mark(truncate = false)

    fun truncate() = mark(truncate = true)

    private fun mark(truncate: Boolean) {
        if (!running) return
        val m = Marker(truncate)
        queue.put(m)
        m.done.await(1, TimeUnit.SECONDS)
    }

    fun close() {
        flush()
        running = false
        writer.interrupt()
    }

    private fun run() {
        dir.mkdirs()
        var out: FileOutputStream? = null
        try {
            out = open()
            while (running) {
                val batch = StringBuilder()
                val markers = mutableListOf<Marker>()
                var next: Any? = queue.take()
                while (next != null) {
                    when (next) {
                        is Marker -> markers += next
                        else -> batch.append(next as String)
                    }
                    next = queue.poll()
                }
                dropped.getAndSet(0).takeIf { it > 0 }?.let { batch.append("(debug log: $it lines dropped, too many at once)\n") }
                if (batch.isNotEmpty()) out!!.write(batch.toString().toByteArray())
                if (markers.any { it.truncate } || File(dir, CURRENT).length() > maxBytes) {
                    out!!.close()
                    if (markers.any { it.truncate }) File(dir, CURRENT).delete() else File(dir, CURRENT).renameTo(File(dir, OLD).also { it.delete() })
                    out = open()
                }
                markers.forEach { it.done.countDown() }
            }
        } catch (_: InterruptedException) {
        } catch (_: IOException) {
            // The disk is full, say: the log ends here, rather than Nagare crashing over it.
        } finally {
            running = false
            queue.clear()
            runCatching { out?.close() }
        }
    }

    // Unbuffered: each batch is one write() to the kernel, which keeps it even if the process is killed right after.
    private fun open() = FileOutputStream(File(dir, CURRENT), true)

    companion object {
        const val CURRENT = "debug.log"
        const val OLD = "debug.1.log"
        private const val MAX_QUEUED = 100_000
    }
}
