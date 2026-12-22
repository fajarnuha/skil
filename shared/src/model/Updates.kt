package com.fajarnuha.skil.model

/** The tool that installed a skill, and can update it. */
enum class Installer(val label: String) { AndroidCli("Android CLI"), SkillsCli("npx skills") }

/** How a skill compares with the android CLI's local catalog of official skills. */
data class AndroidState(
    val current: Boolean,
    /** Files were changed after the CLI wrote them. */
    val edited: Boolean,
    /** Files the official version doesn't have. The CLI leaves these behind when it updates. */
    val extraFiles: List<String>,
    val latestVersion: String?,
)

/** What the source of a lock file entry holds now. */
data class Upstream(val hash: String? = null, val commit: String? = null, val problem: String? = null)

data class UpdateCheck(
    val upstream: Map<String, Upstream>,
    val androidProblem: String?,
    val checkedAt: String,
)

sealed interface UpdateState {
    data object Unknown : UpdateState
    data object Current : UpdateState
    data class Available(val version: String?) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

val Skill.installer: Installer?
    get() = if (lock != null) Installer.SkillsCli else if (android != null) Installer.AndroidCli else null

/** True when an update would replace changes made on this machine. */
val Skill.hasLocalEdits: Boolean
    get() = if (lock != null) integrity == Integrity.Modified else android?.edited == true

/** Compares against [check] every time, so an update made outside the app is noticed on the next reload. */
fun Skill.updateState(check: UpdateCheck?): UpdateState {
    if (lock != null) {
        val upstream = check?.upstream?.get(id) ?: return UpdateState.Unknown
        return when {
            upstream.problem != null -> UpdateState.Failed(upstream.problem)
            upstream.hash == lock.folderHash -> UpdateState.Current
            else -> UpdateState.Available(upstream.commit?.take(7))
        }
    }
    val android = android ?: return UpdateState.Unknown
    return when {
        !android.current -> UpdateState.Available(android.latestVersion)
        check == null -> UpdateState.Unknown
        check.androidProblem != null -> UpdateState.Failed(check.androidProblem)
        else -> UpdateState.Current
    }
}
