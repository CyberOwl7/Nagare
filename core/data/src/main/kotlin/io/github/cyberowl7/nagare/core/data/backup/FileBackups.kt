package io.github.cyberowl7.nagare.core.data.backup

import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Automatic copies of [file] in [dir], to go back to when it turns out damaged: the newest, and (with [keepOlder]) two
 * older ones, renewed once a day and once a week at most. They're for when the newest can't be read either, and for
 * what's only noticed later: a good copy of a library that something emptied is no help.
 */
class FileBackups(
    val file: File,
    private val dir: File,
    private val keepOlder: Boolean = true,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val newest = File(dir, file.name + ".newest")
    private val older = File(dir, file.name + ".older")
    private val oldest = File(dir, file.name + ".oldest")

    /** The copies there are, newest first. Each one's last-modified time is when it was made. */
    fun copies(): List<File> = listOf(newest, older, oldest).filter { it.isFile }

    /** Copies [file] as it is now; nothing to do when the newest copy is the same. Only call it with a file known to be good. */
    @Synchronized
    fun keep() {
        if (!file.isFile) return
        val bytes = file.readBytes()
        if (newest.isFile && newest.readBytes().contentEquals(bytes)) return
        keep { it.writeBytes(bytes) }
    }

    /** Keeps what [write] puts in the file it's given. When it throws, the copies stay as they were. */
    @Synchronized
    fun keep(write: (File) -> Unit) {
        val madeAt = now()
        dir.mkdirs()
        val tmp = File(dir, file.name + ".making")
        try {
            write(tmp)
            tmp.syncToDisk()
            tmp.setLastModified(madeAt)
            if (keepOlder && newest.isFile && madeAt - older.lastModified() !in 0 until OLDER_MS) {
                if (older.isFile && madeAt - oldest.lastModified() !in 0 until OLDEST_MS) older.moveOver(oldest)
                newest.moveOver(older)
            }
            tmp.moveOver(newest)
        } finally {
            tmp.delete()
        }
    }

    /** Deletes the newest copy: the file holds something else now, but the older ones may still be wanted. */
    @Synchronized
    fun forgetNewest() {
        newest.delete()
    }

    /** Deletes the copies: what they hold isn't to come back. */
    @Synchronized
    fun forget() = copies().forEach { it.delete() }

    private companion object {
        /** Past this age, the older copy makes way for the one that was the newest. */
        const val OLDER_MS = 24 * 60 * 60_000L

        /** The same for the oldest copy, which makes way for the older one. */
        const val OLDEST_MS = 7 * OLDER_MS
    }
}

/** Replaces [target] with this file in one step; File.renameTo won't replace a file on every platform (Windows). */
internal fun File.moveOver(target: File) {
    Files.move(toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** Waits until the file's content is on the disk: renamed before that, a power cut can leave it empty. */
internal fun File.syncToDisk() = FileChannel.open(toPath(), StandardOpenOption.WRITE).use { it.force(true) }

/** Writes the file whole: whatever happens meanwhile, it holds either what it did or all of [bytes]. */
internal fun File.writeWhole(bytes: ByteArray) {
    parentFile?.mkdirs()
    val tmp = File("$path.tmp")
    FileOutputStream(tmp).use {
        it.write(bytes)
        it.fd.sync()
    }
    tmp.moveOver(this)
}
