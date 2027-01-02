package io.github.cyberowl7.nagare.player

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.FaithfulSubtitleRepository
import io.github.cyberowl7.nagare.core.data.repo.HistoryRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.MetadataRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.sources.AniSkipClient
import io.github.cyberowl7.nagare.core.sources.ChapterReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** What counts as started, completed and ended, by what the player reports to its view model. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class PlayerViewModelCompletionTest {
    @get:Rule val hilt = HiltAndroidRule(this)

    @Inject lateinit var coordinator: PlaybackCoordinator
    @Inject lateinit var catalog: CatalogRepository
    @Inject lateinit var db: NagareDatabase
    @Inject lateinit var streams: StreamRepository
    @Inject lateinit var addons: AddonRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var chapters: ChapterReader
    @Inject lateinit var aniSkip: AniSkipClient
    @Inject lateinit var history: HistoryRepository
    @Inject lateinit var metadata: MetadataRepository
    @Inject lateinit var showPlayback: ShowPlaybackStore
    @Inject lateinit var faithful: FaithfulSubtitleRepository
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val show = Anime(987_001, AnimeTitle("Test show"), episodes = 12, durationMinutes = 24, malId = 987)
    private val length = 1_440_000L
    private val store = ViewModelStore()

    /** Asks for no sync: the app's would leave work waiting that fails whichever test runs next in this JVM. */
    private lateinit var library: LibraryRepository

    @Before fun setUp() {
        hilt.inject()
        library = LibraryRepository(db, db.libraryDao(), db.progressDao(), db.animeDao(), db.syncDao(), settings, catalog, history) {}
        runBlocking { catalog.cache(listOf(show)) }
    }

    @After fun tearDown() {
        store.clear()
        appScope.cancel()
    }

    /** The player's view model, with episode 3's direct link ready to play as its first media. */
    private fun open(): PlayerViewModel {
        val request = PlaybackRequest(show.id, 3, "Test show · Episode 3", streamKey = "http:a", url = "http://127.0.0.1:9/a.mkv")
        val vm = PlayerViewModel(
            SavedStateHandle(mapOf(PlayerActivity.EXTRA_REQUEST to request.encode())),
            coordinator, catalog, library, streams, addons, settings, chapters, aniSkip, history, metadata, showPlayback, faithful, appScope,
        )
        store.put("vm", vm)
        until("the media is ready") { vm.state.value.media != null }
        return vm
    }

    /** Runs what's due on the main thread until [condition] holds; what's saved is written on other threads. */
    private fun until(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "waited too long until $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** Plays for [seconds] up to [endMs], reported once a second as [PlayerActivity] does. */
    private fun PlayerViewModel.play(seconds: Int, endMs: Long, durationMs: Long = length) {
        onPlayingChanged(1, true)
        for (left in seconds - 1 downTo 0) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            onProgress(1, endMs - left * 1_000, durationMs)
        }
    }

    private fun PlayerViewModel.pause(positionMs: Long, durationMs: Long = length) {
        onPlayingChanged(1, false)
        onProgress(1, positionMs, durationMs, force = true)
    }

    private fun saved() = runBlocking { library.progressFor(show.id, 3) }
    private fun events() = runBlocking { history.local.first() }.filter { it.event.anilistId == show.id }.map { it.event.type }

    /** Long enough for a write that shouldn't have been asked for to show up. */
    private fun settle() = repeat(30) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }

    @Test
    fun `a file of a second doesn't count, and its end offers other streams instead of the next episode`() {
        val vm = open()
        vm.onReady(1, 1_000)
        assertThat(vm.state.value.notTheEpisode).isTrue()
        vm.onPlayingChanged(1, true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        vm.onEnded(1, 1_000)
        settle()
        assertThat(vm.state.value.error).contains("only 0:01 long instead of about 24 min")
        assertThat(vm.state.value.tried).containsExactly("http:a")
        assertThat(vm.state.value.loadingNext).isFalse()
        assertThat(vm.state.value.completed).isFalse()
        assertThat(saved()).isNull()
        assertThat(events()).isEmpty()
    }

    @Test
    fun `a clip that plays for a while doesn't count either`() {
        val vm = open()
        vm.onReady(1, 60_000)
        assertThat(vm.state.value.notice).contains("only 1:00 long")
        vm.play(seconds = 60, endMs = 60_000, durationMs = 60_000)
        vm.onEnded(1, 60_000)
        settle()
        assertThat(vm.state.value.error).isNotNull()
        assertThat(saved()).isNull()
        assertThat(events()).isEmpty()
    }

    @Test
    fun `a short file goes on where it was when its stream is opened again, but another source doesn't`() {
        val vm = open()
        vm.onReady(1, 300_000)
        vm.play(seconds = 5, endMs = 240_000, durationMs = 300_000)
        assertThat(vm.reconnect(1)).isTrue()
        until("it's open again") { vm.state.value.media?.generation == 2 }
        assertThat(vm.state.value.media!!.startPositionMs).isEqualTo(240_000)

        val other = Stream("a", "A", StreamSource.Http("http://127.0.0.1:9/b.mkv"), "A", "B")
        vm.switchTo(other)
        until("the other source is open") { vm.state.value.media?.generation == 3 }
        assertThat(vm.state.value.media!!.startPositionMs).isEqualTo(0)
        assertThat(saved()).isNull()
    }

    @Test
    fun `a rewatched episode left before its ending goes on there`() {
        runBlocking {
            library.setStatus(show, ListStatus.REPEATING)
            library.setProgress(show, 2)
            db.progressDao().upsert(EpisodeProgressEntity(show.id, 3, length, length, watched = true, updatedAt = 1))
        }
        aniSkip = endingFrom(1_340) // 93 %
        val vm = open()
        vm.onReady(1, length)
        until("the ending is known") { vm.state.value.skips.isNotEmpty() }
        vm.play(seconds = 10, endMs = 1_296_000)
        vm.pause(1_296_000)
        until("its place is saved") { saved()?.positionMs == 1_296_000L }
        val entry = runBlocking { library.entry(show.id).first() }
        assertThat(ProgressRules.inProgress(entry, listOf(saved()!!))?.episode).isEqualTo(3)
        store.clear()
        assertThat(open().state.value.media!!.startPositionMs).isEqualTo(1_296_000)
    }

    @Test
    fun `an episode left in its last seconds goes on early enough to count`() {
        runBlocking { db.progressDao().upsert(EpisodeProgressEntity(show.id, 3, length - 3_000, length, watched = false, updatedAt = 1)) }
        val vm = open()
        assertThat(vm.state.value.media!!.startPositionMs).isEqualTo(length - 10_000)
        vm.onReady(1, length)
        settle()
        vm.play(seconds = 9, endMs = length - 1_000)
        vm.onEnded(1, length)
        until("it's saved as watched") { saved()?.watched == true }
    }

    @Test
    fun `an episode is started after a few seconds, not before`() {
        val vm = open()
        vm.onReady(1, length)
        assertThat(vm.state.value.notTheEpisode).isFalse()
        vm.play(seconds = 4, endMs = 4_000)
        vm.pause(4_000)
        settle()
        assertThat(saved()).isNull()
        assertThat(events()).isEmpty()

        vm.play(seconds = 2, endMs = 6_000)
        until("it's saved and in History") { saved() != null && events().isNotEmpty() }
        assertThat(saved()!!.watched).isFalse()
        assertThat(events()).containsExactly(WatchEventType.STARTED)
    }

    @Test
    fun `passing the threshold completes the episode once, and it stays so`() {
        val vm = open()
        vm.onReady(1, length)
        settle() // no ending found: neither the file nor AniSkip can be reached
        vm.play(seconds = 10, endMs = 1_223_000) // 85 % is 1,224 s
        assertThat(vm.state.value.completed).isFalse()
        vm.play(seconds = 1, endMs = 1_224_000)
        assertThat(vm.state.value.completed).isTrue()
        assertThat(vm.state.value.completedNotice).isEqualTo("Episode 3 completed")
        until("it's saved as watched") { saved()?.watched == true }

        vm.consumeCompletedNotice()
        vm.play(seconds = 5, endMs = 600_000) // back to an earlier scene
        vm.play(seconds = 5, endMs = 1_300_000)
        assertThat(vm.state.value.completed).isTrue()
        assertThat(vm.state.value.completedNotice).isNull()
    }

    /** AniSkip answering that the ending runs from [startSec], once [answer] is counted down. */
    private fun endingFrom(startSec: Int, answer: CountDownLatch = CountDownLatch(0)) = AniSkipClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            answer.await(10, TimeUnit.SECONDS)
            val body = """{"found":true,"results":[{"skipType":"ed","interval":{"startTime":$startSec,"endTime":${startSec + 90}}}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build(),
    )

    @Test
    fun `an episode completes when its ending starts, not at the threshold before it`() {
        aniSkip = endingFrom(1_320)
        val vm = open()
        vm.onReady(1, length)
        until("the ending is known") { vm.state.value.skips.isNotEmpty() }
        vm.play(seconds = 20, endMs = 1_319_000)
        vm.pause(1_319_000)
        until("its place is saved") { saved()?.positionMs == 1_319_000L }
        assertThat(vm.state.value.completed).isFalse()
        assertThat(saved()!!.watched).isFalse()

        // Left there and opened again: it goes on, rather than from the start as a finished one would.
        store.clear()
        val again = open()
        assertThat(again.state.value.media!!.startPositionMs).isEqualTo(1_319_000)
        again.onReady(1, length)
        until("the ending is known") { again.state.value.skips.isNotEmpty() }
        until("it completes") {
            again.play(seconds = 6, endMs = 1_321_000)
            again.state.value.completed
        }
        until("it's saved as watched and counted") { saved()!!.watched && WatchEventType.COUNTED in events() }
    }

    @Test
    fun `past the threshold, completing waits until it's known whether there's an ending`() {
        val answer = CountDownLatch(1)
        aniSkip = endingFrom(1_200, answer)
        val vm = open()
        vm.onReady(1, length)
        vm.play(seconds = 10, endMs = 1_300_000)
        vm.pause(1_300_000)
        until("its place is saved") { saved() != null }
        assertThat(vm.state.value.completed).isFalse()
        answer.countDown()
        until("the ending is known") { vm.state.value.skips.isNotEmpty() }
        until("it completes") {
            vm.play(seconds = 1, endMs = 1_301_000)
            vm.state.value.completed
        }
        until("it's counted, though its place was already past the ending's start") { WatchEventType.COUNTED in events() }
    }

    @Test
    fun `an opening may be guessed once no marks were found, but not in a clip or a film`() {
        val vm = open()
        assertThat(vm.state.value.usualOpening).isFalse()
        vm.onReady(1, length)
        until("the marks had their chance") { vm.state.value.usualOpening }

        store.clear()
        val clip = open()
        clip.onReady(1, 60_000)
        settle()
        assertThat(clip.state.value.usualOpening).isFalse()

        store.clear()
        runBlocking { catalog.cache(listOf(show.copy(format = AnimeFormat.MOVIE))) }
        val film = open()
        film.onReady(1, length)
        settle()
        assertThat(film.state.value.usualOpening).isFalse()
    }

    @Test
    fun `guessing the opening waits for AniSkip, a few seconds at most`() {
        val answer = CountDownLatch(1)
        aniSkip = endingFrom(1_320, answer)
        val vm = open()
        vm.onReady(1, length)
        settle()
        assertThat(vm.state.value.usualOpening).isFalse()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertThat(vm.state.value.usualOpening).isTrue()
        answer.countDown()
    }

    @Test
    fun `the episode list has those that are out, with how far each was watched`() {
        runBlocking {
            library.setProgress(show, 2)
            db.progressDao().upsert(EpisodeProgressEntity(show.id, 4, length / 2, length, false, 1))
        }
        val vm = open()
        appScope.launch { vm.episodes.collect {} }
        until("the list is there") { vm.episodes.value.size == 12 && vm.episodes.value[3].progress != null }
        assertThat(vm.episodes.value.filter { it.watched }.map { it.number }).containsExactly(1, 2)
        assertThat(vm.episodes.value[3].progress).isEqualTo(0.5f)
        assertThat(vm.state.value.episode).isEqualTo(3)
        assertThat(vm.state.value.hasEpisodes).isTrue()
    }

    @Test
    fun `an episode picked from the list replaces one still being looked for`() {
        val vm = open()
        assertThat(vm.playPicked(7)).isNull()
        assertThat(vm.state.value.loadingNext).isTrue()
        assertThat(vm.playPicked(5)).isNull()
        until("the search is over") { !vm.state.value.loadingNext }
        settle()
        // No sources in this test: the one playing goes on, and only the last pick is reported.
        assertThat(vm.state.value.episode).isEqualTo(3)
        assertThat(listOfNotNull(vm.state.value.notice, vm.state.value.error).joinToString()).contains("episode 5")
    }
}
