package com.fajarnuha.skil.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.*

private val ContentWidth = 820.dp

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.widthIn(max = ContentWidth).fillMaxWidth().padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp), content = content,
        )
    }
}

// region One skill

@Composable
fun Overview(state: AppState, skill: Skill) = Page {
    val c = Skil.colors
    if (skill.description.isNotEmpty()) SelectionContainer { Text(skill.description, style = Skil.body.copy(fontSize = Skil.heading.fontSize, lineHeight = Skil.title.lineHeight * 0.79f)) }

    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AgentPanel(
            state, skill, Agent.Agents, Icons.Agents, c.text,
            status = when {
                skill.home == Agent.Claude -> "Not in .agents"
                skill.linkTarget != null -> "Symlink to ${skill.linkTarget}"
                else -> "Source folder"
            },
            Modifier.weight(1f).fillMaxHeight(),
        )
        AgentPanel(
            state, skill, Agent.Claude, Icons.Claude, c.claude,
            status = skill.claude.label(skill.home),
            Modifier.weight(1f).fillMaxHeight(),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Details", style = Skil.heading)
        SelectionContainer { Column { Details(state, skill) } }
    }
}

@Composable
private fun AgentPanel(state: AppState, skill: Skill, agent: Agent, icon: ImageVector, tint: Color, status: String, modifier: Modifier) {
    val c = Skil.colors
    val issues = skill.issues.filter { it.agent == agent }
    val absent = if (agent == Agent.Agents) skill.home == Agent.Claude else skill.claude == ClaudeLink.Missing
    Column(modifier.border(1.dp, c.line, Corner).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = if (absent) c.faint else tint)
            Column(Modifier.weight(1f)) {
                Text(agent.label, style = Skil.heading)
                Text(status, style = Skil.small, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (agent == Agent.Claude && skill.home == Agent.Agents && (skill.claude as? ClaudeLink.Linked)?.viaFolder == false) {
                ActionButton("Unlink", { state.unlink(skill) }, enabled = !state.busy)
            }
        }
        if (issues.isEmpty() && !absent) Finding(null, "All checks passed", null)
        issues.forEach { issue ->
            Finding(issue.severity, issue.title, issue.detail) {
                issue.fix?.takeIf { it != Fix.EditSkillFile }?.let { fix -> ActionButton(fix.label, { state.apply(skill, fix) }, enabled = !state.busy) }
            }
        }
        if (issues.any { it.fix == Fix.EditSkillFile }) ActionButton(Fix.EditSkillFile.label, { state.apply(skill, Fix.EditSkillFile) }, icon = Icons.Pencil)
    }
}

@Composable
private fun Finding(severity: Severity?, title: String, detail: String?, action: @Composable () -> Unit = {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SeverityIcon(severity, Modifier.padding(top = 1.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Skil.label)
            if (detail != null) Text(detail, Modifier.padding(bottom = 6.dp), style = Skil.small, color = Skil.colors.muted)
            action()
        }
    }
}

@Composable
private fun Details(state: AppState, skill: Skill) {
    val fm = skill.frontmatter
    skill.installer?.let { DetailRow("Installed with", it.label, icon = it.icon) }
    val lock = skill.lock
    val uri = LocalUriHandler.current
    if (lock != null) {
        val web = lock.sourceUrl?.takeIf { it.startsWith("https://") }?.removeSuffix(".git")
        DetailRow("Source", lock.source, icon = if (lock.sourceType == "github") Icons.GitHub else Icons.Folder, onClick = web?.let { { uri.openUri(it) } })
    } else if (skill.android != null) {
        DetailRow("Source", "android/skills", icon = Icons.GitHub, note = "Google's official skills", onClick = { uri.openUri("https://github.com/android/skills") })
    } else {
        DetailRow("Source", "Unknown", note = if (skill.home == Agent.Agents) "no tool has a record of it" else null)
    }
    skill.version?.let { (value, origin) -> DetailRow("Version", value, note = origin) } ?: DetailRow("Version", "Not specified")
    UpdateRow(state, skill)
    when (skill.integrity) {
        Integrity.Intact -> DetailRow("Contents", "Unchanged since install")
        Integrity.Modified -> DetailRow("Contents", "Changed since install", note = "updating from the source would overwrite this")
        Integrity.Untracked -> Unit
    }
    skill.android?.extraFiles?.takeIf { it.isNotEmpty() }?.let {
        DetailRow("Extra files", it.joinToString("\n"), style = Skil.mono, note = "not in the official version")
    }
    fm.author?.let { DetailRow("Author", it) }
    fm.homepage?.let { url -> DetailRow("Homepage", url, onClick = { uri.openUri(url) }.takeIf { url.startsWith("https://") }) }
    fm.license?.let { DetailRow("License", it) }
    fm.compatibility?.let { DetailRow("Compatibility", it) }
    fm.allowedTools?.let { DetailRow("Allowed tools", it, style = Skil.mono) }
    lock?.installedAt?.let { DetailRow("Installed", it) }
    skill.modifiedAt?.let { DetailRow("Last modified", it) }
    DetailRow("Size", "${skill.files.size} ${if (skill.files.size == 1) "file" else "files"}, ${formatSize(skill.size)}")
    DetailRow("Location", skill.path, style = Skil.mono)
    skill.linkTarget?.let { DetailRow("Links to", it, style = Skil.mono) }
    if (fm.keywords.isNotEmpty()) DetailRow("Keywords", fm.keywords.joinToString(", "))
}

private val Installer.icon get() = when (this) {
    Installer.AndroidCli -> Icons.Android
    Installer.SkillsCli -> Icons.Package
}

@Composable
private fun UpdateRow(state: AppState, skill: Skill) {
    if (skill.installer == null) return
    val checked = state.updateCheck?.checkedAt?.let { "checked at $it" }
    when (val update = skill.updateState(state.updateCheck)) {
        UpdateState.Current -> DetailRow("Updates", "Up to date", note = checked)
        is UpdateState.Available -> DetailRow("Updates", listOfNotNull("Update available", update.version).joinToString(": "), note = checked)
        is UpdateState.Failed -> DetailRow("Updates", "Couldn't check", note = update.reason)
        UpdateState.Unknown -> DetailRow("Updates", if (state.checking) "Checking…" else "Not checked yet")
    }
}

@Composable
fun UpdateButton(state: AppState, skill: Skill, kind: ButtonKind = ButtonKind.Primary) {
    val running = state.updating == skill.id
    ActionButton(if (running) "Updating…" else "Update", { state.requestUpdate(listOf(skill)) }, icon = Icons.Update, kind = kind, enabled = !state.busy)
}

@Composable
private fun DetailRow(label: String, value: String, note: String? = null, icon: ImageVector? = null, style: TextStyle = Skil.body, onClick: (() -> Unit)? = null) {
    val c = Skil.colors
    Divider()
    Row(Modifier.padding(vertical = 8.dp)) {
        Text(label, Modifier.width(130.dp), color = c.muted)
        Row(
            Modifier.weight(1f).then(if (onClick != null) Modifier.clip(Corner).clickable(onClick = onClick) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = c.muted)
            Text(value, Modifier.weight(1f, fill = false), style = style, color = if (onClick != null) c.accent else c.text)
            if (note != null) Text(note, style = Skil.small, color = c.muted)
        }
    }
}

// endregion
// region Whole library

@Composable
fun Health(state: AppState, library: Library) = Page {
    val c = Skil.colors
    val agents = library.inAgents
    val copies = agents.filter { (it.claude as? ClaudeLink.Copy)?.identical == true }
    val attention = library.skills.filter { it.needsAttention }

    Column(Modifier.padding(top = TitleBarHeight - 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Library health", style = Skil.title)
        Text("Checks every skill in ~/.agents/skills against the Agent Skills spec and its entry in ~/.claude/skills.", color = c.muted)
    }
    library.problems.forEach { Finding(Severity.Warning, "Library problem", it) }

    Row(Modifier.fillMaxWidth().border(1.dp, c.line, Corner).padding(vertical = 14.dp)) {
        Stat("In .agents", agents.size, Modifier.weight(1f))
        Stat("Symlinked to Claude", agents.count { it.claude is ClaudeLink.Linked }, Modifier.weight(1f))
        Stat("Identical copies", copies.size, Modifier.weight(1f))
        Stat("Out of sync", agents.count { (it.claude as? ClaudeLink.Copy)?.identical == false }, Modifier.weight(1f))
        Stat("Not in Claude", agents.count { it.claude == ClaudeLink.Missing }, Modifier.weight(1f))
    }

    Updates(state, library)

    if (copies.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (copies.size == 1) "1 skill is stored twice" else "${copies.size} skills are stored twice", style = Skil.heading)
                Text("Claude has its own identical copy, so an edit in .agents won't reach it. A symlink keeps both the same.", color = c.muted)
            }
            ActionButton("Replace with symlinks", { state.dialog = Dialog.LinkAllCopies(copies) }, icon = Icons.Link, enabled = !state.busy)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Needs attention", style = Skil.heading)
        if (attention.isEmpty()) Finding(null, "No errors or warnings", null)
        attention.forEach { skill ->
            Divider()
            Row(
                Modifier.fillMaxWidth().clip(Corner).clickable { state.select(skill.key) }.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(skill.id, style = Skil.label)
                    skill.issues.filter { it.severity != Severity.Info }.forEach { Finding(it.severity, "${it.agent.label}: ${it.title}", it.detail) }
                }
                Icon(Icons.ChevronRight, null, Modifier.size(16.dp), tint = c.faint)
            }
        }
    }
}

@Composable
private fun Updates(state: AppState, library: Library) {
    val c = Skil.colors
    val updates = state.updates
    val problems = library.skills.mapNotNull { skill -> (skill.updateState(state.updateCheck) as? UpdateState.Failed)?.let { skill to it.reason } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Updates", style = Skil.heading)
                val sources = Installer.entries.map { tool -> tool.label to library.skills.count { it.installer == tool } } +
                    ("unknown sources" to library.skills.count { it.installer == null })
                Text(
                    sources.filter { it.second > 0 }.joinToString(", ") { "${it.second} from ${it.first}" } +
                        (state.updateCheck?.let { ". Checked at ${it.checkedAt}." } ?: "."),
                    color = c.muted,
                )
            }
            ActionButton(if (state.checking) "Checking…" else "Check for updates", { state.checkUpdates() }, icon = Icons.Refresh, enabled = !state.checking && !state.busy)
            if (updates.size > 1) ActionButton("Update all", { state.requestUpdate(updates) }, icon = Icons.Update, kind = ButtonKind.Primary, enabled = !state.busy)
        }
        if (updates.isEmpty() && state.updateCheck != null && problems.isEmpty()) Finding(null, "Everything is up to date", null)
        updates.forEach { skill ->
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clip(Corner).clickable { state.select(skill.key) }.padding(8.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    skill.installer?.let { Icon(it.icon, it.label, Modifier.size(16.dp), tint = c.muted) }
                    Text(skill.id, style = Skil.label)
                    val version = (skill.updateState(state.updateCheck) as? UpdateState.Available)?.version
                    Text(listOfNotNull(version, "edited here".takeIf { skill.hasLocalEdits }).joinToString(", "), style = Skil.small, color = c.muted)
                }
                UpdateButton(state, skill, ButtonKind.Plain)
            }
        }
        // One source can fail for many skills, so each reason is shown once.
        problems.groupBy({ it.second }, { it.first.id }).forEach { (reason, ids) ->
            Finding(Severity.Warning, "Couldn't check ${if (ids.size > 3) count(ids.size, "skill") else ids.joinToString(", ")}", reason)
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp)) {
        Text("$value", style = Skil.title, color = if (value == 0) Skil.colors.faint else Skil.colors.text)
        Text(label, style = Skil.small, color = Skil.colors.muted)
    }
}

// endregion
