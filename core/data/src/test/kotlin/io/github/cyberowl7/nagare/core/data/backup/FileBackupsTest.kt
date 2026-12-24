package io.github.cyberowl7.nagare.core.data.backup

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileBackupsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day = 24 * 60 * 60_000L
    private var now = 1_700_000_000_000L
    private val file get() = File(tmp.root, "data.json")
    private val dir get() = File(tmp.root, "copies")
    private val backups by lazy { FileBackups(file, dir) { now } }

    private fun texts() = backups.copies().map { it.readText() }

    private fun change(text: String, laterMs: Long = 60_000) {
        now += laterMs
        file.writeText(text)
        backups.keep()
    }

    @Test
    fun `the newest state is kept, with one renewed once a day and one renewed once a week`() {
        backups.keep()
        assertThat(texts()).isEmpty() // nothing to copy yet
        change("1")
        assertThat(texts()).containsExactly("1")
        change("2")
        change("3")
        assertThat(texts()).containsExactly("3", "1").inOrder()
        change("4", laterMs = 2 * day)
        assertThat(texts()).containsExactly("4", "3", "1").inOrder()
        change("5")
        change("5b")
        assertThat(texts()).containsExactly("5b", "4", "1").inOrder()
        assertThat(backups.copies().first().lastModified()).isEqualTo(now)
        // The same again isn't copied: the copy keeps its age.
        val madeAt = now
        change("5b")
        assertThat(backups.copies().first().lastModified()).isEqualTo(madeAt)
        // However often it changes, there's one that's days old.
        for (hour in 1..24 * 30) {
            change("$hour", laterMs = day / 24)
            val ages = backups.copies().map { (now - it.lastModified()) / day.toDouble() }
            assertThat(ages).hasSize(3)
            if (hour > 24 * 10) assertThat(ages.last()).isAtLeast(1.0)
        }
    }

    @Test
    fun `a copy that fails leaves the ones there are`() {
        change("1")
        change("2")
        assertThrows(IOException::class.java) { backups.keep { it.writeText("half"); throw IOException("disk full") } }
        assertThat(texts()).containsExactly("2", "1").inOrder()
        assertThat(dir.list()!!.toList()).hasSize(2)
    }

    @Test
    fun `without an older copy, only the last state is there`() {
        val secret = FileBackups(file, dir, keepOlder = false) { now }
        for (text in listOf("token", "")) {
            now += 2 * day
            file.writeText(text)
            secret.keep()
        }
        assertThat(secret.copies().map { it.readText() }).containsExactly("")
    }

    @Test
    fun `a damaged or lost json file comes back from the newest copy that can be read`() {
        val recovered = mutableListOf<Long?>()
        fun json() = BackedUpJsonFile(backups, ListSerializer(Int.serializer())) { recovered += it }
        assertThat(json().read()).isNull()
        assertThat(recovered).isEmpty() // a new install, nothing is damaged
        json().write(listOf(1))
        now += 60_000
        json().write(listOf(1, 2))

        file.writeText("[1,")
        assertThat(json().read()).containsExactly(1, 2).inOrder()
        assertThat(recovered).containsExactly(now)
        assertThat(file.readText()).isEqualTo("[1,2]") // repaired, so it's read as usual from now on
        assertThat(json().read()).containsExactly(1, 2).inOrder()
        assertThat(recovered).hasSize(1)

        file.delete()
        assertThat(json().read()).containsExactly(1, 2).inOrder()

        file.writeText("")
        backups.copies().first().writeText("damaged too")
        assertThat(json().read()).containsExactly(1)
    }

    @Test
    fun `a damaged json file without a copy starts over, and says so once`() {
        val recovered = mutableListOf<Long?>()
        file.writeText("not json")
        val json = BackedUpJsonFile(backups, ListSerializer(Int.serializer())) { recovered += it }
        repeat(2) { assertThat(json.read()).isNull() }
        assertThat(recovered).containsExactly(null)
        json.write(listOf(3))
        assertThat(json.read()).containsExactly(3)
    }

    @Test
    fun `a json file from before there were copies gets one when it's read`() {
        file.writeText("[7]")
        assertThat(BackedUpJsonFile(backups, ListSerializer(Int.serializer())) { }.read()).containsExactly(7)
        assertThat(texts()).containsExactly("[7]")
    }

    @Test
    fun `what was recovered is told until dismissed, also after a restart`() {
        val log = File(tmp.root, "recovered.json")
        RecoveryLog(log).add(Recovery("settings", 5))
        RecoveryLog(log).add(Recovery("library", null))
        RecoveryLog(log).add(Recovery("settings", 6))
        fun pending() = runBlocking { withTimeout(5_000) { RecoveryLog(log).pending.first() } }
        assertThat(pending()).containsExactly(Recovery("library", null), Recovery("settings", 6)).inOrder()
        RecoveryLog(log).dismiss()
        assertThat(pending()).isEmpty()
    }
}
