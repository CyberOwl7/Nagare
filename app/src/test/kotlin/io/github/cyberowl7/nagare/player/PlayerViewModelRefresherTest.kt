package io.github.cyberowl7.nagare.player

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.FaithfulSubtitleRepository
import io.github.cyberowl7.nagare.core.data.repo.HistoryRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.MetadataRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.sources.AniSkipClient
import io.github.cyberowl7.nagare.core.sources.ChapterReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import javax.inject.Inject

/** The refresher of the previous episode: when it is offered, that it leads back to the episode, and that nothing of it counts. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class PlayerViewModelRefresherTest {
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

    private val show = Anime(987_001, AnimeTitle("Test show"), episodes = 12, durationMinutes = 24)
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

    private val hour = 3_600_000L

    private fun watchedPrevious(hoursAgo: Long, watched: Boolean = true) = runBlocking {
        db.progressDao().upsert(EpisodeProgressEntity(show.id, 2, length, length, watched, System.currentTimeMillis() - hoursAgo * hour, "http:b"))
    }

    private fun previous() = runBlocking { db.progressDao().get(show.id, 2) }

    @Test
    fun `offered only when the previous episode was watched long enough ago`() {
        watchedPrevious(hoursAgo = 13)
        assertThat(open().state.value.refresherOffer).isEqualTo(2)
    }

    @Test
    fun `not offered soon after`() {
        watchedPrevious(hoursAgo = 11)
        assertThat(open().state.value.refresherOffer).isNull()
    }

    @Test
    fun `not offered when the episode goes on from the middle`() {
        watchedPrevious(hoursAgo = 48)
        runBlocking { db.progressDao().upsert(EpisodeProgressEntity(show.id, 3, 600_000, length, false, 1)) }
        assertThat(open().state.value.refresherOffer).isNull()
    }

    @Test
    fun `swiped away, it stays away when the source changes`() {
        watchedPrevious(hoursAgo = 13)
        val vm = open()
        vm.dismissRefresher()
        assertThat(vm.state.value.refresherOffer).isNull()
        vm.retry()
        until("it's ready again") { vm.state.value.media?.generation == 2 }
        assertThat(vm.state.value.refresherOffer).isNull()
    }

    @Test
    fun `without a stream for the previous episode, the episode plays and says why`() {
        watchedPrevious(hoursAgo = 13)
        val vm = open()
        vm.startRefresher()
        until("the episode is back") { vm.state.value.media?.generation == 2 }
        assertThat(vm.state.value.refresher).isNull()
        assertThat(vm.state.value.title).isEqualTo("Test show · Episode 3")
        assertThat(vm.state.value.notice).contains("No refresher of episode 2")
        assertThat(vm.state.value.error).isNull()
    }

    @Test
    fun `plays scenes of the previous episode, counts nothing, then the episode`() {
        runBlocking { addons.add("https://streams.test/manifest.json") }
        watchedPrevious(hoursAgo = 13)
        val before = previous()
        val vm = open()
        vm.startRefresher()
        until("the refresher is ready") { vm.state.value.media?.generation == 2 }
        assertThat(vm.state.value.title).isEqualTo("Test show · Episode 2")
        assertThat(vm.state.value.refresher).isEqualTo(RefresherState(2, 3))
        assertThat(vm.state.value.refresherOffer).isNull()

        vm.onReady(2, length)
        until("its scenes are chosen") {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            vm.state.value.refresher!!.scenes.isNotEmpty()
        }
        vm.onPlayingChanged(2, true)
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            vm.onProgress(2, 1_290_000L + it, length, force = true)
        }
        assertThat(vm.state.value.completed).isFalse()

        vm.finishRefresher()
        until("the episode is back") { vm.state.value.media?.generation == 3 }
        assertThat(vm.state.value.media!!.url).isEqualTo("http://127.0.0.1:9/a.mkv")
        assertThat(vm.state.value.media!!.startPositionMs).isEqualTo(0)
        assertThat(vm.state.value.refresher).isNull()
        assertThat(vm.state.value.refresherOffer).isNull()
        Thread.sleep(200)
        assertThat(previous()).isEqualTo(before)
        assertThat(runBlocking { history.local.first() }.filter { it.event.anilistId == show.id }).isEmpty()
    }
}
