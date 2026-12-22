package com.fajarnuha.skil.model

sealed interface FileContent {
    data class Text(val text: String) : FileContent
    data class Unsupported(val reason: String) : FileContent
}

data class Candidate(
    val name: String,
    val description: String,
    /** Path inside the source, empty when the source itself is the skill. */
    val path: String,
    val alreadyInstalled: Boolean,
)

/** A fetched source, ready to install from. Call [SkillRepository.release] when done with it. */
data class SkillSource(
    val label: String,
    val type: String,
    val url: String,
    val ref: String?,
    val commit: String?,
    val root: String,
    val temporary: Boolean,
    val candidates: List<Candidate>,
)

/** A problem to show to the user as is. */
open class SkillException(message: String) : Exception(message)
class FileChangedException : SkillException("This file changed on disk since you opened it.")

interface SkillRepository {
    suspend fun load(): Library
    suspend fun read(skill: Skill, file: String): FileContent

    /** Saves [text]. Throws [FileChangedException] when the file no longer holds [expected]; null skips that check. */
    suspend fun write(skill: Skill, file: String, text: String, expected: String?)

    suspend fun create(name: String, description: String, linkToClaude: Boolean)
    suspend fun open(source: String): SkillSource
    suspend fun install(source: SkillSource, picked: List<Candidate>, linkToClaude: Boolean)
    suspend fun release(source: SkillSource)

    /** Asks every source for its latest version. Problems are part of the result. */
    suspend fun checkUpdates(skills: List<Skill>): UpdateCheck

    /** Replaces [skill] with its latest version. An edited skill goes to the Trash first. Returns what was installed. */
    suspend fun update(skill: Skill): Upstream

    /** Moves the skill to the Trash along with its Claude link, and its Claude copy when [alsoClaudeCopy]. */
    suspend fun remove(skill: Skill, alsoClaudeCopy: Boolean)

    /** Makes Claude's entry a symlink to `.agents`. A copy that is in the way goes to the Trash. */
    suspend fun linkToClaude(skill: Skill)
    suspend fun unlinkFromClaude(skill: Skill)
    suspend fun moveToAgents(skill: Skill)

    fun reveal(skill: Skill, file: String? = null)
    suspend fun chooseFolder(): String?
}
