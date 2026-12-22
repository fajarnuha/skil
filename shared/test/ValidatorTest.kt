package com.fajarnuha.skil

import com.fajarnuha.skil.model.*
import kotlin.test.*

class ValidatorTest {
    private val good = Frontmatter(name = "my-skill", description = "Does things", keys = setOf("name", "description"), present = true)

    private fun titles(
        fm: Frontmatter = good, link: ClaudeLink = ClaudeLink.Linked(), home: Agent = Agent.Agents,
        hasFile: Boolean = true, lines: Int = 10, missing: List<String> = emptyList(),
    ) = Validator.validate("my-skill", home, hasFile, fm, lines, missing, link).map { it.severity to it.title }

    @Test fun `a linked spec-compliant skill has no issues`() = assertEquals(emptyList(), titles())

    @Test fun `names follow the spec`() {
        listOf("a", "a-b", "a1-2b", "a".repeat(64)).forEach { assertTrue(Validator.isValidName(it), it) }
        listOf("", "A", "a--b", "-a", "a-", "a_b", "../x", "a/b", "a".repeat(65)).forEach { assertFalse(Validator.isValidName(it), it) }
    }

    @Test fun `content problems are reported`() {
        assertEquals(listOf(Severity.Error to "SKILL.md is missing"), titles(hasFile = false))
        assertEquals(listOf(Severity.Error to "No frontmatter"), titles(Frontmatter()))
        assertEquals(listOf(Severity.Error to "Name is missing"), titles(good.copy(name = null)))
        assertEquals(listOf(Severity.Warning to "Name doesn't match the folder"), titles(good.copy(name = "other")))
        assertEquals(listOf(Severity.Error to "Description is missing"), titles(good.copy(description = " ")))
        assertEquals(listOf(Severity.Warning to "Description is too long"), titles(good.copy(description = "x".repeat(1025))))
        assertEquals(listOf(Severity.Info to "Unrecognized frontmatter"), titles(good.copy(keys = good.keys + "nope")))
        assertEquals(listOf(Severity.Warning to "SKILL.md links to missing files"), titles(missing = listOf("a.md")))
    }

    @Test fun `claude state decides severity`() {
        assertEquals(listOf(Severity.Info to "Separate copy"), titles(link = ClaudeLink.Copy(emptyList())))
        assertEquals(listOf(Severity.Warning to "Copy is out of sync"), titles(link = ClaudeLink.Copy(listOf("SKILL.md"))))
        assertEquals(listOf(Severity.Warning to "Not available in Claude"), titles(link = ClaudeLink.Missing))
        assertEquals(listOf(Severity.Error to "Broken symlink"), titles(link = ClaudeLink.Broken("/x")))
        assertEquals(listOf(Severity.Error to "Broken symlink"), titles(link = ClaudeLink.Broken("/x"), home = Agent.Claude, hasFile = false))
    }

    @Test fun `links are collected from prose only`() {
        val md = """
            [a](references/a.md) [b](b.md#part "title") ![img](pic.png) [web](https://x.dev/y.md) [top](#top) [abs](/etc/x)
            `[code](nope.md)`
            ```md
            [fenced](nope.md)
            ```
            [Code](input = Node) [after](c.md 'title')
        """.trimIndent()
        assertEquals(listOf("references/a.md", "b.md", "c.md"), relativeLinks(md))
    }

    @Test fun `relative links resolve inside the skill`() {
        assertEquals("references/b.md", resolveRelative("references/a.md", "./b.md#x"))
        assertEquals("SKILL.md", resolveRelative("references/a.md", "../SKILL.md"))
        assertNull(resolveRelative("SKILL.md", "../../other"))
    }
}
