package io.github.cyberowl7.nagare.core.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.backup.BackupException
import io.github.cyberowl7.nagare.core.data.backup.SourceList
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.sources.StremioAddonClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Taking the stream sources to another install: [SourceList] and [AddonRepository]'s export and import. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databases = mutableListOf<NagareDatabase>()
    private val down = mutableSetOf<String>()

    /** Every host is an addon named after itself, unless it's [down]. */
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val host = chain.request().url.host
        if (host in down) throw IOException("$host is down")
        val manifest = """{"id":"$host","name":"New $host","version":"2","types":["series"],"resources":["stream"],"idPrefixes":["kitsu:"]}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(manifest.toResponseBody()).build()
    }.build()

    private fun install(): AddonRepository {
        val db = Room.inMemoryDatabaseBuilder(context, NagareDatabase::class.java).allowMainThreadQueries().build().also { databases += it }
        return AddonRepository(db.addonDao(), StremioAddonClient(http))
    }

    @After fun close() = databases.forEach { it.close() }

    private suspend fun AddonRepository.move(list: String) = import(SourceList.read(list.encodeToByteArray()))

    @Test
    fun `sources come back on another install in their order, with their switches`() = runBlocking<Unit> {
        val old = install()
        listOf("https://a.test/key=1", "https://b.test", "https://c.test").forEach { old.add(it) }
        old.setEnabled(old.enabledAddons()[1], false)
        val file = old.export()

        val new = install()
        val result = new.move(file)
        assertThat(result.added.map { it.transportUrl }).containsExactly("https://a.test/key=1", "https://b.test", "https://c.test").inOrder()
        assertThat(new.enabledAddons().map { it.transportUrl }).containsExactly("https://a.test/key=1", "https://c.test").inOrder()
        assertThat(new.export()).isEqualTo(file)
        // Again: nothing twice, and what's switched here stays.
        assertThat(new.move(file)).isEqualTo(SourceImport(emptyList(), emptyList(), alreadyThere = 3, invalid = 0))
        assertThat(new.enabledAddons()).hasSize(2)
    }

    @Test
    fun `a source that's down is still added, as the list describes it`() = runBlocking<Unit> {
        val file = install().also { it.add("https://a.test") }.export()
        down += "a.test"
        val new = install()
        assertThat(new.move(file).silent.map { it.name }).containsExactly("New a.test")
        assertThat(new.hasStreamSource()).isTrue()
    }

    @Test
    fun `a link that isn't one is left out, and only the link is needed`() = runBlocking<Unit> {
        val new = install()
        val result = new.move("""{"app":"nagare","kind":"sources","sources":[{"url":"https://bad host/"},{"url":"a.test"},{"url":"https://a.test/manifest.json"}]}""")
        assertThat(result.invalid).isEqualTo(1)
        assertThat(new.enabledAddons().map { it.name }).containsExactly("New a.test")
    }

    @Test
    fun `other files are refused with the reason`() {
        fun reason(text: String) = assertThrows(BackupException::class.java) { SourceList.read(text.encodeToByteArray()) }.message
        assertThat(reason("PK\u0003\u0004…")).contains("full backup")
        assertThat(reason("""{"id":"an.addon","name":"A manifest"}""")).contains("isn't a source list")
        assertThat(reason("[1]")).contains("isn't a source list")
        assertThat(reason("""{"app":"nagare","kind":"sources","format":2,"sources":[{"url":"https://a.test"}]}""")).contains("newer")
        assertThat(reason("""{"app":"nagare","kind":"sources"}""")).contains("empty")
    }

    @Test
    fun `an addon's setup page isn't taken for its link`() {
        val e = assertThrows(IOException::class.java) { runBlocking { install().add("https://a.test/configure") } }
        assertThat(e).hasMessageThat().contains("setup page")
    }
}
