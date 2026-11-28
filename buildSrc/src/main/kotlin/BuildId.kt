import java.io.File
import java.security.MessageDigest
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logging
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

/**
 * Build ID embedded in every build: the git short sha, plus `-dirty.<8 hex>` (sha1 of the uncommitted diff and the
 * paths and contents of untracked files) when the tree isn't clean. "nogit" without a commit; `<sha>-unverified`
 * when the tree state can't be read. Deterministic per source state, so a deployed build can be matched to its
 * commit. `NAGARE_BUILD_ID` overrides it (none of this repo's runners set it, so an override that differs from
 * git is warned about).
 */
object BuildId {
    const val ENV = "NAGARE_BUILD_ID"

    private val stderr: (String) -> Unit = { System.err.println(it) }

    fun compute(dir: File, override: String? = System.getenv(ENV), warn: (String) -> Unit = stderr): String {
        val forced = override?.trim()?.takeIf { it.isNotEmpty() }
        val fromGit = fromGit(dir, if (forced == null) warn else { _ -> })
        if (forced == null) return fromGit
        if (forced != fromGit) warn("Build ID: $ENV=$forced overrides the git-derived ID $fromGit")
        return forced
    }

    private fun fromGit(dir: File, warn: (String) -> Unit): String {
        val sha = git(dir, "rev-parse", "--short", "HEAD")?.toString(Charsets.UTF_8)?.trim()
        if (sha.isNullOrEmpty()) {
            warn("Build ID: no git commit found in $dir, using \"nogit\"")
            return "nogit"
        }
        val diff = git(dir, "diff", "HEAD", "--binary")
        val untracked = git(dir, "ls-files", "--others", "--exclude-standard", "-z")
        if (diff == null || untracked == null) {
            warn("Build ID: git diff or ls-files failed, using \"$sha-unverified\"")
            return "$sha-unverified"
        }
        val paths = untracked.toString(Charsets.UTF_8).split('\u0000').filter { it.isNotEmpty() }.sorted()
        if (diff.isEmpty() && paths.isEmpty()) return sha
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(diff)
        try {
            for (path in paths) {
                digest.update(0); digest.update(path.toByteArray(Charsets.UTF_8)); digest.update(0)
                val file = File(dir, path)
                if (file.isFile) digest.update(file.readBytes())
            }
        } catch (e: Exception) {
            warn("Build ID: couldn't read untracked files (${e.message}), using \"$sha-unverified\"")
            return "$sha-unverified"
        }
        return "$sha-dirty." + digest.digest().joinToString("") { "%02x".format(it) }.take(8)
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

    override fun obtain(): String {
        val logger = Logging.getLogger(BuildIdSource::class.java)
        return BuildId.compute(parameters.rootDir.get().asFile, parameters.override.orNull) { logger.warn(it) }
    }
}
