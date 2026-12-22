package com.fajarnuha.skil.data

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.*

/** The two folder hashes the `skills` CLI stores in its lock file. */
object FolderHash {
    /** Git tree id, used for skills installed from a repository. */
    fun gitTree(dir: Path): String = tree(dir)!!.toHexString()

    /** SHA-256 over sorted path, length and content, used for skills installed from a local folder. */
    fun content(dir: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        walkFiles(dir).map { it.relativeTo(dir).invariantSeparatorsPathString.toByteArray() to it }
            .filterNot { (_, file) -> file.name == "metadata.json" }
            .sortedWith { a, b -> compareBytes(a.first, b.first) }
            .forEach { (path, file) ->
                val bytes = normalizeLineEndings(file.readBytes())
                digest.update(path)
                digest.update(0)
                digest.update(bytes.size.toString().toByteArray())
                digest.update(0)
                digest.update(bytes)
            }
        return digest.digest().toHexString()
    }

    private fun normalizeLineEndings(bytes: ByteArray): ByteArray =
        if (0.toByte() in bytes) bytes
        else bytes.toString(Charsets.ISO_8859_1).replace("\r\n", "\n").toByteArray(Charsets.ISO_8859_1)

    /** Null for an empty folder, which git doesn't record. */
    private fun tree(dir: Path): ByteArray? {
        class Entry(val name: String, val mode: String, val id: ByteArray)

        val entries = dir.listDirectoryEntries().filterNot { it.isIgnored() }.mapNotNull { child ->
            when {
                child.isSymbolicLink() -> Entry(child.name, "120000", gitObject("blob", child.readSymbolicLink().toString().toByteArray()))
                child.isDirectory() -> tree(child)?.let { Entry(child.name, "40000", it) }
                else -> Entry(child.name, if (Files.isExecutable(child)) "100755" else "100644", gitObject("blob", child.readBytes()))
            }
        }
        if (entries.isEmpty()) return null
        // Git orders folders as if their name ended with a slash.
        fun Entry.sortKey() = (if (mode == "40000") "$name/" else name).toByteArray()
        val body = entries.sortedWith { a, b -> compareBytes(a.sortKey(), b.sortKey()) }
            .fold(ByteArray(0)) { acc, e -> acc + "${e.mode} ${e.name}\u0000".toByteArray() + e.id }
        return gitObject("tree", body)
    }

    private fun gitObject(type: String, body: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("$type ${body.size}\u0000".toByteArray())
        return digest.digest(body)
    }

    private fun compareBytes(a: ByteArray, b: ByteArray) = java.util.Arrays.compareUnsigned(a, b)
}

private val IGNORED = setOf(".git", ".DS_Store", "__pycache__", "node_modules")

internal fun Path.isIgnored() = name in IGNORED

/** Regular files under [dir], without following symlinks. */
internal fun walkFiles(dir: Path): List<Path> = dir.listDirectoryEntries().sorted().flatMap { child ->
    when {
        child.isIgnored() -> emptyList()
        child.isDirectory(java.nio.file.LinkOption.NOFOLLOW_LINKS) -> walkFiles(child)
        child.isRegularFile() -> listOf(child)
        else -> emptyList()
    }
}
