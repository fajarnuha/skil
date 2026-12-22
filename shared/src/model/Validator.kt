package com.fajarnuha.skil.model

/** Checks a skill against the Agent Skills spec and its state in `.claude`. No file access. */
object Validator {
    private val NAME = Regex("[a-z0-9]+(-[a-z0-9]+)*")
    private val SPEC_KEYS = setOf("name", "description", "license", "compatibility", "metadata", "allowed-tools")

    // Extensions Claude Code documents on top of the spec.
    private val CLAUDE_KEYS = setOf(
        "when_to_use", "argument-hint", "arguments", "disable-model-invocation", "user-invocable",
        "disallowed-tools", "model", "effort", "context", "agent", "hooks", "paths", "shell", "version",
    )

    fun isValidName(name: String) = name.length in 1..64 && NAME.matches(name)

    fun nameProblem(name: String): String? = when {
        name.isEmpty() -> null
        name.length > 64 -> "Names can be at most 64 characters."
        !NAME.matches(name) -> "Use lowercase letters, numbers and single hyphens."
        else -> null
    }

    fun validate(
        folder: String,
        home: Agent,
        hasSkillFile: Boolean,
        frontmatter: Frontmatter,
        lineCount: Int,
        missingLinks: List<String>,
        claude: ClaudeLink,
    ): List<Issue> = buildList {
        val broken = home == Agent.Claude && claude is ClaudeLink.Broken
        if (!broken) addAll(contentIssues(folder, home, hasSkillFile, frontmatter, lineCount, missingLinks))
        addAll(claudeIssues(home, hasSkillFile, claude))
    }.sortedBy { it.severity.ordinal }

    private fun contentIssues(
        folder: String,
        home: Agent,
        hasSkillFile: Boolean,
        fm: Frontmatter,
        lineCount: Int,
        missingLinks: List<String>,
    ): List<Issue> {
        if (!hasSkillFile) {
            return listOf(Issue(home, Severity.Error, "SKILL.md is missing", "Agents ignore a folder without a SKILL.md at its root."))
        }
        if (!fm.present) {
            return listOf(
                Issue(home, Severity.Error, "No frontmatter", "SKILL.md must start with a --- block that sets name and description.", Fix.EditSkillFile),
            )
        }
        return buildList {
            fun add(severity: Severity, title: String, detail: String) = add(Issue(home, severity, title, detail, Fix.EditSkillFile))

            if (fm.error != null) add(Severity.Error, "Frontmatter is not valid YAML", fm.error)
            when {
                fm.name.isNullOrBlank() -> add(Severity.Error, "Name is missing", "Add name: $folder to the frontmatter.")
                !isValidName(fm.name) ->
                    add(Severity.Error, "Name is not valid", "\"${fm.name}\" must be 1–64 lowercase letters, numbers and single hyphens.")
                fm.name != folder ->
                    add(Severity.Warning, "Name doesn't match the folder", "The frontmatter says \"${fm.name}\" but the folder is \"$folder\".")
            }
            when {
                fm.description.isNullOrBlank() ->
                    add(Severity.Error, "Description is missing", "Agents use the description to decide when to load a skill.")
                fm.description.length > 1024 ->
                    add(Severity.Warning, "Description is too long", "${fm.description.length} characters. The spec allows 1,024.")
            }
            if ((fm.compatibility?.length ?: 0) > 500) {
                add(Severity.Warning, "Compatibility is too long", "${fm.compatibility?.length} characters. The spec allows 500.")
            }
            if (missingLinks.isNotEmpty()) {
                val shown = missingLinks.take(3).joinToString(", ")
                val more = if (missingLinks.size > 3) " and ${missingLinks.size - 3} more" else ""
                add(Severity.Warning, "SKILL.md links to missing files", shown + more)
            }
            val unknown = fm.keys - SPEC_KEYS - CLAUDE_KEYS
            if (unknown.isNotEmpty()) {
                add(Severity.Info, "Unrecognized frontmatter", "${unknown.joinToString(", ")}: not in the spec or Claude's fields, so it may be ignored.")
            }
            if (lineCount > 500) {
                add(Severity.Info, "SKILL.md is long", "$lineCount lines. The spec suggests under 500, with details moved to reference files.")
            }
        }
    }

    private fun claudeIssues(home: Agent, hasSkillFile: Boolean, link: ClaudeLink): List<Issue> {
        fun issue(severity: Severity, title: String, detail: String, fix: Fix?) = listOf(Issue(Agent.Claude, severity, title, detail, fix))
        if (home == Agent.Claude) {
            return when {
                link is ClaudeLink.Broken ->
                    issue(Severity.Error, "Broken symlink", "Points to ${link.target}, which doesn't exist.", Fix.RemoveLink)
                !hasSkillFile -> emptyList()
                else -> issue(
                    Severity.Info, "Only in .claude", "Other agents that read .agents can't see this skill.",
                    // Moving a link would take files away from whichever tool owns the target.
                    if (link is ClaudeLink.LinkedElsewhere) null else Fix.MoveToAgents,
                )
            }
        }
        return when (link) {
            is ClaudeLink.Linked -> emptyList()
            is ClaudeLink.Copy ->
                if (link.identical) {
                    issue(Severity.Info, "Separate copy", "Identical today, but edits to .agents won't reach Claude.", Fix.ReplaceWithLink)
                } else {
                    val shown = link.differing.take(3).joinToString(", ")
                    val more = if (link.differing.size > 3) " and ${link.differing.size - 3} more" else ""
                    issue(Severity.Warning, "Copy is out of sync", "Differs from .agents in $shown$more.", Fix.ReplaceWithLink)
                }
            is ClaudeLink.LinkedElsewhere ->
                issue(Severity.Warning, "Linked to a different folder", "Claude loads ${link.target} instead of .agents.", Fix.ReplaceWithLink)
            is ClaudeLink.Broken ->
                issue(Severity.Error, "Broken symlink", "Points to ${link.target}, which doesn't exist.", Fix.ReplaceWithLink)
            ClaudeLink.Missing -> issue(Severity.Warning, "Not available in Claude", "There's no entry in ~/.claude/skills.", Fix.Link)
        }
    }
}
