@file:OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)

package com.fajarnuha.skil

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.data.AndroidCli
import com.fajarnuha.skil.data.FileSkillRepository
import com.fajarnuha.skil.model.*
import com.fajarnuha.skil.ui.*
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.*
import kotlin.test.*

/**
 * Clicks through the app on a temporary home folder.
 * Set SKIL_SHOTS to a folder to also save a screenshot of each step.
 */
class AppTest {
    private val home: Path = createTempDirectory("skil-ui").toRealPath()
    private val agents = home / ".agents/skills"
    private val bin = (home / "trash").createDirectories()

    @BeforeTest fun setUp() {
        listOf("alpha", "beta").forEach {
            (agents / it / "references").createDirectories()
            (agents / it / SKILL_FILE).writeText("---\nname: $it\ndescription: The $it skill\n---\n# Title of $it\n\nSee [the guide](references/guide.md).\n")
            (agents / it / "references/guide.md").writeText("# Guide\n\n| A | B |\n|---|---|\n| 1 | 2 |\n")
        }
    }

    @AfterTest fun cleanUp() = home.deleteRecursively()

    private lateinit var state: AppState
    private var android = AndroidCli { throw SkillException("The android command isn't installed.") }

    private fun app(dark: Boolean = false, root: Path = home, steps: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1180, 780) {
        setContent {
            val scope = rememberCoroutineScope()
            state = remember { AppState(FileSkillRepository(root, trash = { it.moveTo(bin / it.name) }, android = android), scope) }
            SkilTheme(dark) { App(state, version = "1.2.3") }
        }
        waitUntil(timeoutMillis = 20_000) { state.library != null }
        steps()
    }

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val dir = System.getenv("SKIL_SHOTS")?.let(::Path) ?: return
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", (dir.createDirectories() / "$name.png").toFile())
    }

    private fun ComposeUiTest.waitFor(text: String) = waitUntil("shows $text", 5_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `link, edit and remove a skill`() = app {
        onAllNodesWithText("beta").onFirst().performClick()
        waitFor("Not available in Claude")
        onNodeWithText("Link to Claude").performClick()
        waitUntil { state.selected?.claude is ClaudeLink.Linked }

        onNodeWithText("Edit").performClick()
        waitUntil { state.file?.draft != null }
        onAllNodes(hasSetTextAction()).onLast().performTextInput("x")
        assertTrue(state.file!!.dirty)
        onNodeWithText("Overview").performClick()
        waitFor("Save your changes?")
        onNodeWithText("Keep editing").performClick()
        onNodeWithText("Save").performClick()
        waitUntil { state.file?.draft == null && !state.busy }
        assertTrue((agents / "beta/SKILL.md").readText().startsWith("x---"))
        assertTrue(state.selected!!.issues.any { it.title == "No frontmatter" })

        onNodeWithContentDescription("Remove skill").performClick()
        waitFor("Remove beta?")
        onNodeWithText("Remove").performClick()
        waitUntil { state.library!!.skills.map { it.id } == listOf("alpha") }
        assertTrue((bin / "beta/SKILL.md").exists())
    }

    @Test fun `create a skill from the dialog`() = app {
        onNodeWithContentDescription("Add skill (⌘N)").performClick()
        onNodeWithText("New skill").performClick()
        onAllNodes(hasSetTextAction())[1].performTextInput("gamma")
        onAllNodes(hasSetTextAction())[2].performTextInput("Made in a test")
        onNodeWithText("Create").performClick()
        waitUntil { state.selected?.id == "gamma" }
        assertEquals(emptyList(), state.selected!!.issues)
    }

    @Test fun `the version is shown`() = app { onNodeWithText("Version 1.2.3").assertIsDisplayed() }

    @Test fun `markdown links open files in the skill`() = app {
        onAllNodesWithText("alpha").onFirst().performClick()
        onNodeWithText("Files (2)").performClick()
        waitFor("Title of alpha")
        onNodeWithText("references").performClick()
        onNodeWithText("guide.md").assertDoesNotExist()
        onNodeWithText("references").performClick()
        onNodeWithText("guide.md").performClick()
        waitUntil { state.file?.path == "references/guide.md" && state.file?.text != null }
        waitFor("Guide")
    }

    @Test fun `the file tree resizes and scrolls sideways`() {
        val name = "a-really-long-file-name-that-does-not-fit-in-the-tree-at-all.md"
        (agents / "alpha/references" / name).writeText("# Long")
        app {
            onAllNodesWithText("alpha").onFirst().performClick()
            onNodeWithText("Files (3)").performClick()
            waitFor(name)
            val handle = onNodeWithContentDescription("Resize file list")
            fun drag(by: Float) {
                handle.performMouseInput { moveTo(center); press(); moveBy(Offset(by / 2, 0f)); moveBy(Offset(by / 2, 0f)); release() }
                waitForIdle()
            }

            val start = state.treeWidth
            drag(100f)
            assertTrue(state.treeWidth - start in 80.dp..101.dp, "${state.treeWidth}")
            drag(-900f)
            assertEquals(140.dp, state.treeWidth)
            drag(2000f)
            // 1180 wide window, minus the sidebar and its line, minus room for the viewer.
            assertEquals((1180 - 301 - 380).dp, state.treeWidth)
            drag(-900f)

            val before = onNodeWithText(name).getUnclippedBoundsInRoot()
            onNodeWithTag("file-tree").performMouseInput { moveTo(Offset(60f, 60f)); scroll(50f, ScrollWheel.Horizontal) }
            waitForIdle()
            val after = onNodeWithText(name).getUnclippedBoundsInRoot()
            assertTrue(after.left < before.left)
            // Scrolled to the end, the whole name fits left of the divider.
            assertTrue(after.right <= handle.getUnclippedBoundsInRoot().right, "$after")
        }
    }

    @Test fun `updates are offered and installed`() {
        val source = (home / "src/alpha").createDirectories()
        (source / SKILL_FILE).writeText("---\nname: alpha\ndescription: Newer\n---\n")
        (home / ".agents/.skill-lock.json").writeText(
            """{"version":3,"skills":{"alpha":{"source":"$source","sourceType":"local","sourceUrl":"$source","skillFolderHash":"${"0".repeat(64)}"}}}""",
        )
        app {
            waitFor("Updates (1)")
            onNodeWithText("Update").performClick()
            // The recorded hash doesn't match, so this counts as edited.
            waitFor("Replace your changes to alpha?")
            onAllNodesWithText("Update").onLast().performClick()
            waitUntil { !state.busy && state.library!!.skills.first { it.id == "alpha" }.description == "Newer" }
            waitFor("Everything is up to date")
            assertTrue((bin / "alpha").exists())
        }
    }

    /** Only runs by hand: SKIL_HOME points at a copy of a real home folder. */
    @Test fun screenshots() {
        val root = System.getenv("SKIL_HOME")?.let(::Path) ?: return
        if (System.getenv("SKIL_ONLINE") != null) android = AndroidCli { "" }
        app(root = root) {
            waitUntil(timeoutMillis = 20_000) { state.updateCheck != null && !state.checking }
            shot("1-health")
            state.select("Agents/mole"); shot("2-overview-linked")
            state.select("Agents/android-cli"); shot("3-overview-copy")
            state.select("Claude/grill-me"); shot("4-claude-only")
            state.select("Agents/qmd"); state.show(Tab.Files)
            waitUntil { state.file?.text != null }
            waitFor("Query Markdown Documents"); shot("5-files")
            state.edit("SKILL.md")
            waitUntil { state.file?.draft != null }
            // Once in the editor, once in its preview.
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Typical loop:", substring = true).fetchSemanticsNodes().size == 2 }
            shot("6-editor")
            state.discardDraft()
            state.startAdding(); shot("7-add")
        }
        app(dark = true, root = root) {
            state.select("Agents/play-policy-insights"); shot("8-dark-overview")
            state.select("Agents/adaptive"); state.show(Tab.Files)
            waitUntil { state.file?.text != null }
            Thread.sleep(500); shot("10-tree-deep")
            state.select("Agents/navigation-3")
            waitUntil { state.file?.text != null }
            state.openFile(state.selected!!.files.first { it.path.endsWith(".kt") || it.path.endsWith(".kts") || it.path.endsWith(".md") && it.path != SKILL_FILE }.path)
            waitUntil { state.file?.text != null }
            Thread.sleep(500); shot("11-dark-doc")
            state.select("Agents/play-policy-insights")
            waitUntil { state.file?.text != null }
            waitFor(state.file!!.text!!.lines().first { it.startsWith("# ") }.drop(2)); shot("9-dark-files")
        }
    }
}
