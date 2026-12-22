package com.fajarnuha.skil.data

import com.fajarnuha.skil.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.*

private const val TIMEOUT_SECONDS = 120L

internal class ToolOutput(val exitCode: Int, val text: String)

/** Runs a command until it ends, times out or the coroutine is cancelled. Null when it isn't installed. */
internal suspend fun runTool(command: List<String>, environment: Map<String, String> = emptyMap()): ToolOutput? = runInterruptible(Dispatchers.IO) {
    val output = createTempFile("skil-tool", ".log")
    try {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile())
                .redirectInput(ProcessBuilder.Redirect.from(java.io.File("/dev/null"))).apply { environment().putAll(environment) }.start()
        } catch (_: IOException) {
            return@runInterruptible null
        }
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw SkillException("${Path(command.first()).name} took too long to answer.")
            ToolOutput(process.exitValue(), output.readText().trim())
        } finally {
            process.destroyForcibly()
        }
    } finally {
        output.deleteIfExists()
    }
}

internal suspend fun git(vararg args: String): String {
    val result = runTool(
        listOf("git", "-c", "core.autocrlf=false") + args,
        // Fail instead of waiting for a password nobody can type.
        mapOf("GIT_TERMINAL_PROMPT" to "0", "GIT_SSH_COMMAND" to "ssh -oBatchMode=yes"),
    ) ?: throw SkillException("Git isn't installed, so repositories can't be downloaded.")
    if (result.exitCode != 0) {
        // GitHub asks for a login instead of saying that a repository doesn't exist.
        if ("could not read Username" in result.text) throw SkillException("That repository doesn't exist, or it's private.")
        throw SkillException("Git couldn't download this. ${result.text.lines().last()}")
    }
    return result.text
}

/** The `android` command, which installs Google's official skills for every agent it finds. */
fun interface AndroidCli {
    /** Output of `android skills <args>`. Throws a [SkillException] when it fails or isn't installed. */
    suspend fun skills(vararg args: String): String

    companion object {
        fun installed(home: Path) = AndroidCli { args ->
            // Apps started from Finder don't get the shell's PATH.
            val folders = System.getenv("PATH").orEmpty().split(':').filter { it.isNotEmpty() }.map(::Path) +
                listOf(home / ".local/bin", Path("/opt/homebrew/bin"), Path("/usr/local/bin"))
            val binary = folders.map { it / "android" }.firstOrNull { Files.isExecutable(it) }
            val result = binary?.let { runTool(listOf(it.toString(), "skills") + args) } ?: throw SkillException("The android command isn't installed.")
            if (result.exitCode != 0) {
                val error = result.text.lines().lastOrNull { it.startsWith("error:") } ?: result.text.lines().last()
                throw SkillException("Android CLI: ${error.removePrefix("error:").trim()}")
            }
            result.text
        }
    }
}

/** The official skills the android CLI last downloaded, in `~/.android/cli/skills`. */
internal class AndroidCatalog(private val root: Path) {
    /** Skill folders by name. They sit at different depths, grouped by topic. */
    fun index(): Map<String, Path> {
        val found = mutableMapOf<String, Path>()
        fun search(dir: Path, depth: Int) {
            if ((dir / SKILL_FILE).isRegularFile()) found[dir.name] = dir
            else if (depth < 5) dir.listDirectoryEntries().filter { it.isDirectory() && !it.name.startsWith(".") }.forEach { search(it, depth + 1) }
        }
        if (root.isDirectory()) search(root, 0)
        return found
    }

    /** Null when [installed] only shares its name with an official skill. */
    fun compare(installed: Path, official: Path, author: String?): AndroidState? {
        val files = walkFiles(official).map { it.relativeTo(official).invariantSeparatorsPathString }
        val current = files.all { (installed / it).isRegularFile() && Files.mismatch(installed / it, official / it) == -1L }
        if (!current && author?.contains("Google") != true) return null
        // The CLI writes all files at once, so a later one was edited. Leftovers of older versions aren't in the list.
        val written = files.map { installed / it }.filter { it.isRegularFile() }.map { it.getLastModifiedTime().toMillis() }
        return AndroidState(
            current = current,
            edited = !current && written.isNotEmpty() && written.max() - written.min() > 60_000,
            extraFiles = walkFiles(installed).map { it.relativeTo(installed).invariantSeparatorsPathString } - files.toSet(),
            latestVersion = parseFrontmatter((official / SKILL_FILE).readText()).let { it.version ?: it.lastUpdated },
        )
    }
}
