package io.github.cyberowl7.nagare.ui

import android.database.sqlite.SQLiteFullException
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** A change that can't be written is told about, instead of closing the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SaveFailuresTest {
    private val crashes = mutableListOf<Throwable>()

    private fun savingFails(with: Throwable): Throwable? = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val told = async(Dispatchers.Unconfined) { SaveFailures.failures.first() }
        val thread = Thread.currentThread()
        val before = thread.uncaughtExceptionHandler
        thread.setUncaughtExceptionHandler { _, e -> crashes += e }
        try {
            scope.launchSaving { throw with }
        } finally {
            thread.uncaughtExceptionHandler = before
        }
        yield()
        assertThat(scope.isActive).isTrue()
        if (crashes.isEmpty()) withTimeout(5_000) { told.await() } else null.also { told.cancel() }
    }

    @Test
    fun `full storage is told about`() {
        listOf(IOException("No space left on device"), SQLiteFullException("database or disk is full")).forEach {
            assertThat(savingFails(it)).isSameInstanceAs(it)
        }
        assertThat(crashes).isEmpty()
    }

    @Test
    fun `a bug still crashes, so that it's reported`() {
        val bug = IllegalStateException("bug")
        assertThat(savingFails(bug)).isNull()
        assertThat(crashes).containsExactly(bug)
    }
}
