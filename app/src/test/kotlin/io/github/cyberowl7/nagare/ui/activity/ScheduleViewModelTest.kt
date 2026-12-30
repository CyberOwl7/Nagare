package io.github.cyberowl7.nagare.ui.activity

import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.di.FakeApis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** What the schedule asks AniList for, and in which order: today is there before the days after it. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class ScheduleViewModelTest {
    @get:Rule val hilt = HiltAndroidRule(this)

    @Inject lateinit var db: NagareDatabase
    @Inject lateinit var catalog: CatalogRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val store = ViewModelStore()
    private val watching = CoroutineScope(Dispatchers.Default)

    private val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    private val tomorrow = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()

    /** Where each request for airings starts, in the order they came. */
    private val asked = CopyOnWriteArrayList<Long>()
    private val laterMayAnswer = CountDownLatch(1)
    @Volatile private var laterFails = false

    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
        val from = Regex("\"from\":(\\d+)").find(body)!!.groupValues[1].toLong()
        asked += from
        val today = from < tomorrow - 1
        if (!today) {
            laterMayAnswer.await(10, TimeUnit.SECONDS)
            if (laterFails) throw IOException("offline")
        }
        // Today's first airing is at midnight sharp.
        val airing = if (today) """{"episode":1,"airingAt":$midnight,"media":${FakeApis.media(1)}}"""
        else """{"episode":2,"airingAt":$tomorrow,"media":${FakeApis.media(4)}}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body("""{"data":{"Page":{"pageInfo":{"hasNextPage":false},"airingSchedules":[$airing]}}}""".toResponseBody("application/json".toMediaType()))
            .build()
    }.build()

    @Before fun setUp() {
        hilt.inject()
        runBlocking { settings.setScheduleAllShows(true) }
    }

    @After fun tearDown() {
        laterMayAnswer.countDown()
        watching.cancel()
        store.clear()
        runBlocking { settings.setScheduleAllShows(false) }
        appScope.cancel()
    }

    private fun open(): ScheduleViewModel {
        val activity = ActivityRepository(
            db.libraryDao(), db.progressDao(), db.animeDao(), catalog, AniListClient(http, { null }), settings, appScope,
        )
        val vm = ScheduleViewModel(activity, settings)
        store.put("vm", vm)
        watching.launch { vm.state.collect {} }
        return vm
    }

    /** Runs what's due on the main thread until [condition] holds; answers come in on other threads. */
    private fun until(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "waited too long until $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun shown(s: ScheduleState) = (s.airedToday + s.days.flatMap { it.second }).map { it.anime.id }

    @Test
    fun `all shows, today is there while the days after it still load`() {
        val vm = open()
        until("today is shown") { vm.state.value.run { loaded && allShows && fetch == null } }
        assertThat(shown(vm.state.value)).containsExactly(1)
        assertThat(vm.state.value.later).isEqualTo(Airings.Loading)
        laterMayAnswer.countDown()
        until("the other days are there") { vm.state.value.later == null }
        assertThat(shown(vm.state.value)).containsExactly(1, 4).inOrder()
        // From the second before each, so an airing at midnight counts.
        assertThat(asked).containsExactly(midnight - 1, tomorrow - 1).inOrder()
    }

    @Test
    fun `all shows, days that failed leave today there and load again when asked`() {
        laterFails = true
        laterMayAnswer.countDown()
        val vm = open()
        until("the other days failed") { vm.state.value.later == Airings.Failed }
        assertThat(shown(vm.state.value)).containsExactly(1)
        laterFails = false
        vm.loadAll()
        until("the other days are there") { vm.state.value.run { fetch == null && later == null } }
        assertThat(shown(vm.state.value)).containsExactly(1, 4).inOrder()
        assertThat(asked.count { it == midnight - 1 }).isEqualTo(1)
    }
}
