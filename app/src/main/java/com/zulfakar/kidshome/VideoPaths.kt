package com.zulfakar.kidshome

import java.io.File

/** Pure helpers for the companion API: safe file names, id -> file mapping, space checks. Unit-tested. */
object VideoPaths {
    val EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "mpg", "mpeg", "wmv", "flv")

    /** Keep this much free on the stick so Android and apps don't run out of space. */
    const val RESERVE_BYTES = 300L * 1024 * 1024

    /**
     * Turns a file name from the phone into a safe one for the Movies folder, or null if it isn't a video.
     * Strips folders, control characters and characters FAT/Android dislike; keeps emoji and letters.
     */
    fun sanitizeFileName(raw: String): String? {
        val name = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in EXTENSIONS) return null
        val base = cleanTitle(name.substringBeforeLast('.')) ?: return null
        return "$base.$ext"
    }

    /** A title usable as a file name (without extension), or null when nothing usable is left. */
    fun cleanTitle(raw: String): String? {
        val cleaned = raw
            .replace(Regex("[\\u0000-\\u001F\\u007F/\\\\:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimStart('.')
            .trim()
        if (cleaned.isEmpty()) return null
        return cleaned.take(150).trim()
    }

    /** The file a video id (its path relative to [root]) points to, or null if it escapes [root]. */
    fun resolveId(root: File, id: String): File? {
        if (id.isBlank() || id.contains('\u0000')) return null
        val rootPath = root.canonicalFile.path
        val f = File(root, id).canonicalFile
        return if (f.path.startsWith("$rootPath/") ) f else null
    }

    /** The id of [file] under [root] (its relative path). */
    fun idOf(root: File, file: File): String = file.canonicalFile.relativeTo(root.canonicalFile).path

    /** Whether [size] bytes can be stored with [free] bytes available, keeping [RESERVE_BYTES] spare. */
    fun fits(size: Long, free: Long, reserve: Long = RESERVE_BYTES): Boolean = size >= 0 && size <= free - reserve
}
