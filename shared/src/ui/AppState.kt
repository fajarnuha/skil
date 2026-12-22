package com.fajarnuha.skil.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Tab(val label: String) { Overview("Overview"), Files("Files") }
enum class Filter(val label: String) { All("All"), Attention("Issues"), Updates("Updates") }

sealed interface Dialog {
    data object Add : Dialog
    data class Remove(val skill: Skill) : Dialog
    data class ReplaceCopy(val skill: Skill) : Dialog
    data class LinkAllCopies(val skills: List<Skill>) : Dialog
    /** Asks first, because some of [skills] were edited here. */
    data class Update(val skills: List<Skill>) : Dialog
    data class Unsaved(val proceed: () -> Unit) : Dialog
    data object Conflict : Dialog
}

data class Message(val text: String, val isError: Boolean)

/** The file shown in the Files tab. [draft] is non-null while editing. */
data class OpenFile(val path: String, val content: FileContent? = null, val draft: TextFieldState? = null) {
    val text get() = (content as? FileContent.Text)?.text
    val dirty get() = draft != null && !draft.text.contentEquals(text)
}

@Stable
class AppState(private val repo: SkillRepository, private val scope: CoroutineScope) {
    var library by mutableStateOf<Library?>(null)
        private set
    var selectedKey by mutableStateOf<String?>(null)
        private set
    var tab by mutableStateOf(Tab.Overview)
        private set
    var file by mutableStateOf<OpenFile?>(null)
        private set
    val search = TextFieldState()
    val query get() = search.text.toString()
    var filter by mutableStateOf(Filter.All)
    /** Width of the file list in the Files tab, shared by all skills. */
    var treeWidth by mutableStateOf(256.dp)
    var dialog by mutableStateOf<Dialog?>(null)
    var message by mutableStateOf<Message?>(null)
    var busy by mutableStateOf(false)
        private set

    /** Last answer from the skills' sources, null until the first check. */
    var updateCheck by mutableStateOf<UpdateCheck?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    /** Skill being updated right now. */
    var updating by mutableStateOf<String?>(null)
        private set

    /** Fetched by the add dialog, waiting for the user to pick skills. */
    var source by mutableStateOf<SkillSource?>(null)
        private set
    var addError by mutableStateOf<String?>(null)
    private var addJob: Job? = null
    private var readJob: Job? = null

    val selected by derivedStateOf { library?.skills?.find { it.key == selectedKey } }
    val updates by derivedStateOf { library?.skills.orEmpty().filter { it.updateState(updateCheck) is UpdateState.Available } }
    val visible by derivedStateOf {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        library?.skills.orEmpty().filter { skill ->
            when (filter) {
                Filter.All -> true
                Filter.Attention -> skill.needsAttention
                Filter.Updates -> skill in updates
            } &&
                words.all { it in skill.id.lowercase() || it in skill.description.lowercase() || it in skill.lock?.source.orEmpty().lowercase() }
        }
    }

    // region Loading and navigation

    /** First load, followed by a quiet update check. */
    fun start() {
        scope.launch {
            attempt { reload() }
            checkUpdates(quiet = true)
        }
    }

    fun refresh() {
        scope.launch { attempt { reload() } }
    }

    private suspend fun reload() {
        library = repo.load()
        val skill = selected
        val open = file
        if (skill == null) {
            // Never drop an unsaved draft because the folder disappeared underneath it.
            if (open?.dirty != true) {
                selectedKey = null
                file = null
            }
        } else if (open != null && open.draft == null) {
            if (skill.files.any { it.path == open.path }) file = open.copy(content = repo.read(skill, open.path)) else showFile(skill, defaultFile(skill))
        }
    }

    fun select(key: String?) = guarded {
        if (key == selectedKey) return@guarded
        selectedKey = key
        file = null
        if (tab == Tab.Files) openDefaultFile()
    }

    fun show(tab: Tab) = guarded {
        this.tab = tab
        if (tab == Tab.Files && file == null) openDefaultFile()
    }

    fun openFile(path: String) = guarded {
        val skill = selected ?: return@guarded
        tab = Tab.Files
        showFile(skill, path)
    }

    private fun openDefaultFile() {
        selected?.let { showFile(it, defaultFile(it)) }
    }

    private fun defaultFile(skill: Skill) = (skill.files.firstOrNull { it.path == SKILL_FILE } ?: skill.files.firstOrNull())?.path

    private fun showFile(skill: Skill, path: String?, edit: Boolean = false) {
        readJob?.cancel()
        file = path?.let { OpenFile(it) } ?: return
        readJob = scope.launch {
            attempt {
                val content = repo.read(skill, path)
                file = OpenFile(path, content, draft = (content as? FileContent.Text)?.takeIf { edit }?.let { newDraft(it.text) })
            }
        }
    }

    /** Runs [action] now, or after the user has decided what to do with unsaved edits. */
    fun guarded(action: () -> Unit) {
        if (file?.dirty == true) dialog = Dialog.Unsaved(action) else {
            file = file?.copy(draft = null)
            action()
        }
    }

    // endregion
    // region Editing

    fun edit(path: String = SKILL_FILE) {
        val skill = selected ?: return
        val open = file
        if (tab == Tab.Files && open?.path == path && open.text != null) {
            if (open.draft == null) file = open.copy(draft = newDraft(open.text!!))
        } else guarded {
            tab = Tab.Files
            showFile(skill, path, edit = true)
        }
    }

    private fun newDraft(text: String) = TextFieldState(text, initialSelection = TextRange.Zero)

    fun discardDraft() {
        file = file?.copy(draft = null)
    }

    fun save(overwrite: Boolean = false, then: () -> Unit = {}) {
        val skill = selected
        val open = file ?: return
        val draft = open.draft?.text?.toString() ?: return
        if (skill == null) {
            message = Message("This skill no longer exists, so the file can't be saved. Copy your text before leaving.", isError = true)
            return
        }
        launchBusy {
            try {
                repo.write(skill, open.path, draft, expected = open.text.takeUnless { overwrite })
            } catch (_: FileChangedException) {
                dialog = Dialog.Conflict
                return@launchBusy
            }
            file = OpenFile(open.path, FileContent.Text(draft))
            dialog = null
            reload()
            message = Message("Saved ${open.path}", isError = false)
            then()
        }
    }

    /** Drops the draft and shows what is on disk. */
    fun reloadFile() {
        dialog = null
        val path = file?.path ?: return
        selected?.let { showFile(it, path) }
    }

    // endregion
    // region Actions

    fun apply(skill: Skill, fix: Fix) {
        when (fix) {
            Fix.EditSkillFile -> {
                select(skill.key)
                edit()
            }
            Fix.Link -> change("Linked ${skill.id} to Claude") { repo.linkToClaude(skill) }
            Fix.ReplaceWithLink ->
                if (skill.claude is ClaudeLink.Copy) dialog = Dialog.ReplaceCopy(skill)
                else change("Linked ${skill.id} to Claude") { repo.linkToClaude(skill) }
            Fix.RemoveLink -> change("Removed the broken link") { repo.remove(skill, alsoClaudeCopy = false) }
            Fix.MoveToAgents -> change("Moved ${skill.id} to .agents", select = "${Agent.Agents.name}/${skill.id}") { repo.moveToAgents(skill) }
        }
    }

    fun replaceCopies(skills: List<Skill>) {
        val done = if (skills.size == 1) "Linked ${skills.single().id} to Claude" else "Linked ${skills.size} skills to Claude"
        change(done) { skills.forEach { repo.linkToClaude(it) } }
    }

    fun unlink(skill: Skill) = change("Unlinked ${skill.id} from Claude") { repo.unlinkFromClaude(skill) }

    fun remove(skill: Skill, alsoClaudeCopy: Boolean) = change("Removed ${skill.id}") {
        repo.remove(skill, alsoClaudeCopy)
        file = null
    }

    fun reveal(skill: Skill, path: String? = null) {
        runCatching { repo.reveal(skill, path) }.onFailure { message = Message(it.message ?: "Couldn't open the folder.", isError = true) }
    }

    private fun change(done: String, select: String? = null, action: suspend () -> Unit) {
        dialog = null
        launchBusy {
            try {
                action()
                if (select != null) selectedKey = select
                message = Message(done, isError = false)
            } finally {
                // Also after a failure, since part of the change may have gone through.
                reload()
            }
        }
    }

    // endregion
    // region Updating

    fun checkUpdates(quiet: Boolean = false) {
        val skills = library?.skills ?: return
        if (checking) return
        checking = true
        scope.launch {
            try {
                attempt {
                    updateCheck = repo.checkUpdates(skills)
                    // The check may have refreshed the android CLI's catalog, which skills are compared with.
                    reload()
                    if (!quiet) message = Message(if (updates.isEmpty()) "No updates found" else "${count(updates.size, "update")} available", isError = false)
                }
            } finally {
                checking = false
            }
        }
    }

    fun requestUpdate(skills: List<Skill>) {
        if (skills.any { it.hasLocalEdits }) dialog = Dialog.Update(skills) else update(skills)
    }

    fun update(skills: List<Skill>) {
        dialog = null
        launchBusy {
            val failures = mutableListOf<String>()
            try {
                skills.forEach { skill ->
                    updating = skill.id
                    try {
                        val installed = repo.update(skill)
                        // The source may have moved on since the check, so remember what was really installed.
                        if (skill.lock != null) updateCheck = updateCheck?.let { it.copy(upstream = it.upstream + (skill.id to installed)) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += "${skill.id}: ${e.userMessage()}"
                    }
                }
            } finally {
                updating = null
                reload()
            }
            val done = skills.size - failures.size
            message = when {
                failures.isEmpty() -> Message(if (done == 1) "Updated ${skills.single().id}" else "Updated ${count(done, "skill")}", isError = false)
                skills.size == 1 -> Message(failures.single(), isError = true)
                else -> Message("Updated $done of ${skills.size}. ${failures.joinToString(" ")}", isError = true)
            }
        }
    }

    // endregion
    // region Adding

    fun startAdding() = guarded {
        addError = null
        dialog = Dialog.Add
    }

    fun create(name: String, description: String, link: Boolean) = adding {
        repo.create(name, description, link)
        finishAdding(listOf(name), "Created $name")
    }

    fun fetch(input: String) = adding {
        releaseSource()
        source = repo.open(input)
    }

    suspend fun chooseFolder(): String? = repo.chooseFolder()

    fun install(picked: List<Candidate>, link: Boolean) = adding {
        val from = source ?: return@adding
        repo.install(from, picked, link)
        releaseSource()
        finishAdding(picked.map { it.name }, if (picked.size == 1) "Added ${picked.single().name}" else "Added ${picked.size} skills")
    }

    /** Back to the source field, or out of the dialog when [close]. */
    fun cancelAdding(close: Boolean = true) {
        addJob?.cancel()
        addError = null
        if (close) dialog = null
        scope.launch { releaseSource() }
    }

    private suspend fun finishAdding(names: List<String>, text: String) {
        dialog = null
        search.clearText()
        filter = Filter.All
        selectedKey = "${Agent.Agents.name}/${names.first()}"
        tab = Tab.Overview
        file = null
        reload()
        message = Message(text, isError = false)
    }

    private suspend fun releaseSource() {
        val old = source ?: return
        source = null
        repo.release(old)
    }

    private fun adding(action: suspend () -> Unit) {
        if (busy) return
        addError = null
        busy = true
        addJob = scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addError = e.userMessage()
            } finally {
                busy = false
            }
        }
    }

    // endregion

    private fun launchBusy(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                attempt(action)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun attempt(action: suspend () -> Unit) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = Message(e.userMessage(), isError = true)
        }
    }

    private fun Exception.userMessage() = if (this is SkillException) message.orEmpty() else "Something went wrong: ${message ?: this::class.simpleName}"
}

fun count(n: Int, noun: String) = "$n $noun${if (n == 1) "" else "s"}"
