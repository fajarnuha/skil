@file:OptIn(ExperimentalMaterial3Api::class)

package com.fajarnuha.skil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fajarnuha.skil.model.Agent
import com.fajarnuha.skil.model.ClaudeLink
import com.fajarnuha.skil.model.Severity
import com.fajarnuha.skil.model.Skill

val Corner = RoundedCornerShape(8.dp)

enum class ButtonKind { Primary, Plain, Danger }

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: ButtonKind = ButtonKind.Plain,
    enabled: Boolean = true,
) {
    val c = Skil.colors
    val (fill, ink) = when (kind) {
        ButtonKind.Primary -> c.accent to c.onAccent
        ButtonKind.Plain -> c.raised to c.text
        ButtonKind.Danger -> c.bad to c.canvas
    }
    Row(
        modifier.alpha(if (enabled) 1f else 0.45f).height(30.dp).clip(Corner).background(fill)
            .then(if (kind == ButtonKind.Plain) Modifier.border(1.dp, c.line, Corner) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = ink)
        Text(text, style = Skil.label, color = ink, maxLines = 1)
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Skil.colors.muted, enabled: Boolean = true) {
    Hint(label) {
        Box(
            modifier.size(30.dp).alpha(if (enabled) 1f else 0.45f).clip(Corner).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, Modifier.size(16.dp), tint = tint) }
    }
}

@Composable
fun Hint(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(text, style = Skil.small, color = Skil.colors.canvas) } },
        state = rememberTooltipState(),
        content = content,
    )
}

@Composable
fun Field(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    minHeight: Dp = 34.dp,
) {
    val c = Skil.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        state, modifier, enabled = enabled, interactionSource = interaction,
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
        textStyle = Skil.body.copy(color = c.text), cursorBrush = SolidColor(c.accent),
        decorator = { input ->
            Row(
                Modifier.heightIn(min = minHeight).clip(Corner).background(c.raised)
                    .border(if (focused) 1.5.dp else 1.dp, if (focused) c.accent else c.line, Corner)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = c.faint)
                Box(Modifier.weight(1f)) {
                    if (state.text.isEmpty()) Text(placeholder, color = c.faint, maxLines = if (singleLine) 1 else 3, overflow = TextOverflow.Ellipsis)
                    input()
                }
            }
        },
    )
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false) {
    val c = Skil.colors
    Row(modifier.clip(Corner).background(c.text.copy(alpha = 0.06f)).padding(2.dp).selectableGroup()) {
        options.forEach { option ->
            val on = option == selected
            val shape = RoundedCornerShape(6.dp)
            Box(
                (if (fill) Modifier.weight(1f) else Modifier).height(26.dp).clip(shape).background(if (on) c.segment else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(option) }.padding(horizontal = if (fill) 4.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(option), style = Skil.small.copy(fontWeight = Skil.label.fontWeight), color = if (on) c.text else c.muted, maxLines = 1, softWrap = false) }
        }
    }
}

@Composable
fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null, enabled: Boolean = true) {
    val c = Skil.colors
    Row(
        modifier.fillMaxWidth().clip(Corner).selectable(checked, enabled = enabled, role = Role.Checkbox) { onChange(!checked) }
            .alpha(if (enabled) 1f else 0.5f).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val shape = RoundedCornerShape(4.dp)
        Box(
            Modifier.padding(top = 1.dp).size(16.dp).clip(shape).background(if (checked) c.accent else c.raised)
                .border(1.dp, if (checked) c.accent else c.faint, shape),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(Icons.Check, null, Modifier.size(12.dp), tint = c.onAccent) }
        Column {
            Text(text, style = Skil.label)
            if (!detail.isNullOrEmpty()) Text(detail, style = Skil.small, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Skil.colors.line))

@Composable
fun SeverityIcon(severity: Severity?, modifier: Modifier = Modifier) {
    val c = Skil.colors
    val (icon, tint) = when (severity) {
        Severity.Error -> Icons.ErrorCircle to c.bad
        Severity.Warning -> Icons.Warning to c.warn
        Severity.Info -> Icons.InfoCircle to c.muted
        null -> Icons.CheckCircle to c.good
    }
    Icon(icon, severity?.name ?: "No problems", modifier.size(16.dp), tint = tint)
}

fun ClaudeLink.label(home: Agent): String = when (this) {
    is ClaudeLink.Linked -> if (viaFolder) "Whole folder symlinked" else "Symlinked"
    is ClaudeLink.Copy -> when {
        home == Agent.Claude -> "Only in Claude"
        identical -> "Separate copy, identical"
        else -> "Separate copy, out of sync"
    }
    is ClaudeLink.LinkedElsewhere -> "Linked to another folder"
    is ClaudeLink.Broken -> "Broken symlink"
    ClaudeLink.Missing -> "Not in Claude"
}

/** Row icons: a colored Claude mark is symlinked, a grey one has its own copy, and none means Claude can't see it. */
@Composable
fun AgentMarks(skill: Skill) {
    val c = Skil.colors
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (skill.home == Agent.Agents) Hint("In ~/.agents/skills") { Icon(Icons.Agents, "In .agents", Modifier.size(14.dp), tint = c.muted) }
        val label = skill.claude.label(skill.home)
        when (skill.claude) {
            ClaudeLink.Missing -> Unit
            is ClaudeLink.Broken -> Hint("Claude: $label") { Icon(Icons.Claude, "Claude: $label", Modifier.size(13.dp), tint = c.bad) }
            is ClaudeLink.Linked -> Hint("Claude: $label") { Icon(Icons.Claude, "Claude: $label", Modifier.size(13.dp), tint = c.claude) }
            else -> Hint("Claude: $label") { Icon(Icons.Claude, "Claude: $label", Modifier.size(13.dp), tint = c.faint) }
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes * 10 / (1024 * 1024) / 10.0} MB"
}
