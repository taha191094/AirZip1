package com.arzip.app

/**
 * Produces a safe, predictable filename for the Storage Access Framework save dialog.
 */
internal object ArchiveName {
    fun normalize(input: String): String {
        var candidate = input.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(':', '_')
            .replace('*', '_')
            .replace('?', '_')
            .replace('"', '_')
            .replace('<', '_')
            .replace('>', '_')
            .replace('|', '_')
            .filter { it >= ' ' && it != '\u007f' }
            .trim()
            .trimEnd('.')
            .take(100)

        if (candidate.isBlank() || candidate.equals(".zip", ignoreCase = true)) {
            candidate = "archive"
        }
        if (candidate.endsWith(".zip", ignoreCase = true)) return candidate.take(100)
        return candidate.take(90) + ".zip"
    }
}
