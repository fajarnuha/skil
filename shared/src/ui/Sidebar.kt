package com.fajarnuha.skil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.Agent
import com.fajarnuha.skil.model.Severity
import com.fajarnuha.skil.model.Skill

/** Space for the macOS window buttons, which sit on top of the content. */
val TitleBarHeight = 34.dp

@Composable
fun Sidebar(state: AppState, searchFocus: FocusRequester, version: String?, modifier: Modifier = Modifier) {
    val c = Skil.colors
    val listState = rememberLazyListState()
    val agents = state.visible.filter { it.home == Agent.Agents }
    val claudeOnly = state.visible.filter { it.home == Agent.Claude }
    val order = agents + claudeOnly

    // Bring a selection made elsewhere (overview, keyboard, a new skill) into view. +1 skips each section header.
    LaunchedEffect(state.selectedKey, state.library) {
        val index = order.indexOfFirst { it.key == state.selectedKey }
        if (index < 0) return@LaunchedEffect
        val item = index + if (agents.isEmpty() || index < agents.size) 1 else 2
        val shown = listState.layoutInfo.visibleItemsInfo
        if (shown.isNotEmpty() && (item <= shown.first().index || item >= shown.last().index)) listState.animateScrollToItem((item - 3).coerceAtLeast(0))
    }

    fun move(step: Int): Boolean {
        val next = order.getOrNull(order.indexOfFirst { it.key == state.selectedKey } + step) ?: return true
        state.select(next.key)
        return true
    }

    Column(
        modifier.background(c.sidebar).onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                Key.DirectionDown -> move(1)
                Key.DirectionUp -> move(-1)
                else -> false
            }
        },
    ) {
        Spacer(Modifier.height(TitleBarHeight))
        Row(Modifier.padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Skills", style = Skil.heading.copy(fontSize = Skil.title.fontSize * 0.8f))
            Spacer(Modifier.weight(1f))
            IconAction(Icons.Refresh, "Refresh (⌘R)", state::refresh)
            IconAction(Icons.Plus, "Add skill (⌘N)", state::startAdding, tint = c.text)
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(state.search, "Search", Modifier.fillMaxWidth().focusRequester(searchFocus), Icons.Search)
            val counts = mapOf(Filter.Attention to (state.library?.skills?.count { it.needsAttention } ?: 0), Filter.Updates to state.updates.size)
            Segmented(
                Filter.entries, state.filter,
                label = { filter -> filter.label + (counts[filter]?.takeIf { it > 0 }?.let { " ($it)" } ?: "") },
                onSelect = { state.filter = it }, modifier = Modifier.fillMaxWidth(), fill = true,
            )
            SidebarRow(state.selectedKey == null, { state.select(null) }) {
                SeverityIcon(state.library?.skills?.mapNotNull { it.worst }?.filter { it != Severity.Info }?.minOrNull())
                Text("Library health", style = Skil.label)
            }
        }
        Divider()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), listState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            section(".agents", agents, state)
            section("Only in Claude", claudeOnly, state)
            if (order.isEmpty() && state.library != null) item {
                Text(
                    when {
                        state.query.isNotBlank() -> "No skills match “${state.query.trim()}”."
                        state.filter == Filter.Attention -> "Nothing needs attention."
                        state.filter == Filter.Updates -> if (state.checking) "Checking for updates…" else "No updates found."
                        else -> "No skills yet. Add one with the plus button."
                    },
                    Modifier.padding(8.dp, 16.dp), color = c.muted,
                )
            }
        }
        Divider()
        Text(
            if (version == null) "Development build" else "Version $version",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Skil.small, color = c.muted,
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, skills: List<Skill>, state: AppState) {
    if (skills.isEmpty()) return
    item(key = "header-$title") {
        Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Text(title, Modifier.weight(1f), style = Skil.small.copy(fontWeight = Skil.label.fontWeight), color = Skil.colors.muted)
            Text("${skills.size}", style = Skil.small, color = Skil.colors.muted)
        }
    }
    items(skills, key = { it.key }) { skill ->
        SidebarRow(skill.key == state.selectedKey, { state.select(skill.key) }) {
            Text(skill.id, Modifier.weight(1f), style = Skil.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (skill.needsAttention) Hint(skill.issues.first().title) { SeverityIcon(skill.worst, Modifier.size(14.dp)) }
            if (skill in state.updates) Hint("Update available") { Icon(Icons.Update, "Update available", Modifier.size(14.dp), tint = Skil.colors.accent) }
            AgentMarks(skill)
        }
    }
}

@Composable
private fun SidebarRow(selected: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(32.dp).clip(Corner).background(if (selected) Skil.colors.selection else Color.Transparent)
            .selectable(selected, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}
