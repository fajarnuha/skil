package com.fajarnuha.skil

import com.fajarnuha.skil.data.*
import com.fajarnuha.skil.model.*
import kotlinx.coroutines.runBlocking
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.io.path.*
import kotlin.test.*

@OptIn(ExperimentalPathApi::class)
class FileSkillRepositoryTest {
    private val home: Path = createTempDirectory("skil-test").toRealPath()
    private val agents = home / ".agents/skills"
    private val claude = home / ".claude/skills"
    private val lock = home / ".agents/.skill-lock.json"
    private val bin = (home / "trash").createDirectories()
    private val catalog = home / ".android/cli/skills"

    /** Behaves like the real CLI: overwrites files, keeps extra ones, and turns Claude's symlink into a copy. */
    private val android = AndroidCli { args ->
        if (args[0] == "update") listOf(agents, claude).map { it / args[1] }.filter { it.exists() }.forEach { dir ->
            if (dir.isSymbolicLink()) dir.deleteExisting()
            (catalog / "topic" / args[1]).copyToRecursively(dir.createDirectories(), followLinks = false, overwrite = true)
        }
        ""
    }
    private val repo = FileSkillRepository(home, trash = { it.moveTo(bin / "${it.parent.parent.name}-${it.name}") }, android = android)

    @AfterTest fun cleanUp() = home.deleteRecursively()

    private fun skill(root: Path, id: String, body: String = "Body\n") = (root / id).createDirectories().also {
        (it / SKILL_FILE).writeText("---\nname: $id\ndescription: Test\n---\n$body")
    }

    private fun load(id: String) = runBlocking { repo.load().skills.single { it.id == id } }

    @Test fun `every claude state is recognized`() = runBlocking {
        listOf("linked", "same", "drifted", "missing", "elsewhere", "broken").forEach { skill(agents, it) }
        claude.createDirectories()
        (claude / "linked").createSymbolicLinkPointingTo(Path("../../.agents/skills/linked"))
        skill(claude, "same")
        skill(claude, "drifted", "Changed\n")
        (claude / "elsewhere").createSymbolicLinkPointingTo(skill(home / "other", "elsewhere"))
        (claude / "broken").createSymbolicLinkPointingTo(home / "gone")
        skill(claude, "mine")
        (claude / "synced/account").createDirectories()

        val library = repo.load()
        val states = library.inAgents.associate { it.id to it.claude }
        assertEquals(ClaudeLink.Linked(), states["linked"])
        assertEquals(ClaudeLink.Copy(emptyList()), states["same"])
        assertEquals(ClaudeLink.Copy(listOf(SKILL_FILE)), states["drifted"])
        assertEquals(ClaudeLink.Missing, states["missing"])
        assertIs<ClaudeLink.LinkedElsewhere>(states["elsewhere"])
        assertIs<ClaudeLink.Broken>(states["broken"])
        assertEquals(listOf("mine"), library.claudeOnly.map { it.id })
    }

    @Test fun `linking trashes a copy and writes a relative link`() = runBlocking {
        skill(agents, "a")
        skill(claude, "a", "Old\n")
        repo.linkToClaude(load("a"))
        assertEquals(Path("../../.agents/skills/a"), (claude / "a").readSymbolicLink())
        assertTrue((bin / ".claude-a/SKILL.md").readText().endsWith("Old\n"))
        assertEquals(ClaudeLink.Linked(), load("a").claude)
        assertEquals(listOf("a"), claude.listDirectoryEntries().map { it.name })
    }

    @Test fun `a failed trash leaves the copy alone`() = runBlocking {
        skill(agents, "a")
        skill(claude, "a", "Old\n")
        val failing = FileSkillRepository(home, trash = { throw SkillException("no") })
        assertFailsWith<SkillException> { failing.linkToClaude(load("a")) }
        assertTrue((claude / "a/SKILL.md").readText().endsWith("Old\n"))
        assertEquals(listOf("a"), claude.listDirectoryEntries().map { it.name })
    }

    @Test fun `removing deletes the link and lock entry but keeps unknown lock fields`() = runBlocking {
        skill(agents, "a")
        skill(agents, "b")
        repo.linkToClaude(load("a"))
        lock.writeText("""{"version":3,"skills":{"a":{"source":"o/r","sourceType":"github"},"b":{"source":"o/r","sourceType":"github","future":1}},"dismissed":{"x":true}}""")
        repo.remove(load("a"), alsoClaudeCopy = false)
        assertFalse((agents / "a").exists(NOFOLLOW_LINKS))
        assertFalse((claude / "a").exists(NOFOLLOW_LINKS))
        assertTrue((bin / ".agents-a").exists())
        val text = lock.readText()
        assertFalse("\"a\"" in text)
        assertTrue("\"future\": 1" in text && "dismissed" in text)
    }

    @Test fun `removing a link never touches its target`() = runBlocking {
        val target = skill(home / "dotfiles", "a")
        agents.createDirectories()
        (agents / "a").createSymbolicLinkPointingTo(target)
        repo.remove(load("a"), alsoClaudeCopy = true)
        assertFalse((agents / "a").exists(NOFOLLOW_LINKS))
        assertTrue((target / SKILL_FILE).exists())
        assertTrue(bin.listDirectoryEntries().isEmpty())
    }

    @Test fun `a claude copy stays unless asked`() = runBlocking {
        skill(agents, "a"); skill(claude, "a")
        repo.remove(load("a"), alsoClaudeCopy = false)
        assertTrue((claude / "a/SKILL.md").exists())
    }

    @Test fun `a linked skills folder counts as linked and is not double removed`() = runBlocking {
        skill(agents, "a")
        claude.parent.createDirectories()
        claude.createSymbolicLinkPointingTo(agents)
        assertEquals(ClaudeLink.Linked(viaFolder = true), load("a").claude)
        assertFailsWith<SkillException> { repo.unlinkFromClaude(load("a")) }
        repo.remove(load("a"), alsoClaudeCopy = true)
        assertEquals(1, bin.listDirectoryEntries().size)
    }

    @Test fun `saving refuses to overwrite outside changes`() = runBlocking {
        val file = skill(agents, "a") / SKILL_FILE
        val opened = (repo.read(load("a"), SKILL_FILE) as FileContent.Text).text
        file.writeText("changed elsewhere")
        assertFailsWith<FileChangedException> { repo.write(load("a"), SKILL_FILE, "mine", opened) }
        assertEquals("changed elsewhere", file.readText())
        repo.write(load("a"), SKILL_FILE, "mine", null)
        assertEquals("mine", file.readText())
        assertFailsWith<SkillException> { repo.write(load("a"), "../b.md", "x", null) }
        Unit
    }

    @Test fun `creating escapes the description`() = runBlocking {
        val text = "Use when: \"quoted\" # and\nmultiline"
        repo.create("new-one", text, linkToClaude = true)
        val made = load("new-one")
        assertEquals(text, made.frontmatter.description)
        assertEquals(emptyList(), made.issues)
        assertFailsWith<SkillException> { repo.create("new-one", "again", false) }
        assertFailsWith<SkillException> { repo.create("../evil", "x", false) }
        Unit
    }

    @Test fun `moving from claude keeps the files`() = runBlocking {
        skill(claude, "a", "Kept\n")
        repo.moveToAgents(load("a"))
        assertTrue((agents / "a/SKILL.md").readText().endsWith("Kept\n"))
        assertEquals(ClaudeLink.Linked(), load("a").claude)
    }

    @Test fun `installing from a folder records a matching hash`() = runBlocking {
        val from = home / "src"
        skill(from / "nested", "one"); skill(from, "two")
        (from / "two/leak").createSymbolicLinkPointingTo(home / ".agents")
        skill(agents, "two")
        val source = repo.open(from.toString())
        assertEquals(listOf("one" to false, "two" to true), source.candidates.map { it.name to it.alreadyInstalled })
        repo.install(source, source.candidates.take(1), linkToClaude = true)
        val one = load("one")
        assertEquals(Integrity.Intact, one.integrity)
        assertEquals("local", one.lock?.sourceType)
        assertEquals(ClaudeLink.Linked(), one.claude)
        repo.write(one, SKILL_FILE, "---\nname: one\ndescription: x\n---\n", null)
        assertEquals(Integrity.Modified, load("one").integrity)
    }

    private fun git(dir: Path, vararg args: String) = ProcessBuilder(
        "git", "-C", dir.toString(), "-c", "user.name=t", "-c", "user.email=t@example.com", *args,
    ).start().run { inputStream.bufferedReader().readText().trim().also { waitFor() } }

    @Test fun `a repository skill is updated in place`() = runBlocking {
        val origin = home / "origin"
        skill(origin / "skills", "a", "One\n")
        git(origin, "init", "-q"); git(origin, "add", "-A"); git(origin, "commit", "-qm", "1")
        fun hash() = git(origin, "rev-parse", "HEAD:skills/a")
        skill(agents, "a", "One\n")
        skill(claude, "a", "One\n")
        lock.writeText("""{"version":3,"skills":{
            "a":{"source":"o/a","sourceType":"git","sourceUrl":"file://$origin","skillPath":"skills/a/SKILL.md","skillFolderHash":"${hash()}","pluginName":"p"},
            "gone":{"source":"o/a","sourceType":"git","sourceUrl":"file://$origin","skillPath":"skills/gone/SKILL.md","skillFolderHash":"1"}}}""")
        skill(agents, "gone")
        assertEquals(UpdateState.Current, load("a").updateState(repo.checkUpdates(repo.load().skills)))

        (origin / "skills/a/SKILL.md").appendText("Two\n"); (origin / "skills/a/new.md").writeText("new")
        git(origin, "add", "-A"); git(origin, "commit", "-qm", "2")
        val check = repo.checkUpdates(repo.load().skills)
        assertIs<UpdateState.Available>(load("a").updateState(check))
        assertIs<UpdateState.Failed>(load("gone").updateState(check))

        val installed = repo.update(load("a"))
        val a = load("a")
        assertEquals(hash(), installed.hash)
        assertEquals(UpdateState.Current, a.updateState(check))
        assertEquals(Integrity.Intact, a.integrity)
        assertEquals(ClaudeLink.Copy(emptyList()), a.claude)
        assertTrue((agents / "a/new.md").exists() && "pluginName" in lock.readText())
        assertTrue(bin.listDirectoryEntries().isEmpty(), "an unedited version isn't worth keeping")
        assertEquals(setOf("a", "gone"), agents.listDirectoryEntries().map { it.name }.toSet())

        (agents / "a/SKILL.md").appendText("Mine\n")
        repo.update(load("a"))
        assertTrue((bin / ".agents-a/SKILL.md").readText().endsWith("Mine\n"))
    }

    @Test fun `android skills are detected and updated without losing the link`() = runBlocking {
        fun official(body: String) = skill(catalog / "topic", "cam", body).also {
            (it / SKILL_FILE).writeText("---\nname: cam\ndescription: x\nmetadata:\n  author: Google LLC\n  last-updated: '2026-12-01'\n---\n$body")
        }
        official("New\n")
        val old = skill(agents, "cam")
        (old / SKILL_FILE).writeText((catalog / "topic/cam/SKILL.md").readText().replace("New", "Old"))
        (old / "leftover.md").writeText("x")
        repo.linkToClaude(load("cam"))
        skill(catalog / "topic", "same-name"); skill(agents, "same-name", "Unrelated\n")

        assertNull(load("same-name").installer)
        assertEquals(Installer.AndroidCli, load("cam").installer)
        assertEquals(UpdateState.Available("2026-12-01"), load("cam").updateState(null))
        repo.update(load("cam"))
        val cam = load("cam")
        assertEquals(UpdateState.Current, cam.updateState(repo.checkUpdates(repo.load().skills)))
        assertEquals(ClaudeLink.Linked(), cam.claude)
        assertEquals(Path("../../.agents/skills/cam"), (claude / "cam").readSymbolicLink())
        assertEquals(listOf("leftover.md"), cam.android!!.extraFiles)
        assertTrue(bin.listDirectoryEntries().isEmpty())
    }

    @Test fun `git tree hash matches git`() {
        val dir = skill(home, "repo")
        (dir / "a").createDirectories(); (dir / "a/x.txt").writeText("x")
        (dir / "a.txt").writeText("y"); (dir / "run.sh").writeText("#!/bin/sh\n"); (dir / "run.sh").toFile().setExecutable(true)
        (dir / "empty").createDirectories()
        val ours = FolderHash.gitTree(dir)
        git(dir, "init", "-q"); git(dir, "add", "-A")
        assertEquals(git(dir, "write-tree"), ours)
    }

    @Test fun `sources are parsed`() {
        assertEquals("https://github.com/tobi/qmd.git", GitSource.parse("tobi/qmd").url)
        val deep = GitSource.parse("https://github.com/o/r/tree/main/skills/x")
        assertEquals(listOf("https://github.com/o/r.git", "main", "skills/x"), listOf(deep.url, deep.branch, deep.path))
        assertEquals("https://github.com/o/r.git", GitSource.parse("github.com/o/r.git").url)
        assertEquals("git", GitSource.parse("git@gitlab.com:o/r.git").type)
        listOf("--upload-pack=x", "ext::sh -c x", "file:///etc", "hello").forEach { assertFailsWith<SkillException>(it) { GitSource.parse(it) } }
    }

    @Test fun `bad yaml is reported with its line and still shows a name`() {
        val fm = parseFrontmatter("---\nname: a\ndescription: Use when: this breaks\n---\nx")
        assertEquals("a", fm.name)
        assertTrue(fm.error!!.startsWith("Line 3"), fm.error)
        assertFalse(parseFrontmatter("# No frontmatter").present)
    }
}
