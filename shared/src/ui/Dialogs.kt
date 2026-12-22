package com.fajarnuha.skil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.*
import kotlinx.coroutines.launch

@Composable
fun Dialogs(state: AppState) {
    when (val dialog = state.dialog) {
        null -> Unit
        Dialog.Add -> AddDialog(state)
        is Dialog.Remove -> RemoveDialog(state, dialog.skill)
        is Dialog.ReplaceCopy -> {
            val differing = (dialog.skill.claude as? ClaudeLink.Copy)?.differing.orEmpty()
            Confirm(
                state, "Replace Claude's copy with a symlink?",
                "Claude's copy of ${dialog.skill.id} goes to the Trash and Claude uses the .agents version instead." +
                    if (differing.isEmpty()) "" else "\n\nThe two differ in ${differing.size} ${if (differing.size == 1) "file" else "files"}: ${differing.take(5).joinToString(", ")}${if (differing.size > 5) "…" else ""}",
                "Replace",
            ) { state.replaceCopies(listOf(dialog.skill)) }
        }
        is Dialog.LinkAllCopies -> Confirm(
            state, "Replace ${dialog.skills.size} ${if (dialog.skills.size == 1) "copy" else "copies"} with symlinks?",
            "The copies in ~/.claude/skills go to the Trash and Claude uses the .agents versions, which are identical.",
            "Replace",
        ) { state.replaceCopies(dialog.skills) }
        is Dialog.Update -> {
            val edited = dialog.skills.filter { it.hasLocalEdits }
            Confirm(
                state, if (dialog.skills.size == 1) "Replace your changes to ${edited.single().id}?" else "Update ${dialog.skills.size} skills?",
                (if (dialog.skills.size == 1) "This skill was" else "${edited.joinToString(", ") { it.id }} ${if (edited.size == 1) "was" else "were"}") +
                    " edited after it was installed. Updating replaces those edits, and the edited version goes to the Trash.",
                "Update",
            ) { state.update(dialog.skills) }
        }
        is Dialog.Unsaved -> Frame("Save your changes?", { state.dialog = null }, "${state.file?.path} has edits that haven't been saved.") {
            ActionButton("Discard", { state.dialog = null; state.discardDraft(); dialog.proceed() })
            Spacer(Modifier.weight(1f))
            ActionButton("Keep editing", { state.dialog = null })
            ActionButton("Save", { state.dialog = null; state.save(then = dialog.proceed) }, kind = ButtonKind.Primary)
        }
        Dialog.Conflict -> Frame("The file changed on disk", { state.dialog = null }, "Something else edited ${state.file?.path} after you opened it. Saving now replaces that version.") {
            ActionButton("Use disk version", state::reloadFile)
            Spacer(Modifier.weight(1f))
            ActionButton("Keep editing", { state.dialog = null })
            ActionButton("Overwrite", { state.save(overwrite = true) }, kind = ButtonKind.Danger, enabled = !state.busy)
        }
    }
}

@Composable
private fun RemoveDialog(state: AppState, skill: Skill) {
    var alsoCopy by remember { mutableStateOf(true) }
    val copy = skill.home == Agent.Agents && skill.claude is ClaudeLink.Copy
    val isLink = skill.linkTarget != null
    Frame(
        "Remove ${skill.id}?", { state.dialog = null },
        when {
            isLink -> "Only the symlink is deleted. The files in ${skill.linkTarget} stay."
            skill.claude is ClaudeLink.Linked -> "The folder goes to the Trash and its symlink in Claude is removed."
            else -> "The folder goes to the Trash."
        },
        extra = { if (copy) CheckRow("Also remove Claude's copy", alsoCopy, { alsoCopy = it }, detail = "Otherwise the skill stays in ~/.claude/skills.") },
    ) {
        Spacer(Modifier.weight(1f))
        ActionButton("Cancel", { state.dialog = null })
        ActionButton("Remove", { state.remove(skill, alsoClaudeCopy = copy && alsoCopy) }, kind = ButtonKind.Danger, enabled = !state.busy)
    }
}

private enum class AddMode(val label: String) { Install("From GitHub or folder"), Create("New skill") }

@Composable
private fun AddDialog(state: AppState) {
    var mode by remember { mutableStateOf(AddMode.Install) }
    val input = rememberTextFieldState()
    val nameField = rememberTextFieldState()
    val descriptionField = rememberTextFieldState()
    val name = nameField.text.toString()
    val description = descriptionField.text.toString()
    var link by remember { mutableStateOf(true) }
    val source = state.source
    val picked = remember(source) { mutableStateListOf<Candidate>().apply { source?.candidates?.singleOrNull()?.takeUnless { it.alreadyInstalled }?.let(::add) } }
    val scope = rememberCoroutineScope()
    val c = Skil.colors
    // Closing mid-install would delete the download while it is being copied.
    val installing = state.busy && source != null

    Frame(
        "Add skill", { if (!installing) state.cancelAdding() }, null, width = 540,
        extra = {
            if (source == null) Segmented(AddMode.entries, mode, { it.label }, { if (!state.busy) { mode = it; state.addError = null } }, Modifier.fillMaxWidth(), fill = true)
            when {
                mode == AddMode.Create -> {
                    Labeled("Name", Validator.nameProblem(name)) { Field(nameField, "release-notes", Modifier.fillMaxWidth()) }
                    Labeled("Description", if (description.length > 1024) "Descriptions can be at most 1,024 characters." else null) {
                        Field(descriptionField, "What it does and when an agent should use it", Modifier.fillMaxWidth(), singleLine = false, minHeight = 84.dp)
                    }
                }
                source == null -> Labeled("Source", null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Field(input, "owner/repo, git URL or folder path", Modifier.weight(1f), enabled = !state.busy)
                        ActionButton("Choose folder", {
                            scope.launch {
                                state.chooseFolder()?.let {
                                    input.setTextAndPlaceCursorAtEnd(it)
                                    state.fetch(it)
                                }
                            }
                        }, enabled = !state.busy)
                    }
                }
                else -> {
                    val available = source.candidates.filterNot { it.alreadyInstalled }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${source.candidates.size} ${if (source.candidates.size == 1) "skill" else "skills"} in ${source.label}", Modifier.weight(1f), color = c.muted)
                        if (available.size > 1) {
                            val all = picked.size == available.size
                            ActionButton(if (all) "Select none" else "Select all", { picked.clear(); if (!all) picked.addAll(available) })
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(Corner).border(1.dp, c.line, Corner), contentPadding = PaddingValues(4.dp)) {
                        items(source.candidates, key = { it.name }) { item ->
                            CheckRow(
                                item.name, item in picked, { if (it) picked.add(item) else picked.remove(item) },
                                detail = if (item.alreadyInstalled) "Already in .agents" else item.description, enabled = !item.alreadyInstalled && !installing,
                            )
                        }
                    }
                }
            }
            if (mode == AddMode.Create || source != null) CheckRow("Link to Claude", link, { link = it }, detail = "Adds a symlink in ~/.claude/skills.")
            state.addError?.let { Text(it, color = c.bad) }
        },
    ) {
        if (state.busy) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(if (source == null && mode == AddMode.Install) "Looking for skills…" else "Adding…", color = c.muted)
        } else if (source != null) ActionButton("Back", { state.cancelAdding(close = false) })
        Spacer(Modifier.weight(1f))
        ActionButton("Cancel", { state.cancelAdding() }, enabled = !installing)
        when {
            mode == AddMode.Create -> ActionButton(
                "Create", { state.create(name, description, link) }, kind = ButtonKind.Primary,
                enabled = !state.busy && Validator.isValidName(name) && description.trim().length in 1..1024,
            )
            source == null -> ActionButton("Find skills", { state.fetch(input.text.toString()) }, kind = ButtonKind.Primary, enabled = !state.busy && input.text.isNotBlank())
            else -> ActionButton(
                if (picked.size > 1) "Add ${picked.size} skills" else "Add skill", { state.install(picked.toList(), link) },
                kind = ButtonKind.Primary, enabled = !state.busy && picked.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun Labeled(label: String, problem: String?, field: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Skil.label)
        field()
        if (problem != null) Text(problem, style = Skil.small, color = Skil.colors.bad)
    }
}

@Composable
private fun Confirm(state: AppState, title: String, text: String, action: String, onConfirm: () -> Unit) {
    Frame(title, { state.dialog = null }, text) {
        Spacer(Modifier.weight(1f))
        ActionButton("Cancel", { state.dialog = null })
        ActionButton(action, onConfirm, kind = ButtonKind.Primary, enabled = !state.busy)
    }
}

@Composable
private fun Frame(
    title: String,
    onDismiss: () -> Unit,
    text: String?,
    width: Int = 440,
    extra: @Composable ColumnScope.() -> Unit = {},
    buttons: @Composable RowScope.() -> Unit,
) {
    val c = Skil.colors
    val shape = RoundedCornerShape(12.dp)
    androidx.compose.ui.window.Dialog(onDismiss, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(width.dp).clip(shape).background(c.canvas).border(1.dp, c.line, shape).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = Skil.heading.copy(fontSize = Skil.title.fontSize * 0.75f))
            if (text != null) Text(text, color = c.muted)
            extra()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content = buttons)
        }
    }
}
