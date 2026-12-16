package io.github.cyberowl7.nagare.core.model

/** A release's version, as Nagare's tags and versionName spell it: "0.7.19", "v0.8.0", "1.0.0-beta2". */
data class AppVersion(val parts: List<Int>, val preRelease: String?) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(parts.size, other.parts.size)) {
            val c = parts.getOrElse(i) { 0 }.compareTo(other.parts.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        // 1.0.0-beta comes before 1.0.0.
        return when {
            preRelease == other.preRelease -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            else -> preRelease.compareTo(other.preRelease)
        }
    }

    companion object {
        /** Null for anything that isn't a version (a debug build's "dev", an empty tag). */
        fun parse(text: String): AppVersion? {
            val clean = text.trim().removePrefix("v").removePrefix("V")
            val main = clean.substringBefore('-').substringBefore('+')
            val parts = main.split('.').map { it.toIntOrNull() ?: return null }
            if (parts.isEmpty()) return null
            val pre = clean.substringAfter('-', "").substringBefore('+').takeIf { it.isNotEmpty() }
            return AppVersion(parts, pre)
        }

        /** Whether [latest] is a newer release than [current]; false when either can't be read. */
        fun isNewer(latest: String, current: String): Boolean {
            val l = parse(latest) ?: return false
            val c = parse(current) ?: return false
            return l > c
        }
    }
}
