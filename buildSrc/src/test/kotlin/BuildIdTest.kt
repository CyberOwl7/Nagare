import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildIdTest {
    private val dir: File = Files.createTempDirectory("build-id").toFile()

    private fun git(vararg args: String) {
        val p = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@t", *args)).directory(dir)
            .redirectErrorStream(true).start()
        p.inputStream.readBytes()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")} failed" }
    }

    private fun commitFile(): String {
        git("init", "-q")
        File(dir, "a.txt").writeText("one\n")
        git("add", "a.txt")
        git("commit", "-q", "-m", "init")
        return ProcessBuilder("git", "rev-parse", "--short", "HEAD").directory(dir).start()
            .inputStream.readBytes().toString(Charsets.UTF_8).trim()
    }

    @Test fun `clean tree gives the short sha`() {
        val sha = commitFile()
        assertEquals(sha, BuildId.compute(dir, override = null))
    }

    @Test fun `dirty suffix follows the diff and untracked files`() {
        val sha = commitFile()
        File(dir, "a.txt").writeText("two\n")
        val first = BuildId.compute(dir, override = null)
        assertTrue(first, first.matches(Regex("${Regex.escape(sha)}-dirty\\.[0-9a-f]{8}")))
        assertEquals(first, BuildId.compute(dir, override = null))
        File(dir, "a.txt").writeText("three\n")
        val second = BuildId.compute(dir, override = null)
        assertNotEquals(first, second)
        File(dir, "new.txt").writeText("x")
        assertNotEquals(second, BuildId.compute(dir, override = null))
    }

    @Test fun `editing an untracked file changes the ID`() {
        commitFile()
        val file = File(dir, "new.txt")
        file.writeText("first")
        val first = BuildId.compute(dir, override = null)
        file.writeText("second")
        assertNotEquals(first, BuildId.compute(dir, override = null))
    }

    @Test fun `env override wins and warns when it differs from git`() {
        val sha = commitFile()
        val warnings = mutableListOf<String>()
        assertEquals("ci-42", BuildId.compute(dir, override = "ci-42") { warnings += it })
        assertEquals(1, warnings.size)
        assertEquals(sha, BuildId.compute(dir, override = sha) { warnings += it })
        assertEquals(1, warnings.size)
    }

    @Test fun `no commit gives nogit with a warning`() {
        val warnings = mutableListOf<String>()
        assertEquals("nogit", BuildId.compute(dir, override = "") { warnings += it })
        assertEquals(1, warnings.size)
    }
}
