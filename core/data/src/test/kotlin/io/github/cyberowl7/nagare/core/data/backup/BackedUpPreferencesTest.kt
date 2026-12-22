package io.github.cyberowl7.nagare.core.data.backup

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** With Robolectric: without an Android version, DataStore replaces files in a way that fails on Windows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackedUpPreferencesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = intPreferencesKey("n")
    private val file get() = File(tmp.root, "settings.preferences_pb")
    private val recovered = mutableListOf<Long?>()

    private fun backups(secret: Boolean = false) = FileBackups(file, File(tmp.root, "copies"), keepOlder = !secret)

    /** Nagare from a start until it's closed. */
    private fun <T> run(secret: Boolean = false, block: suspend (BackedUpPreferences) -> T): T = runBlocking {
        val job = SupervisorJob()
        try {
            block(BackedUpPreferences.create(backups(secret), emptyIsDamage = !secret, CoroutineScope(Dispatchers.IO + job)) { recovered += it })
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun value(secret: Boolean = false) = run(secret) { it.data.first()[key] }

    private fun set(n: Int, secret: Boolean = false) = run(secret) { store -> store.edit { it[key] = n } }

    private val garbage = ByteArray(200) { 0xFF.toByte() }

    @Test
    fun `a damaged file goes back to the last change`() {
        set(1)
        set(2)
        file.writeBytes(garbage)
        val madeAt = backups().copies().first().lastModified()
        assertThat(value()).isEqualTo(2)
        assertThat(recovered).containsExactly(madeAt)
        // Repaired: it's read as usual from now on, and can be changed.
        assertThat(value()).isEqualTo(2)
        set(3)
        assertThat(value()).isEqualTo(3)
        assertThat(recovered).hasSize(1)
    }

    @Test
    fun `a change to a damaged file builds on the copy, not on nothing`() {
        val other = intPreferencesKey("other")
        set(1)
        file.writeBytes(garbage)
        run { store -> store.edit { it[other] = 5 } }
        assertThat(value()).isEqualTo(1)
    }

    @Test
    fun `with the newest copy damaged too, the older one is used, and without any it starts empty`() {
        set(1)
        set(2)
        file.writeBytes(garbage)
        backups().copies().first().writeBytes(garbage)
        assertThat(value()).isEqualTo(1)

        file.writeBytes(garbage)
        backups().copies().forEach { it.writeBytes(garbage) }
        recovered.clear()
        assertThat(value()).isNull()
        assertThat(recovered).containsExactly(null)
        set(4)
        assertThat(value()).isEqualTo(4)
    }

    @Test
    fun `an emptied or deleted file comes back`() {
        set(1)
        file.writeBytes(ByteArray(0))
        assertThat(value()).isEqualTo(1)
        file.delete()
        assertThat(value()).isEqualTo(1)
        assertThat(recovered).hasSize(2)
    }

    @Test
    fun `a first start has nothing to recover`() {
        assertThat(value()).isNull()
        assertThat(recovered).isEmpty()
    }

    @Test
    fun `a file from before there were copies gets one`() {
        set(1)
        backups().forget()
        run { it.keep() }
        file.writeBytes(garbage)
        assertThat(value()).isEqualTo(1)
    }

    @Test
    fun `a login that was logged out of doesn't come back`() {
        set(1, secret = true)
        run(secret = true) { store -> store.edit { it.clear() } }
        assertThat(value(secret = true)).isNull()
        file.writeBytes(garbage)
        assertThat(value(secret = true)).isNull()
        file.delete()
        assertThat(value(secret = true)).isNull()
    }
}
