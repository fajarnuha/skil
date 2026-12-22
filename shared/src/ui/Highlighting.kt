package com.fajarnuha.skil.ui

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.PhraseLocation
import dev.snipme.highlights.model.SyntaxLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class SyntaxColors(val keyword: Color, val string: Color, val number: Color, val comment: Color, val annotation: Color)

/** How the engine should read a language. [keywords] is null for data formats, which have none worth coloring. */
private class Grammar(val keywords: SyntaxLanguage?, val hashComments: Boolean = false, val slashComments: Boolean = !hashComments, val xml: Boolean = false)

private val GRAMMARS: Map<String, Grammar> = buildMap {
    fun put(grammar: Grammar, vararg names: String) = names.forEach { put(it, grammar) }
    put(Grammar(SyntaxLanguage.KOTLIN), "kotlin", "kt", "kts")
    put(Grammar(SyntaxLanguage.JAVA), "java", "groovy", "gradle")
    put(Grammar(SyntaxLanguage.SHELL, hashComments = true), "shell", "sh", "bash", "zsh", "console")
    put(Grammar(SyntaxLanguage.PYTHON, hashComments = true), "python", "py")
    put(Grammar(SyntaxLanguage.RUBY, hashComments = true), "ruby", "rb")
    put(Grammar(SyntaxLanguage.PERL, hashComments = true), "perl", "pl")
    put(Grammar(SyntaxLanguage.JAVASCRIPT), "javascript", "js", "jsx", "mjs", "cjs")
    put(Grammar(SyntaxLanguage.TYPESCRIPT), "typescript", "ts", "tsx")
    put(Grammar(SyntaxLanguage.C), "c", "h")
    put(Grammar(SyntaxLanguage.CPP), "cpp", "c++", "cc", "hpp")
    put(Grammar(SyntaxLanguage.CSHARP), "csharp", "c#", "cs")
    put(Grammar(SyntaxLanguage.GO), "go")
    put(Grammar(SyntaxLanguage.RUST), "rust", "rs")
    put(Grammar(SyntaxLanguage.SWIFT), "swift")
    put(Grammar(SyntaxLanguage.DART), "dart")
    put(Grammar(SyntaxLanguage.PHP), "php")
    put(Grammar(null), "json", "json5", "jsonc")
    put(Grammar(null, hashComments = true), "yaml", "yml", "toml", "properties", "ini", "proguard", "pro", "powershell", "ps1")
    put(Grammar(null, slashComments = false, xml = true), "xml", "html", "svg")
}

/** Longer code stays plain, because the engine's search gets slow. */
private const val MAX_LENGTH = 200_000

/** [code] with syntax colors, or unchanged when [language] (a fence label or file extension) isn't known. */
fun highlight(code: String, language: String?, colors: SyntaxColors): AnnotatedString {
    // Fences can carry more than the language, like ```kotlin {3,5}.
    val grammar = GRAMMARS[language?.trim()?.takeWhile { !it.isWhitespace() && it != '{' && it != ',' }?.lowercase()]
    if (grammar == null || code.length > MAX_LENGTH) return AnnotatedString(code)

    val found = Highlights.Builder().code(mask(code, grammar)).language(grammar.keywords ?: SyntaxLanguage.DEFAULT).build().getCodeStructure()
    // One color per character, because Compose doesn't reliably let the last of two overlapping spans win.
    val painted = arrayOfNulls<Color>(code.length)
    fun paint(places: Iterable<PhraseLocation>, color: Color) = places.forEach { (start, end) ->
        for (i in start.coerceAtLeast(0)..<end.coerceAtMost(code.length)) painted[i] = color
    }
    fun paint(pattern: Regex, color: Color) = paint(pattern.findAll(code).map { PhraseLocation(it.range.first, it.range.last + 1) }.asIterable(), color)

    // Later colors win, so strings and comments come last.
    if (grammar.keywords != null) {
        paint(found.keywords, colors.keyword)
        paint(found.annotations, colors.annotation)
    }
    if (grammar.xml) paint(XML_TAG, colors.keyword) else paint(found.literals, colors.number)
    // An unpaired quote would otherwise color everything up to the next one.
    paint(found.strings.filter { '\n' !in code.substring(it.start, it.end.coerceAtMost(code.length)) || code.startsWith("\"\"\"", it.start) }, colors.string)
    paint(found.comments + found.multilineComments, colors.comment)
    if (grammar.xml) paint(XML_COMMENT, colors.comment)

    return AnnotatedString.Builder(code).apply {
        var start = 0
        while (start < code.length) {
            var end = start + 1
            while (end < code.length && painted[end] == painted[start]) end++
            painted[start]?.let { addStyle(SpanStyle(color = it), start, end) }
            start = end
        }
    }.toAnnotatedString()
}

private val XML_TAG = Regex("""</?[\w.:-]+|/?>""")
private val XML_COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
private val APOSTROPHE = Regex("""(?<=\p{L})'(?=\p{L})""")

/**
 * The engine takes every `//`, `#` and `/ *` for a comment in every language, so a URL would grey out its line.
 * This blanks the ones that aren't comments. The length stays the same, so the positions found fit the original.
 */
private fun mask(code: String, grammar: Grammar): String {
    fun String.blank(pattern: Regex) = replace(pattern) { "_".repeat(it.value.length) }
    var masked = code.blank(URL_SLASHES).blank(GLOB)
    if (!grammar.slashComments) masked = masked.blank(SLASH_COMMENT)
    masked = masked.blank(if (grammar.hashComments) HASH_INSIDE_WORD else HASH)
    if (grammar.keywords == null) masked = masked.blank(APOSTROPHE)
    return masked
}

private val URL_SLASHES = Regex("""(?<=:)//""")
private val GLOB = Regex("""(?<=[\w"*])/\*""")
private val SLASH_COMMENT = Regex("""//|/\*|\*/""")
private val HASH = Regex("#")
private val HASH_INSIDE_WORD = Regex("""(?<=\S)#""")

/** Highlights in the background and shows plain text until that is done. */
@Composable
fun rememberHighlighted(code: String, language: String?): AnnotatedString {
    val colors = Skil.colors.syntax
    val result by produceState(AnnotatedString(code), code, language, colors) {
        value = withContext(Dispatchers.Default) { highlight(code, language, colors) }
    }
    // Right after an edit the state still holds the old code.
    return if (result.text == code) result else AnnotatedString(code)
}
