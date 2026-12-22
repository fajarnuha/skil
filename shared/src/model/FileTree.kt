package com.fajarnuha.skil.model

/** One visible line of the file tree. [file] is null for folders. */
data class TreeRow(val path: String, val name: String, val depth: Int, val file: SkillFile?)

/**
 * Flattens [files] into tree rows: SKILL.md, then folders, then files. The contents of [collapsed] folders are left out.
 * Folders that only hold one other folder share a row, since skills often nest docs like `references/android/develop/ui`.
 */
fun fileTree(files: List<SkillFile>, collapsed: Set<String> = emptySet()): List<TreeRow> = buildList {
    fun visit(inside: List<SkillFile>, parent: String, depth: Int) {
        val (here, deeper) = inside.partition { '/' !in it.path.substring(parent.length) }
        val folders = deeper.groupBy { it.path.substring(parent.length).substringBefore('/') }
        val sorted = here.sortedBy { it.path.lowercase() }
        fun addFile(file: SkillFile) = add(TreeRow(file.path, file.path.substring(parent.length), depth, file))

        sorted.filter { it.path == SKILL_FILE }.forEach(::addFile)
        folders.entries.sortedBy { it.key.lowercase() }.forEach { (first, contents) ->
            var name = first
            while (true) {
                val rest = contents.map { it.path.substring(parent.length + name.length + 1) }
                val next = rest.first().substringBefore('/', "")
                if (next.isEmpty() || rest.any { !it.startsWith("$next/") }) break
                name += "/$next"
            }
            val path = parent + name
            add(TreeRow(path, name, depth, null))
            if (path !in collapsed) visit(contents, "$path/", depth + 1)
        }
        sorted.filter { it.path != SKILL_FILE }.forEach(::addFile)
    }
    visit(files, "", 0)
}
