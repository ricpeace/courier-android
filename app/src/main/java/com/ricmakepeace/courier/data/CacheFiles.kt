package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/** Writes via a temporary file so a crash mid-write never leaves a half-written file. Call off the main thread. */
internal fun writeFileAtomically(target: File, text: String) {
    val tmp = File(target.parentFile, target.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(target)) {
        target.writeText(text)
        tmp.delete()
    }
}

/**
 * What [parse] makes of the JSON object saved in [file]; null when the file is missing, isn't
 * JSON, or [parse] throws. A cache that can't be read counts as empty, never as an error.
 * Call off the main thread.
 */
internal fun <T> readJsonFile(file: File, parse: (JSONObject) -> T): T? =
    if (!file.exists()) null else runCatching { parse(JSONObject(file.readText())) }.getOrNull()

/**
 * A cache file's top-level object, starting with its format version ("v"). The key goes first so
 * new files match, byte for byte, the ones already saved on the phone.
 */
internal fun versionedJson(version: Int = 1): JSONObject = JSONObject().put("v", version)

/**
 * Keeps what [read] made of [file] until the file changes, so a reader that runs often (the widget
 * redraws on every data change) parses it again only when there's something new. A change is seen
 * in the file's modification time, size or identity: [writeFileAtomically] renames a new file into
 * place, so even a rewrite of the same size within the same millisecond counts.
 */
internal class FileMemo<T>(private val file: File, private val read: suspend (File) -> T) {
    private val mutex = Mutex()
    private var stamp: List<Any?>? = null
    private var value: T? = null

    suspend fun get(): T = mutex.withLock {
        // Taken before reading: if the file changes meanwhile, the next call reads it again.
        val now = withContext(Dispatchers.IO) { stampOf(file) }
        if (now != stamp) {
            value = read(file)
            stamp = now
        }
        @Suppress("UNCHECKED_CAST")
        value as T
    }

    private companion object {
        fun stampOf(file: File): List<Any?> = listOf(
            file.lastModified(),
            file.length(),
            runCatching { Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey() }.getOrNull(),
        )
    }
}
