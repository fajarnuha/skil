package com.fajarnuha.skil.model

/** Splits a leading `---` block from the body. The first value is null when there is none. */
fun splitFrontmatter(text: String): Pair<String?, String> {
    val lines = text.removePrefix("\uFEFF").lines()
    if (lines.firstOrNull()?.trimEnd() != "---") return null to text
    val end = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" } ?: return null to text
    return lines.subList(1, end).joinToString("\n") to lines.drop(end + 1).joinToString("\n").trimStart('\n')
}

// Only a quoted title may follow the target, so code like [Foo](input = Bar) isn't taken for a link.
private val LINK = Regex("""(?<!!)\[[^\]]*]\(\s*<?([^)\s>]+)>?(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)""")
private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

/** Relative file targets linked from [markdown], ignoring code blocks and inline code. */
fun relativeLinks(markdown: String): List<String> {
    var fence: String? = null
    val prose = markdown.lineSequence().filter { line ->
        val start = line.trimStart()
        val open = fence
        if (open != null) {
            if (start.startsWith(open)) fence = null
            false
        } else {
            fence = Regex("^(`{3,}|~{3,})").find(start)?.value
            fence == null
        }
    }.joinToString("\n").replace(Regex("`[^`\n]*`"), "")
    return LINK.findAll(prose).map { it.groupValues[1].substringBefore('#').substringBefore('?') }
        .filter { it.isNotEmpty() && !it.startsWith("/") && !SCHEME.containsMatchIn(it) }
        .distinct().toList()
}

/** Resolves [link] against the file [from]; null when it leaves the skill folder. */
fun resolveRelative(from: String, link: String): String? {
    val parts = from.split('/').dropLast(1).toMutableList()
    for (part in link.substringBefore('#').substringBefore('?').split('/')) when (part) {
        "", "." -> Unit
        ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
        else -> parts += part
    }
    return parts.joinToString("/").ifEmpty { null }
}
