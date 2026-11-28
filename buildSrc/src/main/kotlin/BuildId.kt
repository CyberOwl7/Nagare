import java.io.File
import java.security.MessageDigest
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

/**
 * Build ID embedded in every build: the git short sha, plus `-dirty.<8 hex>` (sha1 of the uncommitted diff and the
 * untracked file list) when the tree isn't clean, or "nogit" without git. Deterministic per source state, so a
 * deployed build can be matched to its commit. `NAGARE_BUILD_ID` overrides it.
 */
object BuildId {
    const val ENV = "NAGARE_BUILD_ID"

    fun compute(dir: File, override: String? = System.getenv(ENV)): String {
        override?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val sha = git(dir, "rev-parse", "--short", "HEAD")?.toString(Charsets.UTF_8)?.trim()
        if (sha.isNullOrEmpty()) return "nogit"
        val diff = git(dir, "diff", "HEAD", "--binary") ?: ByteArray(0)
        val untracked = git(dir, "ls-files", "--others", "--exclude-standard") ?: ByteArray(0)
        if (diff.isEmpty() && untracked.isEmpty()) return sha
        val digest = MessageDigest.getInstance("SHA-1").run {
            update(diff); update(0); update(untracked); digest()
        }
        return "$sha-dirty." + digest.joinToString("") { "%02x".format(it) }.take(8)
    }

    private fun git(dir: File, vararg args: String): ByteArray? = try {
        val process = ProcessBuilder(listOf("git", *args)).directory(dir).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = process.inputStream.readBytes()
        if (process.waitFor() == 0) out else null
    } catch (e: Exception) {
        null
    }
}

/** Configuration-cache-safe source for [BuildId]: re-evaluated on every build. */
abstract class BuildIdSource : ValueSource<String, BuildIdSource.Params> {
    interface Params : ValueSourceParameters {
        val rootDir: DirectoryProperty
        val override: Property<String>
    }

    override fun obtain(): String = BuildId.compute(parameters.rootDir.get().asFile, parameters.override.orNull)
}
