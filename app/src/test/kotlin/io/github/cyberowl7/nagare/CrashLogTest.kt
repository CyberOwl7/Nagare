package io.github.cyberowl7.nagare

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.di.DataModule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CrashLogTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `a crash is reported once, until dismissed`() {
        assertThat(CrashLog.pending(context)).isNull()
        CrashLog.record(context, Thread.currentThread(), IllegalStateException("stream list broke"))

        val report = CrashLog.pending(context)
        assertThat(report).contains("Nagare ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID})")
        assertThat(report).contains("IllegalStateException: stream list broke")
        assertThat(report).contains("CrashLogTest")

        CrashLog.dismiss(context)
        assertThat(CrashLog.pending(context)).isNull()
    }

    @Test
    fun `torrents are kept off shared storage`() {
        // On shared storage the media storage process serves libtorrent's mapped files, and its crashes took Nagare down.
        val dir = DataModule.torrentDir(context)
        assertThat(dir.canonicalPath).startsWith(context.cacheDir.canonicalPath)
        assertThat(dir.canonicalPath).doesNotContain(context.externalCacheDir!!.canonicalPath)
    }
}
