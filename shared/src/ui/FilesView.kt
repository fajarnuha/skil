package com.fajarnuha.skil.ui

import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fajarnuha.skil.model.FileContent
import com.fajarnuha.skil.model.Skill
import com.fajarnuha.skil.model.SkillFile
import com.fajarnuha.skil.model.TreeRow
import com.fajarnuha.skil.model.fileTree
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.awt.Cursor

private enum class Mode { Preview, Source }

@Composable
fun FilesView(state: AppState, skill: Skill) {
    val file = state.file
    if (file == null) {
        Notice("This skill has no files.")
        return
    }
    var mode by remember { mutableStateOf(Mode.Preview) }
    val markdown = SkillFile(file.path, 0).isMarkdown
    // Kept here so folders stay collapsed while the editor hides the list.
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    // Opening a file, also through a link, reveals it.
    LaunchedEffect(file.path) { collapsed = collapsed.filterNot { file.path.startsWith("$it/") }.toSet() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Limited here too, since the window can shrink after the width was chosen.
        val widths = MIN_TREE_WIDTH..(maxWidth - MIN_VIEWER_WIDTH).coerceAtLeast(MIN_TREE_WIDTH)
        val treeWidth = state.treeWidth.coerceIn(widths)
        Row {
            // The editor needs the width for its side-by-side preview.
            if (file.draft == null && skill.files.size > 1) {
                FileList(
                    skill, file.path, state::openFile, collapsed,
                    onToggle = { collapsed = if (it in collapsed) collapsed - it else collapsed + it }, Modifier.width(treeWidth).fillMaxHeight(),
                )
                ResizeHandle("Resize file list", treeWidth, { state.treeWidth = it.coerceIn(widths) })
            }
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(file.path.substringAfterLast('/') + if (file.dirty) " (edited)" else "", style = Skil.label, maxLines = 1)
                    Text(file.path.substringBeforeLast('/', ""), Modifier.weight(1f), style = Skil.small, color = Skil.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (file.draft != null) {
                        ActionButton("Cancel", { state.guarded(state::discardDraft) })
                        ActionButton("Save", { state.save() }, kind = ButtonKind.Primary, enabled = file.dirty && !state.busy)
                    } else {
                        if (markdown && file.text != null) Segmented(Mode.entries, mode, { it.name }, { mode = it })
                        if (file.text != null) ActionButton("Edit", { state.edit(file.path) }, icon = Icons.Pencil)
                    }
                }
                Divider()
                when (val content = file.content) {
                    null -> Unit
                    is FileContent.Unsupported -> Notice(content.reason) { ActionButton("Show in Finder", { state.reveal(skill, file.path) }) }
                    is FileContent.Text -> when {
                        file.draft != null -> key(file.draft) { Editor(file.path, file.draft, markdown) }
                        markdown && mode == Mode.Preview -> key(file.path) { MarkdownView(content.text, file.path, state::openLinked, Modifier.fillMaxSize()) }
                        else -> key(file.path) { CodeView(content.text, file.path.substringAfterLast('.', ""), Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}

private val MIN_TREE_WIDTH = 140.dp
private val MIN_VIEWER_WIDTH = 380.dp

/** A one pixel line that can be dragged from a few pixels on either side. */
@Composable
private fun ResizeHandle(label: String, width: Dp, onResize: (Dp) -> Unit) {
    val c = Skil.colors
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val current by rememberUpdatedState(width)
    val resize by rememberUpdatedState(onResize)
    // Follows the pointer past the limits, so the line only moves again once the pointer is back at it.
    var wanted by remember { mutableStateOf(width) }
    val drag = rememberDraggableState { delta ->
        wanted += with(density) { delta.toDp() }
        resize(wanted)
    }
    // Above the viewer, which would otherwise take the pointer on its side of the line.
    Box(Modifier.zIndex(1f).width(1.dp).fillMaxHeight().background(if (hovered || dragged) c.accent else c.line)) {
        Box(
            Modifier.requiredWidth(9.dp).fillMaxHeight().hoverable(interaction).pointerHoverIcon(PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)))
                .draggable(drag, Orientation.Horizontal, interactionSource = interaction, onDragStarted = { wanted = current })
                .semantics { contentDescription = label },
        )
    }
}

private fun AppState.openLinked(path: String) {
    val files = selected?.files.orEmpty()
    val target = files.find { it.path == path } ?: files.find { it.path == "$path/SKILL.md" || it.path == "$path/README.md" }
    if (target != null) openFile(target.path) else message = Message("$path isn't in this skill.", isError = true)
}

@Composable
private fun FileList(skill: Skill, current: String, onOpen: (String) -> Unit, collapsed: Set<String>, onToggle: (String) -> Unit, modifier: Modifier) {
    val rows = remember(skill.files, collapsed) { fileTree(skill.files, collapsed) }
    val listState = rememberLazyListState()
    LaunchedEffect(current) {
        val index = rows.indexOfFirst { it.path == current }
        val shown = listState.layoutInfo.visibleItemsInfo
        if (index >= 0 && shown.isNotEmpty() && (index <= shown.first().index || index >= shown.last().index)) listState.animateScrollToItem((index - 3).coerceAtLeast(0))
    }
    // A lazy list only knows the rows on screen, so its width is measured from all of them.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val contentWidth = remember(rows, density) {
        rows.maxOfOrNull { row -> treeIndent(row) + TREE_ICONS + with(density) { measurer.measure(row.name, Skil.body, maxLines = 1).size.width.toDp() } + TREE_END } ?: 0.dp
    } + TREE_PADDING * 2
    val sideways = rememberScrollState()
    BoxWithConstraints(modifier) {
        val scrolls = contentWidth > maxWidth
        val listWidth = maxOf(contentWidth, maxWidth)
        Box(Modifier.fillMaxSize().horizontalScroll(sideways)) {
            LazyColumn(
                Modifier.width(listWidth).fillMaxHeight().testTag("file-tree"), listState,
                contentPadding = PaddingValues(start = TREE_PADDING, end = TREE_PADDING, top = TREE_PADDING, bottom = if (scrolls) 18.dp else TREE_PADDING),
            ) {
                items(rows, key = { it.path }) { row ->
                    val line = @Composable {
                        if (row.file == null) TreeLine(row, Modifier.clickable { onToggle(row.path) }, open = row.path !in collapsed)
                        else TreeLine(row, Modifier.background(if (row.path == current) Skil.colors.selection else Color.Transparent).selectable(row.path == current) { onOpen(row.path) })
                    }
                    // Names can reach past the edge, so hovering shows the whole path.
                    if ('/' in row.path) Hint(row.path, line) else line()
                }
            }
        }
        if (scrolls) {
            val c = Skil.colors
            HorizontalScrollbar(
                rememberScrollbarAdapter(sideways), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
                style = LocalScrollbarStyle.current.copy(thickness = 7.dp, unhoverColor = c.text.copy(alpha = 0.2f), hoverColor = c.text.copy(alpha = 0.45f)),
            )
        }
    }
}

private val TREE_PADDING = 8.dp
private val TREE_GAP = 5.dp
private val TREE_CHEVRON = 12.dp
private val TREE_ICON = 14.dp
/** Everything between the indent and the name. */
private val TREE_ICONS = TREE_CHEVRON + TREE_GAP + TREE_ICON + TREE_GAP
/** Space after the name, with a little extra so rounding never cuts it. */
private val TREE_END = 10.dp

private fun treeIndent(row: TreeRow) = 4.dp + 14.dp * row.depth

@Composable
private fun TreeLine(row: TreeRow, action: Modifier, open: Boolean = false) {
    val c = Skil.colors
    Row(
        Modifier.fillMaxWidth().height(28.dp).clip(Corner).then(action).padding(start = treeIndent(row)),
        horizontalArrangement = Arrangement.spacedBy(TREE_GAP), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.file == null) Icon(Icons.ChevronRight, if (open) "Collapse" else "Expand", Modifier.size(TREE_CHEVRON).rotate(if (open) 90f else 0f), tint = c.faint)
        else Spacer(Modifier.width(TREE_CHEVRON))
        val icon = if (row.file == null) Icons.Folder else if (row.file.isMarkdown) Icons.PageText else Icons.Page
        Icon(icon, null, Modifier.size(TREE_ICON), tint = c.muted)
        Text(row.name, style = Skil.body, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Editor(path: String, draft: TextFieldState, markdown: Boolean) {
    val c = Skil.colors
    val focus = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Inside, because this content is composed later than the function around it.
        LaunchedEffect(Unit) { focus.requestFocus() }
        val sideBySide = markdown && maxWidth > 760.dp
        Row {
            BasicTextField(
                draft, Modifier.weight(1f).fillMaxHeight().focusRequester(focus),
                textStyle = Skil.mono.copy(color = c.text), cursorBrush = SolidColor(c.accent),
                decorator = { Box(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) { it() } },
            )
            if (sideBySide) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                // Reparsing on every key press makes long files lag, so the preview waits for a pause.
                val settled by produceState(draft.text.toString(), draft) {
                    snapshotFlow { draft.text.toString() }.collectLatest {
                        delay(250)
                        value = it
                    }
                }
                MarkdownView(settled, path, onOpenFile = {}, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
fun CodeView(text: String, language: String?, modifier: Modifier = Modifier) {
    val c = Skil.colors
    val code = rememberHighlighted(text, language)
    // Each line is its own text, which by default trims the line height.
    val style = Skil.mono.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
    // Start of each line, and the end of the text after them.
    val starts = remember(text) {
        val end = text.removeSuffix("\n").length
        listOf(0) + (0..<end).filter { text[it] == '\n' }.map { it + 1 } + (end + 1)
    }
    SelectionContainer(modifier) {
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
            items(starts.size - 1) { index ->
                val line = remember(code, index) { code.subSequence(starts[index], starts[index + 1] - 1) }
                Row(Modifier.padding(end = 16.dp)) {
                    DisableSelection { Text("${index + 1}", Modifier.width(44.dp).padding(end = 12.dp), style = style, color = c.faint, textAlign = TextAlign.End) }
                    Text(line, style = style)
                }
            }
        }
    }
}

@Composable
fun Notice(text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(text, color = Skil.colors.muted)
        action()
    }
}
