package com.arzip.app.archive

/**
 * Validates names that come from a ZIP archive before they are written to storage.
 * ZIP paths are untrusted even when Android's Storage Access Framework is used.
 */
internal object ArchivePathPolicy {
    fun safeEntryPath(rawName: String): String? {
        if (rawName.isBlank() || rawName.any { it.code < 32 || it.code == 127 }) return null
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith('/') || WINDOWS_ABSOLUTE_PATH.containsMatchIn(normalized)) return null
        val segments = normalized.split('/')
        if (segments.any { it == ".." }) return null
        val safeSegments = segments.filter { it.isNotEmpty() && it != "." }.map { it.trim() }
        if (safeSegments.isEmpty() || safeSegments.any { it.isEmpty() || it == ".." }) return null
        return safeSegments.joinToString("/")
    }

    fun safeFileName(rawName: String): String {
        val leaf = rawName.replace('\\', '/').substringAfterLast('/')
        val cleaned = buildString {
            leaf.forEach { character ->
                val invalid = character.code < 32 || character.code == 127 ||
                    character in charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
                append(if (invalid) '_' else character)
            }
        }.trim().trim('.')
        return cleaned.take(MAX_FILE_NAME_LENGTH).ifBlank { "file" }
    }

    fun uniqueFileName(requestedName: String, alreadyExists: (String) -> Boolean): String {
        val safeName = safeFileName(requestedName)
        if (!alreadyExists(safeName)) return safeName
        val extensionIndex = safeName.lastIndexOf('.').takeIf { it > 0 } ?: safeName.length
        val base = safeName.substring(0, extensionIndex)
        val extension = safeName.substring(extensionIndex)
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)$extension"
            if (!alreadyExists(candidate)) return candidate
            suffix++
        }
    }

    private const val MAX_FILE_NAME_LENGTH = 120
    private val WINDOWS_ABSOLUTE_PATH = Regex("^[A-Za-z]:")
}
