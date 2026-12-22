package com.fajarnuha.skil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.SKILL_FILE
import com.fajarnuha.skil.model.Skill
import com.fajarnuha.skil.ui.*
import kotlinx.coroutines.delay

@Composable
fun App(state: AppState, searchFocus: FocusRequester = remember { FocusRequester() }, version: String? = null) {
    val c = Skil.colors
    // Agents and other tools change these folders too, so look again whenever the window comes back.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (state.library == null) state.start() else if (focused) state.refresh() }

    CompositionLocalProvider(LocalContentColor provides c.text) {
        Box(Modifier.fillMaxSize().background(c.canvas)) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(state, searchFocus, version, Modifier.width(300.dp).fillMaxHeight())
                Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val library = state.library
                    val skill = state.selected
                    when {
                        library == null -> Unit
                        skill != null -> key(skill.key) { Viewer(state, skill) }
                        else -> Health(state, library)
                    }
                }
            }
            Toast(state, Modifier.align(Alignment.BottomCenter).padding(24.dp))
            Dialogs(state)
        }
    }
}

@Composable
private fun Viewer(state: AppState, skill: Skill) {
    val c = Skil.colors
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = TitleBarHeight), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Text(skill.id, Modifier.weight(1f), style = Skil.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (skill in state.updates && state.file?.draft == null) UpdateButton(state, skill)
            if (skill.hasSkillFile && state.file?.draft == null && state.tab == Tab.Overview) ActionButton("Edit", { state.edit() }, icon = Icons.Pencil)
            ActionButton("Show in Finder", { state.reveal(skill) }, icon = Icons.Folder)
            IconAction(Icons.Trash, "Remove skill", { state.guarded { state.dialog = Dialog.Remove(skill) } }, tint = c.bad, enabled = !state.busy)
        }
        Segmented(
            Tab.entries, state.tab, { if (it == Tab.Files) "Files (${skill.files.size})" else it.label }, state::show,
            Modifier.padding(start = 28.dp, top = 12.dp, bottom = 14.dp),
        )
        Divider()
        when (state.tab) {
            Tab.Overview -> Overview(state, skill)
            Tab.Files -> FilesView(state, skill)
        }
    }
}

@Composable
private fun Toast(state: AppState, modifier: Modifier) {
    val message = state.message ?: return
    val c = Skil.colors
    LaunchedEffect(message) {
        // Errors stay until dismissed.
        if (!message.isError) {
            delay(3500)
            if (state.message == message) state.message = null
        }
    }
    Row(
        modifier.widthIn(max = 560.dp).clip(Corner).background(c.text).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Text(message.text, Modifier.weight(1f, fill = false), color = c.canvas)
        IconAction(Icons.Close, "Dismiss", { state.message = null }, tint = c.canvas)
    }
}

/** Window-wide shortcuts. Returns true when the key was used. */
fun AppState.handleShortcut(event: KeyEvent, searchFocus: FocusRequester): Boolean {
    if (event.type != KeyEventType.KeyDown || !(event.isMetaPressed || event.isCtrlPressed) || dialog != null) return false
    when (event.key) {
        Key.F -> searchFocus.requestFocus()
        Key.N -> startAdding()
        Key.R -> refresh()
        Key.S -> if (file?.dirty == true) save() else return false
        Key.E -> if (selected?.hasSkillFile == true) edit(file?.path ?: SKILL_FILE) else return false
        else -> return false
    }
    return true
}
