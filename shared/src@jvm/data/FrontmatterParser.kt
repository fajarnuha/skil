package com.fajarnuha.skil.data

import com.fajarnuha.skil.model.Frontmatter
import com.fajarnuha.skil.model.splitFrontmatter
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException
import org.snakeyaml.engine.v2.exceptions.YamlEngineException

fun parseFrontmatter(text: String): Frontmatter {
    val yaml = splitFrontmatter(text).first ?: return Frontmatter()
    val root = try {
        Load(LoadSettings.builder().build()).loadFromString(yaml)
    } catch (e: YamlEngineException) {
        return salvage(yaml, describe(e))
    }
    if (root == null) return Frontmatter(present = true)
    if (root !is Map<*, *>) return Frontmatter(present = true, error = "Expected key: value pairs.")

    val metadata = root["metadata"] as? Map<*, *> ?: emptyMap<Any, Any>()
    fun top(key: String) = root[key].asText()
    fun any(key: String) = root[key].asText() ?: metadata[key].asText()
    return Frontmatter(
        name = top("name"),
        description = top("description"),
        license = top("license"),
        compatibility = top("compatibility"),
        allowedTools = top("allowed-tools"),
        version = any("version"),
        author = any("author"),
        homepage = any("homepage"),
        lastUpdated = any("last-updated"),
        keywords = (metadata["keywords"] as? List<*>).orEmpty().mapNotNull { it.asText() },
        keys = root.keys.map { it.toString() }.toSet(),
        present = true,
    )
}

private fun Any?.asText(): String? = when (this) {
    null -> null
    is List<*> -> joinToString(", ")
    is Map<*, *> -> entries.joinToString(", ") { "${it.key}: ${it.value}" }
    else -> toString().trim()
}

private fun describe(e: YamlEngineException): String {
    val marked = e as? MarkedYamlEngineException ?: return e.message.orEmpty()
    // +1 for the 0-based mark, +1 for the opening --- line.
    val line = marked.problemMark.map { "Line ${it.line + 2}: " }.orElse("")
    return line + marked.problem.replaceFirstChar { it.uppercase() } + "."
}

/** Unparseable YAML still shows a name and description, read line by line. */
private fun salvage(yaml: String, error: String): Frontmatter {
    val pairs = yaml.lines().mapNotNull { line ->
        Regex("^([A-Za-z_-]+):\\s*(.*)$").find(line)?.let { it.groupValues[1] to it.groupValues[2].trim().trim('"', '\'') }
    }.toMap()
    return Frontmatter(
        name = pairs["name"]?.ifBlank { null },
        description = pairs["description"]?.ifBlank { null },
        license = pairs["license"]?.ifBlank { null },
        keys = pairs.keys,
        present = true,
        error = error,
    )
}
