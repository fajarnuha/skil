package com.fajarnuha.skil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fajarnuha.skil.model.resolveRelative
import com.fajarnuha.skil.model.splitFrontmatter
import com.mikepenz.markdown.compose.LazyMarkdownSuccess
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBackground
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.material.MarkdownBasicText
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.elements.MarkdownCheckBox
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState

/** Renders [text]. Links to other files of the skill go to [onOpenFile], web links to the browser. */
@Composable
fun MarkdownView(text: String, path: String, onOpenFile: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Skil.colors
    val (frontmatter, body) = remember(text) { splitFrontmatter(text) }
    val browser = LocalUriHandler.current
    val links = remember(path, onOpenFile, browser) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (uri.startsWith("https://") || uri.startsWith("http://") || uri.startsWith("mailto:")) browser.openUri(uri)
                else if (!uri.startsWith("#") && ":" !in uri.substringBefore('/')) resolveRelative(path, uri)?.let(onOpenFile)
            }
        }
    }
    val read = Skil.body.copy(fontSize = 14.sp, lineHeight = 22.sp, color = c.text)
    fun heading(size: Int, line: Int) = read.copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight.SemiBold)

    Column(modifier) {
        if (!frontmatter.isNullOrBlank()) FrontmatterBlock(frontmatter)
        CompositionLocalProvider(LocalUriHandler provides links) {
            SelectionContainer(Modifier.weight(1f)) {
                Markdown(
                    rememberMarkdownState(body, retainState = true),
                    colors = markdownColor(text = c.text, codeBackground = c.sunken, inlineCodeBackground = c.text.copy(alpha = 0.07f), dividerColor = c.line, tableBackground = c.sunken),
                    typography = markdownTypography(
                        h1 = heading(24, 32), h2 = heading(19, 28), h3 = heading(16, 24), h4 = heading(14, 22), h5 = heading(14, 22), h6 = heading(14, 22),
                        text = read, code = Skil.mono.copy(color = c.text), inlineCode = read.copy(fontFamily = Skil.mono.fontFamily, fontSize = 12.5.sp),
                        quote = read.copy(color = c.muted), paragraph = read, ordered = read, bullet = read, list = read, table = Skil.body,
                        textLink = TextLinkStyles(style = read.copy(color = c.accent).toSpanStyle()),
                    ),
                    padding = markdownPadding(block = 5.dp, listItemTop = 2.dp, listItemBottom = 2.dp, codeBlock = PaddingValues(12.dp)),
                    dimens = markdownDimens(tableCellPadding = 10.dp, tableCellWidth = 180.dp),
                    components = markdownComponents(
                        checkbox = { MarkdownCheckBox(it.content, it.node, it.typography.text) },
                        codeFence = { MarkdownCodeFence(it.content, it.node, it.typography.code) { code, language, style -> CodeBlock(code, language, style) } },
                    ),
                    success = { state, components, m ->
                        LazyMarkdownSuccess(state, components, m.fillMaxSize(), PaddingValues(horizontal = 24.dp, vertical = 16.dp))
                    },
                    modifier = Modifier.widthIn(max = 820.dp).fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun CodeBlock(code: String, language: String?, style: TextStyle) {
    MarkdownCodeBackground(Skil.colors.sunken, Modifier.fillMaxWidth().padding(vertical = 8.dp), Corner, language = language, code = code) {
        MarkdownBasicText(rememberHighlighted(code, language), style = style, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
    }
}

@Composable
private fun FrontmatterBlock(yaml: String) {
    val c = Skil.colors
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp).widthIn(max = 772.dp).fillMaxWidth().clip(Corner).background(c.sunken).border(1.dp, c.line, Corner)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.ChevronRight, if (open) "Collapse" else "Expand", Modifier.size(14.dp).rotate(if (open) 90f else 0f), tint = c.muted)
            Text("Frontmatter", style = Skil.label, color = c.muted)
        }
        if (open) CodeView(yaml, "yaml", Modifier.fillMaxWidth().heightIn(max = 260.dp))
    }
}
