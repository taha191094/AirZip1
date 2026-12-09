package com.arzip.app.archive

/**
 * Validates archive entry names before extraction.
 * ZIP entry names must be relative and must never escape the chosen output root.
 */
object ArchivePathValidator {
    fun isSafe(entryName: String): Boolean {
        if (entryName.isBlank() || entryName.length > 512 || entryName.indexOf('\u0000') >= 0) return false
        if (entryName.any { it < ' ' || it == '\u007f' }) return false

        val normalized = entryName.replace('\\', '/')
        if (normalized.startsWith('/')) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(normalized)) return false

        val pathWithoutTrailingSlash = normalized.removeSuffix("/")
        if (pathWithoutTrailingSlash.isBlank()) return false
        val segments = pathWithoutTrailingSlash.split('/')
        if (segments.size > 64) return false
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return false
        if (segments.any { it.length > 255 }) return false
        return true
    }
}
