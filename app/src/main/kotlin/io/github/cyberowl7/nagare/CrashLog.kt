package io.github.cyberowl7.nagare

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.cyberowl7.nagare.core.model.Secrets
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps what ended Nagare's last run, to show and share at the next start (there's no device to debug on): a Kotlin
 * crash's stack trace, written by the uncaught-exception handler, else Android's own record (11+) of a native crash,
 * an ANR, or a kill because a process Nagare relied on died.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    private const val PREFS = "crash-log"
    private const val SEEN_EXIT = "seenExitMs"
    private const val MAX_TRACE_CHARS = 32 * 1024

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { record(app, thread, e) }
            previous?.uncaughtException(thread, e)
        }
    }

    internal fun record(context: Context, thread: Thread, e: Throwable) {
        val trace = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()
        file(context).writeText(header(System.currentTimeMillis()) + "Crash in thread \"${thread.name}\"\n\n" + trace)
    }

    /**
     * How the last run ended badly, as text to share, so without the keys an address in it may have; null when it
     * didn't (or that was already shown). Off the main thread.
     */
    fun pending(context: Context): String? {
        val own = file(context).takeIf { it.isFile }?.readText()
        val system = if (Build.VERSION.SDK_INT >= 30) systemExit(context, includeKotlinCrashes = own == null) else null
        return listOfNotNull(own, system).joinToString("\n\n").ifEmpty { null }?.let(Secrets::redact)
    }

    /**
     * When the app last died of a native crash in libtorrent after [sinceMs] (epoch ms), or null. The crash's
     * tombstone names the library; one Android kept without a trace counts too. Off the main thread.
     */
    fun torrentNativeCrashAfter(context: Context, sinceMs: Long): Long? {
        if (Build.VERSION.SDK_INT < 30) return null
        return exits(context)
            .filter { it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && it.timestamp > sinceMs }
            .firstOrNull { exit ->
                val trace = runCatching { exit.traceInputStream?.use { it.readBytes() } }.getOrNull()
                trace == null || String(trace, Charsets.ISO_8859_1).contains("libtorrent4j")
            }?.timestamp
    }

    /** The report was seen: show it no more. Off the main thread. */
    fun dismiss(context: Context) {
        file(context).delete()
        val latest = if (Build.VERSION.SDK_INT >= 30) exits(context).maxOfOrNull { it.timestamp } else null
        latest?.let { prefs(context).edit().putLong(SEEN_EXIT, it).apply() }
    }

    @RequiresApi(30)
    private fun systemExit(context: Context, includeKotlinCrashes: Boolean): String? {
        val seen = prefs(context).getLong(SEEN_EXIT, 0)
        val wanted = buildSet {
            addAll(listOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_DEPENDENCY_DIED, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE))
            if (includeKotlinCrashes) add(ApplicationExitInfo.REASON_CRASH)
        }
        val exit = exits(context).firstOrNull { it.timestamp > seen && it.reason in wanted } ?: return null
        val signal = if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || exit.reason == ApplicationExitInfo.REASON_SIGNALED) {
            " · signal ${exit.status}${SIGNALS[exit.status]?.let { " ($it)" }.orEmpty()}"
        } else ""
        // Android keeps exits across updates: one from before this version was installed isn't this version's.
        val installedAt = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrNull()
        val body = buildString {
            append(header(exit.timestamp, reportedOnly = true))
            if (installedAt != null && exit.timestamp < installedAt) {
                append("Before this version was installed (${time(installedAt)}): it was an older version that ended.\n")
            }
            append("Android ended the app: ${REASONS[exit.reason] ?: "reason ${exit.reason}"}$signal\n")
            exit.description?.takeIf { it.isNotBlank() }?.let { append("Description: $it\n") }
            append("Importance: ${exit.importance}\n")
            // An ANR's trace is text; a native crash's (Android 12+) is a binary tombstone, not worth showing.
            if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                runCatching { exit.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                    ?.let { append("\n").append(it.take(MAX_TRACE_CHARS)) }
            }
        }
        return body
    }

    /** Android's record of the app's recent exits, newest first, one a line (Android 11+). Off the main thread. */
    fun exitHistory(context: Context): String {
        if (Build.VERSION.SDK_INT < 30) return "(Android 11+ only)"
        return exits(context).joinToString("\n") { e ->
            "${time(e.timestamp)} · ${REASONS[e.reason] ?: "reason ${e.reason}"} · status ${e.status}" +
                "${SIGNALS[e.status]?.takeIf { e.reason == ApplicationExitInfo.REASON_SIGNALED || e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }?.let { " ($it)" }.orEmpty()} · " +
                "importance ${e.importance}${e.description?.let { " · $it" }.orEmpty()}"
        }.ifEmpty { "(none)" }
    }

    @RequiresApi(30)
    private fun exits(context: Context): List<ApplicationExitInfo> =
        runCatching { context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 10) }
            .getOrNull().orEmpty()

    /** [reportedOnly]: Android's record, which doesn't say which version ended, so only the reporting one is known. */
    private fun header(atMs: Long, reportedOnly: Boolean = false): String =
        (if (reportedOnly) "Reported by " else "") + "Nagare ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID})\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "At ${time(atMs)}\n"

    private fun time(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(ms))

    private fun file(context: Context) = File(context.filesDir, FILE)
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val SIGNALS = mapOf(4 to "SIGILL", 6 to "SIGABRT", 7 to "SIGBUS", 8 to "SIGFPE", 9 to "SIGKILL", 11 to "SIGSEGV")
    private val REASONS = mapOf(
        ApplicationExitInfo.REASON_CRASH to "crash",
        ApplicationExitInfo.REASON_CRASH_NATIVE to "native crash",
        ApplicationExitInfo.REASON_ANR to "not responding (ANR)",
        ApplicationExitInfo.REASON_DEPENDENCY_DIED to "a process it depends on died",
        ApplicationExitInfo.REASON_SIGNALED to "killed by a signal",
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE to "failed to start",
        ApplicationExitInfo.REASON_EXIT_SELF to "exited by itself",
        ApplicationExitInfo.REASON_LOW_MEMORY to "low memory",
        ApplicationExitInfo.REASON_PERMISSION_CHANGE to "a permission changed",
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE to "too much CPU or memory",
        ApplicationExitInfo.REASON_USER_REQUESTED to "stopped by the user",
        ApplicationExitInfo.REASON_USER_STOPPED to "user stopped",
        ApplicationExitInfo.REASON_OTHER to "other",
        ApplicationExitInfo.REASON_FREEZER to "frozen",
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE to "app state changed",
        ApplicationExitInfo.REASON_PACKAGE_UPDATED to "app updated",
    )
}
