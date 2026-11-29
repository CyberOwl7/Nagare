package io.github.cyberowl7.nagare.debug

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileSinkTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `lines reach the file with time, thread and tag, and a full file is set aside`() {
        val dir = tmp.newFolder()
        val sink = FileSink(dir, maxBytes = 200)
        repeat(10) { sink.write("torrent", "line $it") }
        sink.flush()

        val all = listOf(FileSink.OLD, FileSink.CURRENT).map { File(dir, it) }.filter(File::isFile).joinToString("") { it.readText() }
        assertThat(all).containsMatch("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} \[[^\]]+] torrent: line 9""")
        assertThat(File(dir, FileSink.OLD).isFile).isTrue()

        sink.write("app", "after")
        sink.truncate()
        assertThat(File(dir, FileSink.CURRENT).length()).isEqualTo(0)
        sink.close()
    }
}
