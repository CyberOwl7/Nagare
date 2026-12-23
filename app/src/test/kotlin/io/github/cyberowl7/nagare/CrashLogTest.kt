package io.github.cyberowl7.nagare

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.di.DataModule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager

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
    fun `a report has no keys in it`() {
        CrashLog.record(context, Thread.currentThread(), IllegalStateException("Can't open https://debrid.example/dl/SECRET/1.mkv?key=SECRET"))
        val report = CrashLog.pending(context)
        assertThat(report).contains("Can't open https://debrid.example/…")
        assertThat(report).doesNotContain("SECRET")
        CrashLog.dismiss(context)
    }

    @Test
    fun `a native crash Android recorded before this version was installed is marked as an older version's`() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime = 2_000_000L
        val exit = ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setReason(ApplicationExitInfo.REASON_SIGNALED).setStatus(11).setTimestamp(1_000_000L).build()
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit)

        val report = CrashLog.pending(context)
        assertThat(report).contains("Reported by Nagare ${BuildConfig.VERSION_NAME}")
        assertThat(report).contains("killed by a signal · signal 11 (SIGSEGV)")
        assertThat(report).contains("Before this version was installed")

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
