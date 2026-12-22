package com.fajarnuha.skil

import androidx.compose.ui.graphics.Color
import com.fajarnuha.skil.model.SkillFile
import com.fajarnuha.skil.model.fileTree
import com.fajarnuha.skil.ui.SyntaxColors
import com.fajarnuha.skil.ui.highlight
import kotlin.test.*

class HighlightingTest {
    private val colors = SyntaxColors(keyword = Color.Red, string = Color.Green, number = Color.Blue, comment = Color.Gray, annotation = Color.Yellow)

    /** Color of the first character of [part]. */
    private fun colorOf(code: String, language: String, part: String): Color? {
        val at = code.indexOf(part).also { check(it >= 0) }
        val result = highlight(code, language, colors)
        assertEquals(code, result.text)
        assertTrue(result.spanStyles.zipWithNext().all { (a, b) -> a.end <= b.start }, "spans overlap")
        return result.spanStyles.singleOrNull { at >= it.start && at < it.end }?.item?.color
    }

    @Test fun `aliases use the right language`() {
        listOf("kotlin", "kt", "Kotlin", "kotlin {3}").forEach { assertEquals(Color.Red, colorOf("val x = 1", it, "val"), it) }
        assertEquals(Color.Gray, colorOf("ls -a # all", "bash", "# all"))
        assertEquals(Color.Blue, colorOf("val x = 42", "kotlin", "42"))
        assertEquals(Color.Gray, colorOf("x() // API 30 only", "kotlin", "30"))
    }

    @Test fun `urls are not comments`() {
        val kotlin = "val a = \"https://x.dev/a\" // why\nval b = \"two\""
        assertEquals(Color.Green, colorOf(kotlin, "kotlin", "https"))
        assertEquals(Color.Green, colorOf(kotlin, "kotlin", "//x.dev"))
        assertEquals(Color.Gray, colorOf(kotlin, "kotlin", "// why"))
        assertEquals(Color.Red, colorOf(kotlin, "kotlin", "val b"))
        assertEquals(Color.Green, colorOf(kotlin, "kotlin", "two"))
        assertNull(colorOf("curl https://x.dev/a#b", "bash", "#b"))
        assertEquals(Color.Green, colorOf("type = \"image/*\"\nx = \"b\" /* c */", "kotlin", "b\" /*"))
    }

    @Test fun `xml colors tags, values and comments`() {
        val xml = "<!-- a \"note\" -->\n<View xmlns:android=\"http://schemas.android.com/apk\" android:color=\"#fff\">for</View>"
        assertEquals(Color.Gray, colorOf(xml, "xml", "note"))
        assertEquals(Color.Red, colorOf(xml, "xml", "<View"))
        assertEquals(Color.Green, colorOf(xml, "xml", "schemas"))
        assertEquals(Color.Green, colorOf(xml, "xml", "#fff"))
        assertNull(colorOf(xml, "xml", "for<"))
    }

    @Test fun `unknown languages stay plain`() {
        listOf("text", "", "mermaid").forEach { assertTrue(highlight("for x in \"y\" // z", it, colors).spanStyles.isEmpty(), it) }
        assertTrue(highlight("val x", null, colors).spanStyles.isEmpty())
    }

    private fun tree(vararg paths: String, collapsed: Set<String> = emptySet()) =
        fileTree(paths.map { SkillFile(it, 1) }, collapsed).map { "  ".repeat(it.depth) + it.name + if (it.file == null) "/" else "" }

    @Test fun `files are shown as a tree with merged folders`() {
        val paths = arrayOf("LICENSE", "SKILL.md", "a.md", "references/android/ui/x.md", "references/android/ui/deep/er/y.md", "references/android/z.md", "scripts/run.sh")
        assertEquals(
            listOf("SKILL.md", "references/android/", "  ui/", "    deep/er/", "      y.md", "    x.md", "  z.md", "scripts/", "  run.sh", "a.md", "LICENSE"),
            tree(*paths),
        )
        assertEquals(listOf("SKILL.md", "references/android/", "scripts/", "  run.sh", "a.md", "LICENSE"), tree(*paths, collapsed = setOf("references/android")))
        // Names that only share a prefix are different folders.
        assertEquals(listOf("a/", "  x", "ab/", "  y"), tree("a/x", "ab/y"))
    }
}
