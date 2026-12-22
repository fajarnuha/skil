package com.fajarnuha.skil.model

/** Folders the app reads and validates. */
enum class Agent(val label: String, val folder: String) {
    Agents(".agents", "~/.agents/skills"),
    Claude("Claude", "~/.claude/skills"),
}

/** How a skill in `.agents` shows up in `~/.claude/skills`. */
sealed interface ClaudeLink {
    /** Claude resolves to the `.agents` folder. [viaFolder]: the whole skills folder is the link, not this entry. */
    data class Linked(val viaFolder: Boolean = false) : ClaudeLink

    /** Claude has its own files. [differing] lists the relative paths that don't match `.agents`. */
    data class Copy(val differing: List<String>) : ClaudeLink {
        val identical get() = differing.isEmpty()
    }

    data class LinkedElsewhere(val target: String) : ClaudeLink
    data class Broken(val target: String) : ClaudeLink
    data object Missing : ClaudeLink
}

data class Frontmatter(
    val name: String? = null,
    val description: String? = null,
    val license: String? = null,
    val compatibility: String? = null,
    val allowedTools: String? = null,
    val version: String? = null,
    val author: String? = null,
    val homepage: String? = null,
    val lastUpdated: String? = null,
    val keywords: List<String> = emptyList(),
    val keys: Set<String> = emptySet(),
    val present: Boolean = false,
    /** Set when the YAML could not be parsed; the other fields are then best effort. */
    val error: String? = null,
)

/** One entry of `~/.agents/.skill-lock.json`, written by the `skills` CLI. */
data class LockEntry(
    val source: String,
    val sourceType: String,
    val sourceUrl: String? = null,
    /** Branch or tag the skill follows, when it isn't the default branch. */
    val ref: String? = null,
    val skillPath: String? = null,
    val commit: String? = null,
    val folderHash: String? = null,
    val installedAt: String? = null,
    val updatedAt: String? = null,
)

enum class Integrity { Untracked, Intact, Modified }

data class SkillFile(val path: String, val size: Long) {
    val isMarkdown get() = path.endsWith(".md", true) || path.endsWith(".markdown", true)
}

enum class Severity { Error, Warning, Info }

enum class Fix(val label: String) {
    Link("Link to Claude"),
    ReplaceWithLink("Replace with symlink"),
    RemoveLink("Remove link"),
    MoveToAgents("Move to .agents and link"),
    EditSkillFile("Edit SKILL.md"),
}

data class Issue(
    val agent: Agent,
    val severity: Severity,
    val title: String,
    val detail: String,
    val fix: Fix? = null,
)

data class Skill(
    /** Folder name, which is what both agents use as the skill's identity. */
    val id: String,
    /** Where the entry lives: `.agents`, or `.claude` for skills only Claude has. */
    val home: Agent,
    val path: String,
    /** Set when the entry itself is a symlink to somewhere else. */
    val linkTarget: String?,
    val frontmatter: Frontmatter,
    val lock: LockEntry?,
    /** Set for skills installed by the android CLI. */
    val android: AndroidState?,
    val integrity: Integrity,
    val claude: ClaudeLink,
    val files: List<SkillFile>,
    val modifiedAt: String?,
    val issues: List<Issue>,
) {
    val key get() = "${home.name}/$id"
    val description get() = frontmatter.description.orEmpty()
    val size get() = files.sumOf { it.size }
    val hasSkillFile get() = files.any { it.path == SKILL_FILE }
    val needsAttention get() = issues.any { it.severity != Severity.Info }
    val worst get() = issues.minByOrNull { it.severity.ordinal }?.severity

    /** Best available version, with where it came from. */
    val version: Pair<String, String>?
        get() = frontmatter.version?.let { it to "frontmatter" }
            ?: lock?.commit?.let { it.take(7) to "commit" }
            ?: frontmatter.lastUpdated?.let { it to "last updated" }
            ?: lock?.folderHash?.let { it.take(7) to "content hash" }
}

data class Library(
    val skills: List<Skill>,
    /** Problems with the folders or lock file themselves. */
    val problems: List<String> = emptyList(),
) {
    val inAgents get() = skills.filter { it.home == Agent.Agents }
    val claudeOnly get() = skills.filter { it.home == Agent.Claude }
}

const val SKILL_FILE = "SKILL.md"
