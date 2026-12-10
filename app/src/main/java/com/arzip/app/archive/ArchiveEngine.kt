package com.arzip.app.archive

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class ArchiveSource(val displayName: String, val openStream: () -> InputStream)

internal interface ArchiveSink {
    fun createDirectory(relativePath: String)
    fun openFile(relativePath: String): OutputStream
}

internal data class ExtractionSummary(
    val filesWritten: Int,
    val directoriesCreated: Int,
    val skippedEntries: Int,
    val bytesWritten: Long
)

/** Streaming ZIP implementation. Files are never loaded completely into memory. */
internal object ArchiveEngine {
    const val DEFAULT_MAX_ENTRIES = 10_000
    const val DEFAULT_MAX_UNCOMPRESSED_BYTES = 1L * 1024L * 1024L * 1024L
    private const val BUFFER_SIZE = 32 * 1024

    fun createZip(
        sources: List<ArchiveSource>,
        output: OutputStream,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ) {
        if (sources.isEmpty()) throw IOException("هیچ فایلی برای فشرده‌سازی انتخاب نشده است.")
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            val usedNames = mutableSetOf<String>()
            sources.forEachIndexed { index, source ->
                val requestedName = ArchivePathPolicy.safeFileName(source.displayName)
                val uniqueName = ArchivePathPolicy.uniqueFileName(requestedName) { it in usedNames }
                usedNames += uniqueName
                zip.putNextEntry(ZipEntry(uniqueName))
                source.openStream().use { input -> input.copyTo(zip, BUFFER_SIZE) }
                zip.closeEntry()
                onProgress(index + 1, sources.size, uniqueName)
            }
            zip.finish()
        }
    }

    fun extractZip(
        input: InputStream,
        sink: ArchiveSink,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxUncompressedBytes: Long = DEFAULT_MAX_UNCOMPRESSED_BYTES,
        onProgress: (processed: Int, entryName: String) -> Unit = { _, _ -> }
    ): ExtractionSummary {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxUncompressedBytes > 0L) { "maxUncompressedBytes must be positive" }

        var filesWritten = 0
        var directoriesCreated = 0
        var skippedEntries = 0
        var bytesWritten = 0L
        var processedEntries = 0

        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                processedEntries++
                if (processedEntries > maxEntries) {
                    throw IOException("تعداد فایل‌های داخل آرشیو از حد مجاز بیشتر است.")
                }

                val safePath = ArchivePathPolicy.safeEntryPath(entry.name)
                val isDirectory = entry.isDirectory || entry.name.endsWith('/') || entry.name.endsWith('\\')

                when {
                    safePath == null -> {
                        // Drain rejected entries through the same size limiter so a malicious
                        // traversal entry cannot bypass the decompression limit.
                        bytesWritten = transferEntry(zip, null, bytesWritten, maxUncompressedBytes)
                        skippedEntries++
                    }

                    isDirectory -> {
                        bytesWritten = transferEntry(zip, null, bytesWritten, maxUncompressedBytes)
                        sink.createDirectory(safePath)
                        directoriesCreated++
                        onProgress(processedEntries, safePath)
                    }

                    else -> {
                        sink.openFile(safePath).use { output ->
                            bytesWritten = transferEntry(zip, output, bytesWritten, maxUncompressedBytes)
                        }
                        filesWritten++
                        onProgress(processedEntries, safePath)
                    }
                }

                zip.closeEntry()
            }
        }

        return ExtractionSummary(filesWritten, directoriesCreated, skippedEntries, bytesWritten)
    }

    private fun transferEntry(
        zip: ZipInputStream,
        output: OutputStream?,
        previousTotal: Long,
        maxTotal: Long
    ): Long {
        var total = previousTotal
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > maxTotal - total) {
                throw IOException("حجم داده استخراج‌شده از حد مجاز ۱ گیگابایت بیشتر است.")
            }
            total += count.toLong()
            output?.write(buffer, 0, count)
        }
        return total
    }
}
