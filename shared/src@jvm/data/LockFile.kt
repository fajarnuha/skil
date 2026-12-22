package com.fajarnuha.skil.data

import com.fajarnuha.skil.model.LockEntry
import com.fajarnuha.skil.model.Upstream
import kotlinx.serialization.json.*
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import kotlin.io.path.*

/**
 * `~/.agents/.skill-lock.json`, shared with the `skills` CLI. Edits keep every field this app doesn't know about,
 * and a file that can't be read or has another version is never written.
 */
class LockFile(private val path: Path) {
    private val json = Json { prettyPrint = true; prettyPrintIndent = "  " }

    class Contents(val entries: Map<String, LockEntry>, val problem: String?)

    fun read(): Contents {
        if (!path.exists()) return Contents(emptyMap(), null)
        val root = runCatching { Json.parseToJsonElement(path.readText()).jsonObject }.getOrNull()
            ?: return Contents(emptyMap(), "~/.agents/.skill-lock.json isn't valid JSON, so sources are unknown.")
        val entries = (root["skills"] as? JsonObject).orEmpty().mapNotNull { (name, value) ->
            val entry = value as? JsonObject ?: return@mapNotNull null
            fun text(key: String) = (entry[key] as? JsonPrimitive)?.contentOrNull
            name to LockEntry(
                source = text("source") ?: return@mapNotNull null,
                sourceType = text("sourceType") ?: "unknown",
                sourceUrl = text("sourceUrl"),
                ref = text("ref"),
                skillPath = text("skillPath"),
                commit = text("commit"),
                folderHash = text("skillFolderHash"),
                installedAt = text("installedAt"),
                updatedAt = text("updatedAt"),
            )
        }.toMap()
        return Contents(entries, null)
    }

    fun put(name: String, entry: LockEntry) = edit { skills ->
        val now = Instant.now().toString()
        skills[name] = buildJsonObject {
            put("source", entry.source)
            put("sourceType", entry.sourceType)
            entry.sourceUrl?.let { put("sourceUrl", it) }
            entry.ref?.let { put("ref", it) }
            entry.commit?.let { put("commit", it) }
            entry.skillPath?.let { put("skillPath", it) }
            entry.folderHash?.let { put("skillFolderHash", it) }
            put("installedAt", now)
            put("updatedAt", now)
        }
    }

    fun setVersion(name: String, version: Upstream) = edit { skills ->
        val changed = buildMap {
            version.hash?.let { put("skillFolderHash", JsonPrimitive(it)) }
            version.commit?.let { put("commit", JsonPrimitive(it)) }
            put("updatedAt", JsonPrimitive(Instant.now().toString()))
        }
        skills[name] = JsonObject((skills[name] as? JsonObject).orEmpty() + changed)
    }

    fun remove(name: String) {
        if (name in read().entries) edit { it.remove(name) }
    }

    private fun edit(change: (MutableMap<String, JsonElement>) -> Unit) {
        val root = if (path.exists()) {
            runCatching { Json.parseToJsonElement(path.readText()).jsonObject }.getOrNull() ?: return
        } else {
            buildJsonObject { put("version", VERSION) }
        }
        if ((root["version"] as? JsonPrimitive)?.intOrNull != VERSION) return
        val skills = (root["skills"] as? JsonObject).orEmpty().toMutableMap().also(change)
        writeAtomically(path, json.encodeToString(JsonObject.serializer(), JsonObject(root + ("skills" to JsonObject(skills)))))
    }

    private companion object {
        const val VERSION = 3
    }
}

/** Replaces [path] in one step. Writes through a symlink, and keeps the executable bit. */
internal fun writeAtomically(path: Path, text: String) {
    val target = if (path.exists()) path.toRealPath() else path
    target.parent.createDirectories()
    val temp = createTempFile(target.parent, ".${target.name}", ".tmp")
    try {
        temp.writeText(text)
        // createTempFile makes the file private, so give it the old permissions or the usual ones.
        temp.setPosixFilePermissions(if (target.exists()) target.getPosixFilePermissions() else PosixFilePermissions.fromString("rw-r--r--"))
        temp.moveTo(target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temp.deleteIfExists()
    }
}
