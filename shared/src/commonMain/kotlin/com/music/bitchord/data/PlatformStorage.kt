package com.music.bitchord.data

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.writeString

/**
 * Files, as the Replay buckets need them.
 *
 * `java.io.File` is Android-only; this is the same handful of operations
 * over kotlinx-io's [SystemFileSystem], which runs on the JVM targets and
 * on Kotlin/Native alike. Plain common code — no expect/actual — so the
 * file layout cannot drift between platforms.
 */
object PlatformStorage {
    /** Join a directory and a file name, Android's `File(parent, child)` way. */
    fun join(directory: String, name: String): String =
        Path(directory, name).toString()

    /** The last path component, `File.name`. */
    fun nameOf(path: String): String =
        Path(path).name

    /** Create the directory and its parents, `File.mkdirs()`. */
    fun mkdirs(path: String): Unit = SystemFileSystem.createDirectories(Path(path))

    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    /** `File.readText()`, or null when the file is not there. */
    fun readText(path: String): String? =
        if (!exists(path)) null
        else SystemFileSystem.source(Path(path)).buffered().use { it.readString() }

    fun writeText(path: String, text: String): Unit =
        SystemFileSystem.sink(Path(path)).buffered().use { it.writeString(text) }

    fun writeBytes(path: String, bytes: ByteArray): Unit =
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(bytes) }

    /** `File.readBytes()`, or null when the file is not there. */
    fun readBytes(path: String): ByteArray? =
        if (!exists(path)) null
        else SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() }

    /**
     * Rename onto [target], replacing it, `File.renameTo` with the delete
     * that renameTo does not do on every filesystem.
     */
    fun rename(source: String, target: String): Boolean =
        runCatching { SystemFileSystem.atomicMove(Path(source), Path(target)) }.isSuccess

    /** `File.delete()` — false when it was not there. */
    fun delete(path: String): Boolean = runCatching {
        if (SystemFileSystem.exists(Path(path))) {
            SystemFileSystem.delete(Path(path))
            true
        } else {
            false
        }
    }.getOrDefault(false)

    /** `File.deleteRecursively()` — every entry under the directory, then it. */
    fun deleteRecursively(path: String): Unit {
        runCatching {
            if (!SystemFileSystem.exists(Path(path))) return@runCatching
            SystemFileSystem.list(Path(path)).forEach { entry ->
                if (SystemFileSystem.metadataOrNull(entry)?.isDirectory == true) deleteRecursively(entry.toString())
                else SystemFileSystem.delete(entry)
            }
            SystemFileSystem.delete(Path(path))
        }
    }

    /** Every name directly inside the directory, `listFiles().map { it.name }`. */
    fun listNames(path: String): List<String> =
        if (!exists(path)) emptyList()
        else SystemFileSystem.list(Path(path)).map { Path(it.toString()).name }

    /** Every directory directly inside the directory, as paths. */
    fun listDirectories(path: String): List<String> =
        if (!exists(path)) emptyList()
        else SystemFileSystem.list(Path(path)).filter { SystemFileSystem.metadataOrNull(it)?.isDirectory == true }
            .map { it.toString() }

}

/** `kotlin.io.readText`-style source reading; kept here so callers stay one import. */
private fun kotlinx.io.Source.readString(): String {
    val bytes = readByteArray()
    return bytes.decodeToString()
}
