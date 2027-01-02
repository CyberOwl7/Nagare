package io.github.cyberowl7.nagare.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.sources.GitHubReleaseClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateCheckerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hour = 60 * 60_000L

    @Test
    fun `a check is due after twelve hours, or when the last one is in the future`() {
        val now = 1_000 * hour
        assertThat(UpdateChecker.isDue(now, last = 0)).isTrue()
        assertThat(UpdateChecker.isDue(now, last = now - 12 * hour)).isTrue()
        assertThat(UpdateChecker.isDue(now, last = now - 11 * hour)).isFalse()
        assertThat(UpdateChecker.isDue(now, last = now + hour)).isTrue()
    }

    @Test
    fun `a check that failed doesn't put off the next one`() = runBlocking<Unit> {
        var online = false
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (!online) throw IOException("offline")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not Found").body("".toResponseBody()).build()
        }.build()
        val checker = UpdateChecker(context, GitHubReleaseClient(http))
        fun last() = context.getSharedPreferences("updates", Context.MODE_PRIVATE).getLong("last_check", 0)

        assertThat(checker.checkNow()).isInstanceOf(UpdateCheck.Failed::class.java)
        assertThat(last()).isEqualTo(0)
        online = true
        assertThat(checker.checkNow()).isEqualTo(UpdateCheck.UpToDate)
        assertThat(last()).isGreaterThan(0)
    }
}
