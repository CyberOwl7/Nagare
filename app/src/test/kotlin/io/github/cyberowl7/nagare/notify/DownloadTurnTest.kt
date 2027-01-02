package io.github.cyberowl7.nagare.notify

import android.annotation.SuppressLint
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.WorkManagerImpl
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.StreamRepository
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.Downloads
import io.github.cyberowl7.nagare.player.PlaybackRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** A download that finds as many running as may run at a time. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class DownloadTurnTest {
    @get:Rule val hilt = HiltAndroidRule(this)

    @Inject lateinit var engine: TorrentEngine
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var streams: StreamRepository
    @Inject lateinit var downloads: Downloads
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var taken = 0

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        hilt.inject()
        while (DownloadWorker.turns.tryAcquire()) taken++
    }

    @After
    fun tearDown() {
        repeat(taken) { DownloadWorker.turns.release() }
        appScope.cancel()
    }

    @Test
    fun `it is queued again with its stream and the failures it has had`() = runBlocking<Unit> {
        assertQueuedAgain()
    }

    /** As the episodes of one batch torrent do with each other. */
    @Test
    fun `one that finds its torrent busy is queued again with the failures it has had`() = runBlocking<Unit> {
        DownloadWorker.turns.release()
        taken--
        downloading(picked.infoHash!!)
        assertQueuedAgain()
    }

    private val picked = PlaybackRequest(7, 3, "Show · Episode 3", "key", infoHash = "a".repeat(40), fileIdx = 2)

    /** Has the engine believe it's fetching [hash]; doing so needs a session, which these tests have no library for. */
    @Suppress("UNCHECKED_CAST")
    private fun downloading(hash: String) {
        val owners = TorrentEngine::class.java.getDeclaredField("owners").apply { isAccessible = true }.get(engine) as MutableMap<String, Any>
        owners[hash] = Class.forName("${TorrentEngine::class.java.name}\$Download").getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }

    @SuppressLint("RestrictedApi") // what queued work carries isn't told otherwise
    private suspend fun assertQueuedAgain() {
        val failedTwiceBefore = DownloadWorker.manualWork(7, 3, "Show · Episode 3", wifiOnly = false, picked = picked, attempts = 2)
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context, failedTwiceBefore.workSpec.input, runAttemptCount = 1)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                    DownloadWorker(appContext, workerParameters, engine, settings, library, streams, downloads)
            })
            .build()
        assertThat(worker.doWork()).isEqualTo(ListenableWorker.Result.success())

        val queued = WorkManager.getInstance(context).getWorkInfosByTag(DownloadWorker.TAG_MANUAL).get().single()
        val input = WorkManagerImpl.getInstance(context).workDatabase.workSpecDao().getWorkSpec(queued.id.toString())!!.input
        assertThat(input.getInt("attempts", 0)).isEqualTo(3)
        assertThat(PlaybackRequest.decode(input.getString("request")!!)).isEqualTo(picked)
    }
}
