package com.fajarnuha.skil.data

import com.fajarnuha.skil.model.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.JFileChooser
import kotlin.io.path.*

class FileSkillRepository(
    private val home: Path = Path(System.getProperty("user.home")),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val trash: (Path) -> Unit = ::moveToTrash,
    private val android: AndroidCli = AndroidCli.installed(home),
) : SkillRepository {
    private val agentsDir = home / ".agents/skills"
    private val claudeDir = home / ".claude/skills"
    private val lock = LockFile(home / ".agents/.skill-lock.json")
    private val catalog = AndroidCatalog(home / ".android/cli/skills")

    // region Reading

    override suspend fun load(): Library = withContext(io) {
        val lockContents = lock.read()
        val agentNames = skillFolders(agentsDir)
        val claudeOnly = if (foldersAreShared()) emptyList() else skillFolders(claudeDir) - agentNames.toSet() - CLAUDE_MANAGED
        val official = catalog.index()
        val skills = coroutineScope {
            val agents = agentNames.map { async { readSkill(it, Agent.Agents, lockContents.entries[it], official[it]) } }
            val claude = claudeOnly.map { async { readSkill(it, Agent.Claude, null, official[it]) } }
            (agents + claude).awaitAll()
        }
        Library(
            skills = skills.sortedBy { it.id.lowercase() },
            problems = listOfNotNull(
                lockContents.problem,
                "~/.agents/skills doesn't exist yet. Adding a skill creates it.".takeUnless { agentsDir.exists() },
            ),
        )
    }

    /** Folder entries, including links that lead nowhere. */
    private fun skillFolders(dir: Path): List<String> =
        if (!dir.isDirectory()) emptyList()
        else dir.listDirectoryEntries().filter { !it.name.startsWith(".") && (it.isDirectory() || it.isSymbolicLink()) && !it.isRegularFile() }
            .map { it.name }.sorted()

    private fun readSkill(id: String, homeAgent: Agent, lockEntry: LockEntry?, official: Path?): Skill {
        val dir = (if (homeAgent == Agent.Agents) agentsDir else claudeDir) / id
        val real = dir.realOrNull()
        val files = real?.let { root ->
            walkFiles(root).map { SkillFile(it.relativeTo(root).invariantSeparatorsPathString, it.fileSize()) }
        }.orEmpty().sortedWith(compareBy({ it.path != SKILL_FILE }, { it.path.count { c -> c == '/' } }, { it.path.lowercase() }))
        val hasSkillFile = files.any { it.path == SKILL_FILE }
        val text = if (real != null && hasSkillFile) (real / SKILL_FILE).readBytes().decodeToString() else ""
        val frontmatter = parseFrontmatter(text)
        val claude = if (homeAgent == Agent.Agents) claudeLink(id) else claudeOnlyLink(dir, real)
        val missing = if (real == null) emptyList() else relativeLinks(splitFrontmatter(text).second).filterNot { link ->
            val decoded = runCatching { java.net.URLDecoder.decode(link.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(link)
            real.resolve(decoded).exists()
        }
        return Skill(
            id = id,
            home = homeAgent,
            path = dir.toString(),
            linkTarget = if (dir.isSymbolicLink()) (real ?: dir.linkTarget()).toString() else null,
            frontmatter = frontmatter,
            lock = lockEntry?.copy(installedAt = lockEntry.installedAt?.let(::formatDate), updatedAt = lockEntry.updatedAt?.let(::formatDate)),
            android = if (lockEntry == null && real != null && official != null) catalog.compare(real, official, frontmatter.author) else null,
            integrity = integrity(real, lockEntry),
            claude = claude,
            files = files,
            modifiedAt = real?.let { root -> files.maxOfOrNull { (root / it.path).getLastModifiedTime().toInstant() } }?.let(::formatDate),
            issues = Validator.validate(id, homeAgent, hasSkillFile, frontmatter, text.removeSuffix("\n").lines().size, missing, claude),
        )
    }

    private fun integrity(dir: Path?, entry: LockEntry?): Integrity {
        val expected = entry?.folderHash ?: return Integrity.Untracked
        if (dir == null) return Integrity.Modified
        // The CLI stores a 40-digit git tree id for repositories and a 64-digit content hash for local folders.
        val actual = if (expected.length == 40) FolderHash.gitTree(dir) else FolderHash.content(dir)
        return if (actual == expected) Integrity.Intact else Integrity.Modified
    }

    private fun claudeLink(id: String): ClaudeLink {
        val source = agentsDir / id
        val entry = claudeDir / id
        if (foldersAreShared()) return ClaudeLink.Linked(viaFolder = true)
        if (!entry.exists(NOFOLLOW_LINKS)) return ClaudeLink.Missing
        val real = entry.realOrNull() ?: return ClaudeLink.Broken(entry.linkTarget().toString())
        val sourceReal = source.realOrNull()
        return when {
            real == sourceReal -> ClaudeLink.Linked()
            entry.isSymbolicLink() -> ClaudeLink.LinkedElsewhere(real.toString())
            else -> ClaudeLink.Copy(if (sourceReal == null) listOf("everything") else differences(sourceReal, real))
        }
    }

    private fun claudeOnlyLink(dir: Path, real: Path?): ClaudeLink = when {
        real == null -> ClaudeLink.Broken(dir.linkTarget().toString())
        dir.isSymbolicLink() -> ClaudeLink.LinkedElsewhere(real.toString())
        else -> ClaudeLink.Copy(emptyList())
    }

    private fun differences(a: Path, b: Path): List<String> {
        fun index(root: Path) = walkFiles(root).associateBy { it.relativeTo(root).invariantSeparatorsPathString }
        val left = index(a)
        val right = index(b)
        return (left.keys + right.keys).sorted().filter { path ->
            val x = left[path]
            val y = right[path]
            x == null || y == null || Files.mismatch(x, y) != -1L
        }
    }

    override suspend fun read(skill: Skill, file: String): FileContent = withContext(io) {
        val path = fileIn(skill, file)
        if (!path.isRegularFile()) throw SkillException("$file no longer exists.")
        if (path.fileSize() > MAX_TEXT) return@withContext FileContent.Unsupported("This file is too large to show here.")
        val bytes = path.readBytes()
        if (0.toByte() in bytes) return@withContext FileContent.Unsupported("This is a binary file.")
        try {
            FileContent.Text(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
        } catch (_: CharacterCodingException) {
            // Saving it back as UTF-8 would corrupt it.
            FileContent.Unsupported("This file isn't UTF-8 text.")
        }
    }

    // endregion
    // region Editing

    override suspend fun write(skill: Skill, file: String, text: String, expected: String?) = withContext(io) {
        val path = fileIn(skill, file)
        if (expected != null && (!path.exists() || path.readText() != expected)) throw FileChangedException()
        writeAtomically(path, text)
    }

    override suspend fun create(name: String, description: String, linkToClaude: Boolean) = withContext(io) {
        requireFree(name)
        val dir = (agentsDir / name).createDirectories()
        val title = name.split('-').joinToString(" ").replaceFirstChar { it.uppercase() }
        // A double-quoted YAML scalar uses the same escapes as JSON.
        val quoted = kotlinx.serialization.json.JsonPrimitive(description.trim()).toString()
        (dir / SKILL_FILE).writeText("---\nname: $name\ndescription: $quoted\n---\n\n# $title\n\nDescribe the steps the agent should follow.\n")
        if (linkToClaude) link(name)
    }

    override suspend fun remove(skill: Skill, alsoClaudeCopy: Boolean) = withContext(io) {
        val dir = Path(skill.path)
        if (skill.home == Agent.Agents && !foldersAreShared()) {
            val entry = claudeDir / skill.id
            when (claudeLink(skill.id)) {
                // A real folder here means the .agents entry is the link, so these are the only files.
                is ClaudeLink.Linked, is ClaudeLink.Broken -> if (entry.isSymbolicLink()) entry.deleteExisting() else if (alsoClaudeCopy) trash(entry)
                is ClaudeLink.Copy -> if (alsoClaudeCopy) trash(entry)
                is ClaudeLink.LinkedElsewhere, ClaudeLink.Missing -> Unit
            }
        }
        discard(dir)
        if (skill.home == Agent.Agents) lock.remove(skill.id)
    }

    override suspend fun linkToClaude(skill: Skill) = withContext(io) { link(skill.id) }

    override suspend fun unlinkFromClaude(skill: Skill) = withContext(io) {
        val entry = claudeDir / skill.id
        if (foldersAreShared()) throw SkillException("~/.claude/skills is itself a link to ~/.agents/skills, so skills can't be unlinked one by one.")
        if (!entry.isSymbolicLink()) throw SkillException("${skill.id} isn't a symlink in ~/.claude/skills.")
        entry.deleteExisting()
    }

    override suspend fun moveToAgents(skill: Skill) = withContext(io) {
        requireFree(skill.id, allowInClaude = true)
        val from = claudeDir / skill.id
        if (from.isSymbolicLink()) throw SkillException("${skill.id} is a symlink. Its files belong to another folder.")
        agentsDir.createDirectories()
        from.moveTo(agentsDir / skill.id)
        link(skill.id)
    }

    /** Points Claude's entry at `.agents`, trashing a copy that is in the way only once the new link is ready. */
    private fun link(id: String) {
        val source = agentsDir / id
        val entry = claudeDir / id
        if (foldersAreShared()) return
        if (!source.exists()) throw SkillException("$id no longer exists in ~/.agents/skills.")
        claudeDir.createDirectories()
        val temp = claudeDir / ".$id.link"
        temp.deleteIfExists()
        // Relative like the skills CLI writes them. Resolved first, because a link inside a linked folder starts from there.
        temp.createSymbolicLinkPointingTo(claudeDir.toRealPath().relativize(agentsDir.toRealPath() / id))
        try {
            if (entry.exists(NOFOLLOW_LINKS)) discard(entry)
            temp.moveTo(entry)
        } finally {
            temp.deleteIfExists()
        }
    }

    /** Links are deleted, since only the link goes away. Real folders go to the Trash. */
    private fun discard(path: Path) {
        if (path.isSymbolicLink()) path.deleteExisting() else if (path.exists()) trash(path)
    }

    // endregion
    // region Installing

    override suspend fun open(source: String): SkillSource {
        val input = source.trim()
        if (input.isEmpty()) throw SkillException("Enter a GitHub repository, a git URL or a folder.")
        val local = when {
            input == "~" || input.startsWith("~/") -> home / input.drop(1).trimStart('/')
            input.startsWith("/") || input.startsWith("./") || input.startsWith("../") -> Path(input)
            else -> null
        }
        return if (local != null) openLocal(local.toAbsolutePath().normalize()) else openGit(GitSource.parse(input))
    }

    private suspend fun openLocal(dir: Path): SkillSource = withContext(io) {
        if (!dir.isDirectory()) throw SkillException("$dir isn't a folder.")
        SkillSource(dir.toString(), "local", dir.toString(), null, null, dir.toString(), false, candidates(dir, dir))
    }

    private suspend fun openGit(git: GitSource): SkillSource = withContext(io) {
        val temp = createTempDirectory("skil-")
        try {
            val commit = clone(git.url, git.branch, temp)
            val start = git.path?.let { temp.resolve(it).normalize() } ?: temp
            if (!start.startsWith(temp) || !start.isDirectory()) throw SkillException("${git.path} doesn't exist in ${git.label}.")
            SkillSource(git.label, git.type, git.url, git.branch, commit, temp.toString(), true, candidates(temp, start))
        } catch (e: Throwable) {
            deleteTemp(temp)
            throw e
        }
    }

    private fun candidates(root: Path, start: Path): List<Candidate> {
        val found = mutableListOf<Path>()
        fun search(dir: Path, depth: Int) {
            if ((dir / SKILL_FILE).isRegularFile()) {
                found.add(dir) // not +=, since a Path is also a collection of its segments
                return
            }
            if (depth == MAX_DEPTH) return
            dir.listDirectoryEntries().filter { it.isDirectory(NOFOLLOW_LINKS) && !it.isIgnored() }.sorted().forEach { search(it, depth + 1) }
        }
        search(start, 0)
        if (found.isEmpty()) throw SkillException("No SKILL.md found there.")
        return found.sortedBy { it.nameCount }.map { dir ->
            val fm = parseFrontmatter((dir / SKILL_FILE).readText())
            val name = fm.name?.takeIf(Validator::isValidName) ?: dir.name
            Candidate(name, fm.description.orEmpty(), dir.relativeTo(root).invariantSeparatorsPathString, (agentsDir / name).exists(NOFOLLOW_LINKS))
        }.distinctBy { it.name }.sortedBy { it.name }
    }

    override suspend fun install(source: SkillSource, picked: List<Candidate>, linkToClaude: Boolean) = withContext(io) {
        val root = Path(source.root)
        picked.forEach { requireFree(it.name, allowInClaude = !linkToClaude) }
        picked.forEach { candidate ->
            val from = root.resolve(candidate.path).normalize()
            agentsDir.createDirectories()
            stage(agentsDir, from, root.toRealPath()) { it.moveTo(agentsDir / candidate.name) }
            val installed = agentsDir / candidate.name
            lock.put(
                candidate.name,
                LockEntry(
                    source = if (source.type == "local") from.toString() else source.label,
                    sourceType = source.type,
                    sourceUrl = if (source.type == "local") from.toString() else source.url,
                    ref = source.ref,
                    commit = source.commit,
                    skillPath = if (source.type == "local") null else listOf(candidate.path, SKILL_FILE).filter { it.isNotEmpty() }.joinToString("/"),
                    folderHash = if (source.type == "local") FolderHash.content(installed) else FolderHash.gitTree(installed),
                ),
            )
            if (linkToClaude) link(candidate.name)
        }
    }

    override suspend fun release(source: SkillSource) = withContext(io) {
        if (source.temporary) deleteTemp(Path(source.root))
    }

    /** Copies [from] into [to]. Links are followed only while they stay inside [root]. */
    private fun copyTree(from: Path, to: Path, root: Path, ancestors: Set<Path> = emptySet()) {
        val here = from.toRealPath()
        if (here in ancestors) return
        from.listDirectoryEntries().filterNot { it.isIgnored() }.forEach { child ->
            val real = child.realOrNull() ?: return@forEach
            if (child.isSymbolicLink() && (!real.startsWith(root) || real.any { it.name == ".git" })) return@forEach
            val target = to / child.name
            if (real.isDirectory()) copyTree(child, target.createDirectories(), root, ancestors + here)
            else if (real.isRegularFile()) real.copyTo(target, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES)
        }
    }

    /** Copies [from] next to its destination in [parent] first, so a failure never leaves half a skill behind. */
    private fun stage(parent: Path, from: Path, root: Path, place: (Path) -> Unit) {
        val staging = createTempDirectory(parent, ".install-")
        try {
            copyTree(from, staging, root)
            staging.setPosixFilePermissions(from.getPosixFilePermissions())
            place(staging)
        } finally {
            if (staging.exists()) deleteTemp(staging)
        }
    }

    /** Fetches the newest commit of [url] into [dir] and returns it. */
    private suspend fun clone(url: String, ref: String?, dir: Path, vararg options: String): String {
        val branch = ref?.let { arrayOf("--branch", it) }.orEmpty()
        git("clone", "--quiet", "--depth", "1", *options, *branch, "--", url, dir.toString())
        return git("-C", dir.toString(), "rev-parse", "HEAD")
    }

    // endregion
    // region Updating

    override suspend fun checkUpdates(skills: List<Skill>): UpdateCheck = withContext(io) {
        // Any listing makes the android CLI download its catalog when there is a newer one.
        val androidProblem = async { problemOf { android.skills("list") } }
        val upstream = skills.mapNotNull { skill -> skill.lock?.let { skill.id to it } }
            .groupBy { (_, entry) -> Triple(entry.sourceType == "local", entry.sourceUrl, entry.ref) }
            .map { (source, entries) -> async { if (source.first) entries.associate { (id, e) -> id to localUpstream(e) } else gitUpstream(entries) } }
        UpdateCheck(
            upstream = upstream.awaitAll().fold(emptyMap()) { all, part -> all + part },
            androidProblem = androidProblem.await(),
            checkedAt = TIME.format(Instant.now()),
        )
    }

    private suspend fun problemOf(action: suspend () -> Unit): String? = try {
        action()
        null
    } catch (e: SkillException) {
        e.message
    }

    private fun localUpstream(entry: LockEntry): Upstream {
        val dir = Path(entry.sourceUrl ?: entry.source)
        return if ((dir / SKILL_FILE).isRegularFile()) Upstream(FolderHash.content(dir)) else Upstream(problem = "$dir no longer has this skill.")
    }

    /** Skills from one repository. Only folder ids are needed, so the files aren't downloaded. */
    private suspend fun gitUpstream(entries: List<Pair<String, LockEntry>>): Map<String, Upstream> {
        val (_, source) = entries.first()
        val url = source.sourceUrl ?: return entries.associate { it.first to Upstream(problem = "The lock file has no address for ${source.source}.") }
        val temp = createTempDirectory("skil-")
        try {
            val problem = problemOf { clone(url, source.ref, temp, "--filter=blob:none", "--no-checkout") }
            if (problem != null) return entries.associate { it.first to Upstream(problem = problem) }
            return entries.associate { (id, entry) -> id to latest(temp, entry) }
        } finally {
            deleteTemp(temp)
        }
    }

    private suspend fun latest(clone: Path, entry: LockEntry): Upstream {
        val path = entry.repositoryFolder ?: return Upstream(problem = "The lock file doesn't say where this skill is in ${entry.source}.")
        val commit = git("-C", clone.toString(), "rev-parse", "HEAD")
        val tree = try {
            git("-C", clone.toString(), "rev-parse", "--verify", "--quiet", if (path.isEmpty()) "HEAD^{tree}" else "HEAD:$path")
        } catch (_: SkillException) {
            return Upstream(problem = "${entry.source} no longer has this skill at $path.")
        }
        return when {
            entry.folderHash.isNullOrEmpty() -> Upstream(problem = "The lock file has no hash to compare with.")
            entry.folderHash.length == CONTENT_HASH_LENGTH -> {
                git("-C", clone.toString(), "checkout", "--quiet", "HEAD", "--", path.ifEmpty { "." })
                Upstream(FolderHash.content(clone.resolve(path)), commit)
            }
            // The CLI can store the commit instead of a folder id when the whole repository is the skill.
            path.isEmpty() && entry.folderHash == entry.commit -> Upstream(commit, commit)
            else -> Upstream(tree, commit)
        }
    }

    /** Folder of the skill inside its repository, empty for the root. */
    private val LockEntry.repositoryFolder get() = skillPath?.let { if (it.contains('/')) it.substringBeforeLast('/') else "" }

    override suspend fun update(skill: Skill): Upstream = withContext(io) {
        if ((agentsDir / skill.id).isSymbolicLink()) throw SkillException("${skill.id} is a symlink to ${skill.linkTarget}. Update it there.")
        // Read again, since the skill on screen may be older than the files.
        val entry = lock.read().entries[skill.id]
        when {
            entry == null -> updateAndroid(skill.id)
            entry.sourceType == "local" -> localUpstream(entry).also { latest ->
                latest.problem?.let { throw SkillException(it) }
                val from = Path(entry.sourceUrl ?: entry.source)
                replace(skill.id, entry, from, from, latest)
            }
            else -> {
                val temp = createTempDirectory("skil-")
                try {
                    clone(entry.sourceUrl ?: throw SkillException("The lock file has no address for ${entry.source}."), entry.ref, temp)
                    latest(temp, entry).also { latest ->
                        latest.problem?.let { throw SkillException(it) }
                        replace(skill.id, entry, temp.resolve(entry.repositoryFolder!!), temp, latest)
                    }
                } finally {
                    deleteTemp(temp)
                }
            }
        }
    }

    private fun replace(id: String, entry: LockEntry, from: Path, root: Path, version: Upstream) {
        val dir = agentsDir / id
        val copy = claudeDir / id
        val refreshCopy = (claudeLink(id) as? ClaudeLink.Copy)?.identical == true
        val edited = integrity(dir, entry) != Integrity.Intact
        swap(dir, from, root.toRealPath(), keepOld = edited)
        lock.setVersion(id, version)
        // A copy that matched before should still match. One that didn't has its own changes, so it stays.
        if (refreshCopy) swap(copy, dir, dir.toRealPath(), keepOld = false)
    }

    /** Puts a copy of [from] in place of [dir]. The old folder goes to the Trash when [keepOld]. */
    private fun swap(dir: Path, from: Path, root: Path, keepOld: Boolean) = stage(dir.parent, from, root) { staging ->
        if (keepOld) {
            trash(dir)
            staging.moveTo(dir)
        } else {
            val old = dir.parent / ".${dir.name}.old"
            dir.moveTo(old)
            try {
                staging.moveTo(dir)
            } catch (e: java.io.IOException) {
                old.moveTo(dir)
                throw e
            }
            deleteTemp(old)
        }
    }

    private suspend fun updateAndroid(id: String): Upstream {
        val dir = agentsDir / id
        val entry = claudeDir / id
        fun state() = catalog.index()[id]?.let { catalog.compare(dir, it, "Google") }
        val before = state() ?: throw SkillException("$id isn't in the android CLI's catalog.")
        val wasLinked = entry.isSymbolicLink() && claudeLink(id) is ClaudeLink.Linked
        if (before.edited) {
            val backup = createTempDirectory("skil-") / id
            copyTree(dir, backup.createDirectories(), dir.toRealPath())
            trash(backup)
        }
        try {
            android.skills("update", id)
        } finally {
            // The CLI replaces a symlink with a copy. Undo that, also when it failed halfway.
            if (wasLinked && !entry.isSymbolicLink()) {
                val official = catalog.index()[id]
                val untouched = entry.isDirectory() && official != null && differences(official, entry).isEmpty()
                if (untouched) deleteTemp(entry)
                link(id)
            }
        }
        if (state()?.current != true) throw SkillException("The android CLI finished, but $id still differs from the official version.")
        return Upstream()
    }

    // endregion

    override fun reveal(skill: Skill, file: String?) {
        val path = if (file == null) Path(skill.path) else fileIn(skill, file)
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) desktop.browseFileDirectory(path.toFile())
        else desktop.open(path.parent.toFile())
    }

    override suspend fun chooseFolder(): String? = withContext(Dispatchers.Main) {
        if (System.getProperty("os.name").startsWith("Mac")) {
            // Swing's chooser looks foreign on macOS; AWT opens the native panel.
            System.setProperty("apple.awt.fileDialogForDirectories", "true")
            try {
                val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose a skill folder").apply { isVisible = true }
                dialog.file?.let { Path(dialog.directory, it).toString() }
            } finally {
                System.clearProperty("apple.awt.fileDialogForDirectories")
            }
        } else {
            val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.path else null
        }
    }

    // region Helpers

    /** True when one skills folder is a link to the other, so every entry is the same folder on both sides. */
    private fun foldersAreShared(): Boolean {
        val claude = claudeDir.realOrNull() ?: return false
        return claude == agentsDir.realOrNull()
    }

    private fun requireFree(name: String, allowInClaude: Boolean = false) {
        if (!Validator.isValidName(name)) throw SkillException("\"$name\" isn't a valid skill name.")
        if ((agentsDir / name).exists(NOFOLLOW_LINKS)) throw SkillException("$name already exists in ~/.agents/skills.")
        if (!allowInClaude && (claudeDir / name).exists(NOFOLLOW_LINKS)) throw SkillException("$name already exists in ~/.claude/skills.")
    }

    private fun fileIn(skill: Skill, file: String): Path {
        val root = Path(skill.path)
        val path = root.resolve(file).normalize()
        if (!path.startsWith(root)) throw SkillException("$file is outside the skill folder.")
        return path
    }

    @OptIn(ExperimentalPathApi::class)
    private fun deleteTemp(dir: Path) = dir.deleteRecursively()

    private fun Path.realOrNull(): Path? = runCatching { toRealPath() }.getOrNull()
    private fun Path.linkTarget(): Path = parent.resolve(readSymbolicLink()).normalize()

    // endregion

    private companion object {
        /** Claude syncs account skills into this folder itself. */
        val CLAUDE_MANAGED = setOf("synced")
        const val MAX_TEXT = 2_000_000L
        const val MAX_DEPTH = 6
        const val CONTENT_HASH_LENGTH = 64
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault())
        fun formatDate(instant: Instant): String = DATE.format(instant)
        fun formatDate(iso: String): String = runCatching { formatDate(Instant.parse(iso)) }.getOrDefault(iso)
    }
}

private fun moveToTrash(path: Path) {
    val desktop = Desktop.getDesktop()
    if (!desktop.isSupported(Desktop.Action.MOVE_TO_TRASH) || !desktop.moveToTrash(path.toFile())) {
        throw SkillException("${path.name} couldn't be moved to the Trash, so nothing was deleted.")
    }
}

/** What the user typed, resolved to something git can clone. */
internal data class GitSource(val label: String, val type: String, val url: String, val branch: String? = null, val path: String? = null) {
    companion object {
        private val SHORTHAND = Regex("([\\w.-]+)/([\\w.-]+)")
        private val GITHUB = Regex("(?:https?://)?(?:www\\.)?github\\.com/([\\w.-]+)/([\\w.-]+?)(?:\\.git)?(?:/tree/([^/]+)(?:/(.+?))?)?/?")

        fun parse(input: String): GitSource {
            val github = GITHUB.matchEntire(input)
            if (github != null) {
                val (owner, repo, branch, path) = github.destructured
                return GitSource("$owner/$repo", "github", "https://github.com/$owner/$repo.git", branch.ifEmpty { null }, path.ifEmpty { null })
            }
            SHORTHAND.matchEntire(input)?.let {
                return GitSource(input, "github", "https://github.com/${input.removeSuffix(".git")}.git")
            }
            if (Regex("(https|ssh)://\\S+|git@[\\w.-]+:\\S+").matches(input)) return GitSource(input, "git", input)
            throw SkillException("Use owner/repo, a git URL or a folder path.")
        }
    }
}
