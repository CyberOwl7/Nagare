package io.github.cyberowl7.nagare.core.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.HistoryRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncOutcome
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.ListImport
import io.github.cyberowl7.nagare.core.model.ListStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var db: NagareDatabase
    private lateinit var accounts: AccountStore
    private lateinit var library: LibraryRepository
    private lateinit var sync: SyncRepository
    private lateinit var activity: ActivityRepository
    private lateinit var accountRepo: AccountRepository
    /** The AniList user a token belongs to. */
    private var viewerId = 7
    private var syncRequests = 0

    /** Remote list state the fake AniList serves; saves update it. */
    private val remote = mutableMapOf<Int, Triple<Long, String, Int>>() // mediaId -> (entryId, status, progress)
    private var nextRemoteId = 100L
    private var failAuth = false
    /** A media id whose saves AniList refuses (a validation error), as it would every time. */
    private var refuse: Int? = null
    /** What AniList answers a list request with, instead of [remote]'s list. */
    private var listAnswer: String? = null
    /** AniList answers saves with a server error, as during an outage. */
    private var savesDown = false
    /** Called before a list replaces the library. */
    private var safetyCopy: suspend () -> Unit = {}
    /** The scoreRaw each save sent, oldest first (null when it sent none). */
    private val sentScores = mutableListOf<Int?>()

    private val show = Anime(1, AnimeTitle("Show"), episodes = 12)

    private fun media(id: Int) =
        """{"id":$id,"title":{"romaji":"Anime $id"},"coverImage":{},"format":"TV","status":"FINISHED","episodes":12,"genres":[]}"""

    private fun entryJson(mediaId: Int) = remote.getValue(mediaId).let { (id, status, progress) ->
        """{"id":$id,"status":"$status","progress":$progress,"score":0,"updatedAt":1,"media":${media(mediaId)}}"""
    }

    private val save = Regex(""""mediaId":(\d+),"status":"(\w+)","progress":(\d+)""")

    @Before fun setUp() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (failAuth) return MockResponse(code = 400, body = """{"errors":[{"message":"Invalid token"}]}""")
                val body = request.body!!.utf8()
                return when {
                    "Viewer" in body -> MockResponse(body = """{"data":{"Viewer":{"id":$viewerId,"name":"u$viewerId","avatar":{}}}}""")
                    "SaveMediaListEntry" in body && savesDown -> MockResponse(code = 503)
                    "SaveMediaListEntry" in body && save.find(body)!!.groupValues[1].toInt() == refuse ->
                        MockResponse(code = 400, body = """{"errors":[{"message":"Validation error.","status":400}],"data":null}""")
                    "SaveMediaListEntry" in body -> {
                        sentScores += Regex(""""scoreRaw":(\d+)""").find(body)?.groupValues?.get(1)?.toInt()
                        val (mediaId, status, progress) = save.find(body)!!.destructured
                        val id = remote[mediaId.toInt()]?.first ?: nextRemoteId++
                        remote[mediaId.toInt()] = Triple(id, status, progress.toInt())
                        MockResponse(body = """{"data":{"SaveMediaListEntry":${entryJson(mediaId.toInt())}}}""")
                    }
                    "MediaListCollection" in body && listAnswer != null -> MockResponse(body = listAnswer!!)
                    "MediaListCollection" in body -> MockResponse(
                        body = """{"data":{"MediaListCollection":{"lists":[{"entries":[${remote.keys.joinToString(",") { entryJson(it) }}]}]}}}""",
                    )
                    "DeleteMediaListEntry" in body -> {
                        val id = Regex(""""id":(\d+)""").find(body)!!.groupValues[1].toLong()
                        remote.entries.removeIf { it.value.first == id }
                        MockResponse(body = """{"data":{"DeleteMediaListEntry":{"deleted":true}}}""")
                    }
                    else -> MockResponse(code = 500)
                }
            }
        }
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NagareDatabase::class.java).allowMainThreadQueries().build()
        accounts = AccountStore(
            PreferenceDataStoreFactory.create { tmp.newFile("account.preferences_pb").also { it.delete() } },
            object : SecretCipher {
                override fun encrypt(plain: ByteArray) = plain.reversedArray()
                override fun decrypt(cipher: ByteArray) = cipher.reversedArray()
            },
        )
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { tmp.newFile("settings.preferences_pb").also { it.delete() } })
        val aniList = AniListClient(OkHttpClient(), { accounts.token() }, server.url("/"))
        val catalog = CatalogRepository(aniList, db.animeDao())
        library = LibraryRepository(db, db.libraryDao(), db.progressDao(), db.animeDao(), db.syncDao(), settings, catalog, HistoryRepository(db.watchEventDao(), catalog, aniList, accounts)) { syncRequests++ }
        sync = SyncRepository(aniList, db, accounts, db.libraryDao(), db.syncDao(), catalog, { safetyCopy() }) { syncRequests++ }
        accountRepo = AccountRepository(accounts, aniList, settings, { syncRequests++ }, { sync }, "1234")
        activity = ActivityRepository(db.libraryDao(), db.progressDao(), db.animeDao(), catalog, aniList, settings, scope)
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        server.close()
    }

    private suspend fun login() = accounts.save("token", System.currentTimeMillis() + 100_000, 7, "me", null)

    @Test
    fun `watching offline then logging in pushes local progress and pulls remote entries`() = runBlocking {
        library.savePlayback(show, 1, positionMs = 1_400_000, durationMs = 1_440_000, streamKey = "bt:x:1")
        library.mark(show, mapOf(2 to true))
        assertThat(syncRequests).isEqualTo(2)
        assertThat(sync.sync()).isEqualTo(SyncOutcome.NotLoggedIn)

        remote[2] = Triple(50, "PLANNING", 0)
        login()
        val outcome = sync.sync() as SyncOutcome.Done
        assertThat(outcome.pushed).isEqualTo(1)
        assertThat(remote[1]).isEqualTo(Triple(100L, "CURRENT", 2))

        val entries = library.library.first().associate { it.entry.anilistId to it.entry }
        assertThat(entries.keys).containsExactly(1, 2)
        assertThat(entries[2]!!.status).isEqualTo(ListStatus.PLANNING)
        assertThat(db.libraryDao().get(1)!!.everSynced).isTrue()
        assertThat(db.libraryDao().get(1)!!.remoteId).isEqualTo(100)
        assertThat(db.syncDao().pending()).isEmpty()
        // The pulled anime is cached, so it shows in the library offline.
        assertThat(entries.size).isEqualTo(2)
        assertThat(library.library.first().first { it.entry.anilistId == 2 }.anime?.title?.romaji).isEqualTo("Anime 2")
    }

    @Test
    fun `changes made at the same time don't undo each other`() = runBlocking<Unit> {
        library.setStatus(show, ListStatus.CURRENT)
        repeat(50) { i ->
            val progress = 1 + i % 11
            val score = 1.0 + i % 9
            coroutineScope {
                launch(Dispatchers.IO) { library.setProgress(show, progress) }
                launch(Dispatchers.IO) { library.setScore(show, score) }
            }
            val entry = library.entry(show.id).first()!!
            assertThat(entry.progress to entry.score).isEqualTo(progress to score)
        }
    }

    @Test
    fun `a score is sent out of 100, and clearing it sends 0`() = runBlocking {
        login()
        library.setStatus(show, ListStatus.COMPLETED)
        library.setScore(show, 8.0)
        assertThat(library.entry(show.id).first()?.rating).isEqualTo(8.0)
        sync.sync()
        assertThat(sentScores.last()).isEqualTo(80)
        library.setScore(show, null)
        assertThat(library.entry(show.id).first()?.rating).isNull()
        sync.sync()
        assertThat(sentScores.last()).isEqualTo(0)
        // Not in the library: nothing to rate.
        library.setScore(Anime(99, AnimeTitle("Other")), 5.0)
        assertThat(library.entry(99).first()).isNull()
    }

    @Test
    fun `a score cleared before AniList has the entry is none, not a 0 that a later login would push`() = runBlocking {
        library.setStatus(show, ListStatus.COMPLETED)
        library.setScore(show, 8.0)
        library.setScore(show, null)
        assertThat(db.libraryDao().get(show.id)!!.score).isNull()
    }

    @Test
    fun `remote edits win for synced entries and removals propagate`() = runBlocking {
        login()
        db.libraryDao().upsert(LibraryEntryEntity(1, "CURRENT", 2, null, 1, remoteId = 100, everSynced = true))
        db.libraryDao().upsert(LibraryEntryEntity(3, "CURRENT", 1, null, 1, remoteId = 101, everSynced = true))
        remote[1] = Triple(100, "CURRENT", 5) // watched more on another device; 3 was removed on the website
        sync.sync()
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(5)
        assertThat(db.libraryDao().get(3)).isNull()

        library.remove(1)
        sync.sync()
        assertThat(remote).isEmpty()
    }

    @Test
    fun `logging in as another account merges the library instead of deleting it`() = runBlocking {
        login()
        db.libraryDao().upsert(LibraryEntryEntity(1, "CURRENT", 2, null, 1, remoteId = 100, everSynced = true))
        viewerId = 8 // another AniList account, with an empty list
        accountRepo.loginWithToken("b".repeat(40))
        sync.sync()
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(2)
        assertThat(remote[1]?.third).isEqualTo(2) // pushed to the new account
    }

    @Test
    fun `never synced local entries merge by larger progress on first login`() = runBlocking {
        db.libraryDao().upsert(LibraryEntryEntity(1, "CURRENT", 1, null, 1))
        remote[1] = Triple(100, "CURRENT", 4)
        login()
        sync.sync()
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(4)
        assertThat(remote[1]!!.third).isEqualTo(4)
    }

    @Test
    fun `a login from outside is taken once, and only after one was started for the browser`() = runBlocking<Unit> {
        val redirect = "nagare://anilist-auth#access_token=someone&expires_in=1000"
        // The in-app page catches its own redirect: opening it doesn't let one in from outside.
        assertThat(accountRepo.loginUrl()).contains("client_id=1234")
        assertThat(accountRepo.loginUrl()).isNotEqualTo(accountRepo.loginUrl()) // a state of its own each time
        assertThrows(IOException::class.java) { runBlocking { accountRepo.completeExternalLogin(redirect) } }
        assertThat(accounts.account.first()).isNull()

        assertThat(accountRepo.browserLoginUrl()).contains("client_id=1234")
        assertThat(accountRepo.completeExternalLogin(redirect).name).isEqualTo("u7")
        assertThrows(IOException::class.java) { runBlocking { accountRepo.completeExternalLogin(redirect) } }
    }

    @Test
    fun `rejected token asks for a new login`() = runBlocking {
        login()
        library.mark(show, mapOf(1 to true))
        failAuth = true
        assertThrows(AniListAuthException::class.java) { runBlocking { sync.sync() } }
        assertThat(accounts.account.first()!!.needsReauth).isTrue()
        assertThat(sync.sync()).isEqualTo(SyncOutcome.NotLoggedIn)
        assertThat(db.syncDao().pending()).hasSize(1) // kept for after the new login
    }

    @Test
    fun `activity resumes unfinished episodes and offers the next one with how far behind`() = runBlocking {
        library.savePlayback(show, 3, positionMs = 600_000, durationMs = 1_440_000, streamKey = null)
        val other = Anime(2, AnimeTitle("Other"), episodes = 12)
        library.savePlayback(other, 5, positionMs = 1_430_000, durationMs = 1_440_000, streamKey = null)
        val feed = activity.feed.first()
        val items = feed.unfinished.associateBy { it.anime.id }
        assertThat(items[1]!!.nextEpisode).isEqualTo(3)
        assertThat(items[1]!!.progress!!.positionMs).isEqualTo(600_000)
        assertThat(items[2]!!.nextEpisode).isEqualTo(6)
        assertThat(items[2]!!.progress).isNull()
        assertThat(items[2]!!.behind).isEqualTo(7)
        assertThat(db.libraryDao().get(2)!!.progress).isEqualTo(5)
        // Finishing episode 5 shows up in the history.
        assertThat(feed.timeline.single().events.map { it.anime.id }).contains(2)
    }

    @Test
    fun `a public list imports without logging in, and merges by progress`() = runBlocking {
        db.libraryDao().upsert(LibraryEntryEntity(1, "CURRENT", 6, null, 1))
        remote[1] = Triple(100, "CURRENT", 3) // behind the local entry: kept local
        remote[2] = Triple(101, "COMPLETED", 12)
        val result = sync.importFrom("someone", ListImport.Mode.MERGE)
        assertThat(result.added).isEqualTo(1)
        assertThat(result.updated).isEqualTo(0)
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(6)
        assertThat(db.libraryDao().get(2)!!.status).isEqualTo("COMPLETED")
        // Not logged in: nothing is queued, and the entries aren't tied to that user's list ids.
        assertThat(db.syncDao().pending()).isEmpty()
        assertThat(db.libraryDao().get(2)!!.remoteId).isNull()
        assertThat(db.libraryDao().get(2)!!.everSynced).isFalse()
        assertThat(accounts.syncStatus.first().lastSuccessAt).isGreaterThan(0)
    }

    @Test
    fun `a followed list is imported by the regular sync while logged out`() = runBlocking {
        accounts.setFollowedUser("someone")
        remote[2] = Triple(101, "CURRENT", 4)
        val outcome = sync.sync() as SyncOutcome.Imported
        assertThat(outcome.result.added).isEqualTo(1)
        assertThat(db.libraryDao().get(2)!!.progress).isEqualTo(4)
    }

    @Test
    fun `downloading with replace makes the library a copy of AniList`() = runBlocking {
        login()
        library.mark(show, mapOf(3 to true)) // an unsynced local edit, dropped by replace
        db.libraryDao().upsert(LibraryEntryEntity(9, "PLANNING", 0, null, 1)) // not on AniList
        remote[1] = Triple(100, "CURRENT", 1)
        remote[2] = Triple(101, "PAUSED", 2)
        val result = sync.downloadFromAniList(ListImport.Mode.REPLACE)
        assertThat(result.removed).isEqualTo(1)
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(1)
        assertThat(db.libraryDao().get(9)).isNull()
        assertThat(db.libraryDao().get(2)!!.everSynced).isTrue()
        assertThat(db.syncDao().pending()).isEmpty()
        assertThat(remote[1]!!.third).isEqualTo(1) // nothing was pushed
    }

    @Test
    fun `a failed sync is recorded with a readable reason`() = runBlocking {
        login()
        failAuth = true
        runCatching { sync.sync() }
        assertThat(accounts.syncStatus.first().lastError).contains("Log in again")
    }

    @Test
    fun `an edit made before logging in doesn't roll back what AniList has further along`() = runBlocking {
        remote[1] = Triple(100, "COMPLETED", 12)
        // Logged out: rewatching episode 1 makes a local CURRENT 1, queued for AniList.
        library.savePlayback(show, 1, positionMs = 1_400_000, durationMs = 1_440_000, streamKey = null)
        login()
        sync.sync()
        assertThat(remote[1]).isEqualTo(Triple(100L, "COMPLETED", 12))
        assertThat(db.libraryDao().get(1)!!.status).isEqualTo("COMPLETED")
        assertThat(db.syncDao().pending()).isEmpty()
    }

    @Test
    fun `marks saved together are one change, with every episode in the history`() = runBlocking<Unit> {
        library.mark(show, (1..12).associateWith { true })
        assertThat(syncRequests).isEqualTo(1)
        val done = db.libraryDao().get(1)!!
        assertThat(done.status to done.progress).isEqualTo("COMPLETED" to 12)
        assertThat(library.episodeProgress(1).first().filterValues { it.watched }.keys).containsExactlyElementsIn(1..12)
        val events = db.watchEventDao().observeRecent(100).first().map { it.event.type to it.event.episode }
        assertThat(events).isEqualTo(listOf("SEASON_FINISHED" to 12) + (12 downTo 1).map { "MARKED_WATCHED" to it })

        library.mark(show, mapOf(12 to false, 11 to false), sync = false)
        assertThat(syncRequests).isEqualTo(1)
        val back = db.libraryDao().get(1)!!
        assertThat(back.status to back.progress).isEqualTo("CURRENT" to 10)
        assertThat(library.episodeProgress(1).first().filterValues { it.watched }.keys).containsExactlyElementsIn(1..10)
    }

    @Test
    fun `a change AniList refuses doesn't hold up the rest`() = runBlocking {
        login()
        library.setProgress(show, 2)
        library.setProgress(Anime(3, AnimeTitle("Three"), episodes = 12), 4)
        refuse = 1
        val outcome = sync.sync() as SyncOutcome.Done
        assertThat(outcome.pushed).isEqualTo(1)
        assertThat(remote[3]!!.third).isEqualTo(4)
        val left = db.syncDao().pending().single()
        assertThat(left.anilistId).isEqualTo(1)
        assertThat(left.attempts).isEqualTo(1)
        // Refused every time: given up on after a few syncs, not retried forever, also by later pulls.
        repeat(4) { sync.sync() }
        assertThat(sync.pendingCount.first()).isEqualTo(0)
        val requests = server.requestCount
        repeat(2) { sync.sync() }
        assertThat(server.requestCount - requests).isEqualTo(2) // only the pulls; the refused save isn't sent again
        assertThat(sync.pendingCount.first()).isEqualTo(0)
        // Edited again: the new change is pushed.
        refuse = null
        library.setProgress(show, 3)
        sync.sync()
        assertThat(remote[1]!!.third).isEqualTo(3)
    }

    @Test
    fun `an entry whose change AniList refused still follows AniList`() = runBlocking {
        login()
        library.setProgress(show, 2)
        sync.sync()
        refuse = 1
        library.setProgress(show, 5)
        repeat(5) { sync.sync() }
        assertThat(sync.pendingCount.first()).isEqualTo(0)
        // Fixed on the website: the next sync brings it over.
        remote[1] = Triple(remote[1]!!.first, "COMPLETED", 12)
        sync.sync()
        val entry = db.libraryDao().get(1)!!
        assertThat(entry.status).isEqualTo("COMPLETED")
        assertThat(entry.progress).isEqualTo(12)
        assertThat(db.syncDao().pending()).isEmpty()
    }

    @Test
    fun `a change kept local stays that way through syncs, until one that isn't`() = runBlocking {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.setProgress(show, 5, sync = false)
        assertThat(sync.pendingCount.first()).isEqualTo(0) // nothing is waiting for AniList
        repeat(2) { sync.sync() }
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(5)
        assertThat(remote[1]!!.third).isEqualTo(2)
        // The next change that syncs carries the entry as it is.
        library.setProgress(show, 6)
        sync.sync()
        assertThat(remote[1]!!.third).isEqualTo(6)
        assertThat(db.syncDao().pending()).isEmpty()
    }

    @Test
    fun `a change waiting for AniList is still sent after one kept local`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.setProgress(show, 4)
        library.setProgress(show, 6, sync = false)
        library.setProgress(show, 7, sync = false)
        assertThat(sync.pendingCount.first()).isEqualTo(1)
        repeat(2) { sync.sync() }
        assertThat(remote[1]!!.third).isEqualTo(4)
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(7)
        assertThat(sync.pendingCount.first()).isEqualTo(0)
        // The next change that syncs carries the entry as it is.
        library.setProgress(show, 8)
        sync.sync()
        assertThat(remote[1]!!.third).isEqualTo(8)
        assertThat(db.syncDao().pending()).isEmpty()
    }

    @Test
    fun `a change waiting for AniList is still sent after the show is removed only here`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.setProgress(show, 4)
        library.remove(1, sync = false)
        repeat(2) { sync.sync() }
        assertThat(remote[1]!!.third).isEqualTo(4)
        assertThat(db.libraryDao().get(1)).isNull()
    }

    @Test
    fun `a removal waiting for AniList is still sent after the show is added only here`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.remove(1)
        library.setStatus(show, ListStatus.PLANNING, sync = false)
        repeat(2) { sync.sync() }
        assertThat(remote).isEmpty()
        assertThat(db.libraryDao().get(1)!!.status).isEqualTo("PLANNING")
        assertThat(sync.pendingCount.first()).isEqualTo(0)
    }

    @Test
    fun `a show removed, added and removed again before a sync is gone from AniList`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.remove(1)
        library.setStatus(show, ListStatus.PLANNING)
        library.remove(1)
        sync.sync()
        assertThat(remote).isEmpty()
        assertThat(db.libraryDao().get(1)).isNull()
    }

    @Test
    fun `a show removed, imported and removed again before a sync is gone from AniList`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.remove(1)
        sync.importFrom("someone", ListImport.Mode.MERGE)
        assertThat(db.libraryDao().get(1)).isNotNull()
        library.remove(1)
        sync.sync()
        assertThat(remote).isEmpty()
        assertThat(db.libraryDao().get(1)).isNull()
    }

    @Test
    fun `a change from before logging in, with one kept local after it, doesn't roll AniList back`() = runBlocking<Unit> {
        val other = Anime(3, AnimeTitle("Three"), episodes = 12)
        for (anime in listOf(show, other)) {
            library.setProgress(anime, 4)
            library.setProgress(anime, 6, sync = false)
        }
        remote[1] = Triple(100, "CURRENT", 9) // further along
        remote[3] = Triple(101, "CURRENT", 1) // behind
        login()
        repeat(2) { sync.sync() }
        assertThat(remote[1]!!.third).isEqualTo(9)
        assertThat(remote[3]!!.third).isEqualTo(4)
        assertThat(db.libraryDao().getAll().map { it.progress }).containsExactly(6, 6)
        assertThat(sync.pendingCount.first()).isEqualTo(0)
    }

    @Test
    fun `a waiting change AniList refuses is given up on, and the show stays local`() = runBlocking<Unit> {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.setProgress(show, 4)
        library.setProgress(show, 6, sync = false)
        refuse = 1
        repeat(6) { sync.sync() }
        assertThat(sync.pendingCount.first()).isEqualTo(0)
        assertThat(remote[1]!!.third).isEqualTo(2)
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(6)
    }

    @Test
    fun `shows added or removed only here aren't sent, brought back or deleted`() = runBlocking<Unit> {
        login()
        remote[2] = Triple(50, "CURRENT", 3)
        sync.sync()
        library.setStatus(show, ListStatus.PLANNING, sync = false)
        library.remove(2, sync = false)
        repeat(2) { sync.sync() }
        assertThat(db.libraryDao().get(1)!!.status).isEqualTo("PLANNING")
        assertThat(db.libraryDao().get(2)).isNull()
        assertThat(remote.keys).containsExactly(2)
        // Gone from AniList as well: nothing left to remember.
        remote.clear()
        sync.sync()
        assertThat(db.syncDao().pending().map { it.anilistId }).containsExactly(1)
    }

    @Test
    fun `a show kept local follows AniList again once both match`() = runBlocking {
        login()
        library.setProgress(show, 2)
        sync.sync()
        library.setProgress(show, 5, sync = false)
        remote[1] = Triple(remote[1]!!.first, "CURRENT", 5)
        sync.sync()
        assertThat(db.syncDao().pending()).isEmpty()
        remote[1] = Triple(remote[1]!!.first, "CURRENT", 7)
        sync.sync()
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(7)
    }

    @Test
    fun `rewatching a completed show starts over, and moves on with each episode`() = runBlocking {
        library.setStatus(show, ListStatus.COMPLETED)
        library.setStatus(show, ListStatus.REPEATING)
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(0)
        library.savePlayback(show, 1, positionMs = 1_400_000, durationMs = 1_440_000, streamKey = null)
        val entry = db.libraryDao().get(1)!!
        assertThat(entry.status).isEqualTo("REPEATING")
        assertThat(entry.progress).isEqualTo(1)
    }

    @Test
    fun `an outage doesn't count toward giving up on a change`() = runBlocking {
        login()
        library.setProgress(show, 2)
        savesDown = true
        repeat(4) { runCatching { sync.sync() } }
        assertThat(db.syncDao().pending().single().attempts).isEqualTo(0)
        savesDown = false
        refuse = 1
        sync.sync()
        val left = db.syncDao().pending().single()
        assertThat(left.attempts).isEqualTo(1)
        assertThat(sync.pendingCount.first()).isEqualTo(1) // not given up on after one refusal
    }

    @Test
    fun `a playback save older than the last one is dropped`() = runBlocking {
        library.savePlayback(show, 1, positionMs = 600_000, durationMs = 1_440_000, streamKey = null, at = 2_000)
        library.savePlayback(show, 1, positionMs = 300_000, durationMs = 1_440_000, streamKey = null, at = 1_000)
        assertThat(library.progressFor(1, 1)!!.positionMs).isEqualTo(600_000)
    }

    @Test
    fun `downloading needs a login and leaves the library alone without one`() = runBlocking {
        login()
        accounts.markNeedsReauth()
        accounts.setFollowedUser("someone")
        remote[2] = Triple(101, "CURRENT", 4)
        assertThrows(AniListAuthException::class.java) { runBlocking { sync.downloadFromAniList(ListImport.Mode.MERGE) } }
        assertThat(db.libraryDao().get(2)).isNull() // the followed list wasn't imported
    }

    @Test
    fun `an expired login asks to log in again instead of quietly not syncing`() = runBlocking {
        accounts.save("token", System.currentTimeMillis() - 1_000, 7, "me", null)
        assertThrows(AniListAuthException::class.java) { runBlocking { sync.sync() } }
        assertThat(accounts.account.first()!!.needsReauth).isTrue()
    }

    @Test
    fun `logging out keeps the library, as never synced`() = runBlocking {
        login()
        library.mark(show, mapOf(1 to true))
        sync.sync()
        sync.logout()
        assertThat(accounts.account.first()).isNull()
        val entry = db.libraryDao().get(1)!!
        assertThat(entry.everSynced).isFalse()
        assertThat(entry.remoteId).isNull()
        assertThat(db.syncDao().pending()).isEmpty()
    }

    /** [count] shows on both sides, as after a sync. */
    private suspend fun synced(count: Int) = (1..count).forEach {
        db.libraryDao().upsert(LibraryEntryEntity(it, "CURRENT", 2, null, 1, remoteId = 100L + it, everSynced = true))
        remote[it] = Triple(100L + it, "CURRENT", 2)
    }

    private suspend fun libraryIds() = db.libraryDao().getAll().map { it.anilistId }

    @Test
    fun `an answer with parts missing removes nothing`() = runBlocking<Unit> {
        login()
        synced(4)
        val first = entryJson(1)
        for (answer in listOf(
            """{"data":{"MediaListCollection":{"lists":[{"entries":[$first]},{"entries":null}]}}}""",
            """{"data":{"MediaListCollection":{"lists":[{"entries":[$first]},null]}}}""",
            """{"data":{"MediaListCollection":{"lists":[{"entries":[$first,null]}]}}}""",
            """{"errors":[{"message":"Internal Server Error","status":500}],"data":{"MediaListCollection":{"lists":[{"entries":[$first]}]}}}""",
        )) {
            listAnswer = answer
            runCatching { sync.sync() }
            assertWithMessage(answer).that(libraryIds()).containsExactly(1, 2, 3, 4)
            runCatching { sync.downloadFromAniList(ListImport.Mode.REPLACE) }
            assertWithMessage(answer).that(libraryIds()).containsExactly(1, 2, 3, 4)
        }
    }

    @Test
    fun `a show AniList sends in a form Nagare can't read stays in the library`() = runBlocking<Unit> {
        login()
        synced(4)
        val unread = """{"id":102,"mediaId":2,"status":"CURRENT","progress":2,"media":null}"""
        val unknownStatus = """{"id":103,"mediaId":3,"status":"SOMEDAY","progress":2,"media":${media(3)}}"""
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${entryJson(1)},$unread,$unknownStatus]}]}}}"""
        sync.sync()
        assertThat(libraryIds()).containsExactly(1, 2, 3) // 4 is gone from AniList
        sync.downloadFromAniList(ListImport.Mode.REPLACE)
        assertThat(libraryIds()).containsExactly(1, 2, 3)
    }

    @Test
    fun `a list that lost most of its shows at once doesn't empty the library`() = runBlocking<Unit> {
        login()
        synced(30)
        listAnswer = """{"data":{"MediaListCollection":{"lists":[]}}}"""
        sync.sync()
        assertThat(libraryIds()).hasSize(30)
        assertThat(accounts.syncStatus.first().notice).contains("30 shows")
        assertThat(accounts.syncStatus.first().lastError).isNull()
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${(1..15).joinToString(",") { entryJson(it) }}]}]}}}"""
        sync.sync()
        assertThat(libraryIds()).hasSize(30)
        // Nor after an answer that says nothing about them, or once most of them are back there.
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${entryJson(1)}]},null]}}}"""
        sync.sync()
        assertThat(accounts.syncStatus.first().notice).isNotNull()
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${(1..28).joinToString(",") { entryJson(it) }}]}]}}}"""
        sync.sync()
        assertThat(libraryIds()).hasSize(30)
        assertThat(accounts.syncStatus.first().notice).contains("2 shows")
        // Asked for by hand, it does.
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${(1..15).joinToString(",") { entryJson(it) }}]}]}}}"""
        sync.downloadFromAniList(ListImport.Mode.REPLACE)
        assertThat(libraryIds()).hasSize(15)
        assertThat(accounts.syncStatus.first().notice).isNull()
        // A few at a time are removals made on the website.
        listAnswer = """{"data":{"MediaListCollection":{"lists":[{"entries":[${(1..12).joinToString(",") { entryJson(it) }}]}]}}}"""
        sync.sync()
        assertThat(libraryIds()).hasSize(12)
        assertThat(accounts.syncStatus.first().notice).isNull()
    }

    @Test
    fun `shows a sync kept stay after another list is imported`() = runBlocking<Unit> {
        login()
        synced(30)
        (16..30).forEach { remote.remove(it) }
        sync.sync()
        // Most are back on AniList; the two still missing wait for the user, though two alone wouldn't look like a loss.
        (16..28).forEach { remote[it] = Triple(100L + it, "CURRENT", 2) }
        sync.sync()
        assertThat(accounts.syncStatus.first().notice).contains("2 shows")
        remote[31] = Triple(131, "CURRENT", 2)
        sync.importFrom("someone", ListImport.Mode.MERGE)
        sync.sync()
        assertThat(libraryIds()).containsExactlyElementsIn(1..31)
        assertThat(accounts.syncStatus.first().notice).contains("2 shows")
    }

    @Test
    fun `nothing is replaced without a copy of the library`() = runBlocking<Unit> {
        login()
        synced(2)
        remote.remove(2)
        var copied = emptyList<Int>()
        safetyCopy = { throw IOException("No space left on device") }
        for (replace in listOf<suspend () -> Unit>({ sync.downloadFromAniList(ListImport.Mode.REPLACE) }, { sync.importFrom("Someone", ListImport.Mode.REPLACE) })) {
            assertThat(runCatching { replace() }.exceptionOrNull()).hasMessageThat().contains("nothing was replaced (No space left on device)")
            assertThat(libraryIds()).containsExactly(1, 2)
        }
        safetyCopy = { copied = libraryIds() }
        sync.downloadFromAniList(ListImport.Mode.REPLACE)
        assertThat(copied).containsExactly(1, 2)
        assertThat(libraryIds()).containsExactly(1)
    }

    @Test
    fun `logging in without knowing the last account merges a library that was synced`() = runBlocking<Unit> {
        // As after Android moved Nagare to a new phone: the library came along, the login didn't.
        synced(2)
        remote.clear()
        remote[1] = Triple(500, "COMPLETED", 12)
        db.syncDao().upsert(PendingSyncEntity(1, PendingSyncEntity.SAVE, 1)) // sent long ago, from the old phone
        accountRepo.loginWithToken("b".repeat(40))
        sync.sync()
        assertThat(libraryIds()).containsExactly(1, 2)
        assertThat(remote[1]).isEqualTo(Triple(500L, "COMPLETED", 12))
        assertThat(db.libraryDao().get(1)!!.progress).isEqualTo(12)
        assertThat(remote[2]?.third).isEqualTo(2)
    }

    @Test
    fun `a position saved while the clock was wrong doesn't block later ones`() = runBlocking<Unit> {
        val nextYear = System.currentTimeMillis() + 365L * 24 * 3_600_000
        library.savePlayback(show, 1, positionMs = 600_000, durationMs = 1_440_000, streamKey = null, at = nextYear)
        library.savePlayback(show, 1, positionMs = 900_000, durationMs = 1_440_000, streamKey = null)
        assertThat(library.progressFor(1, 1)!!.positionMs).isEqualTo(900_000)
    }
}
