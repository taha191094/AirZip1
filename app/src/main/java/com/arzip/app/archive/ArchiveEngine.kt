package com.arzip.app.archive

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.tukaani.xz.LZMA2Options
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal enum class ArchiveFormat(
    val extension: String,
    val title: String,
    val mimeType: String
) {
    ZIP("zip", "ZIP", "application/zip"),
    SEVEN_Z("7z", "7Z", "application/x-7z-compressed"),
    TAR("tar", "TAR", "application/x-tar"),
    TAR_GZ("tar.gz", "TAR.GZ", "application/gzip"),
    TAR_BZ2("tar.bz2", "TAR.BZ2", "application/x-bzip2"),
    TAR_XZ("tar.xz", "TAR.XZ", "application/x-xz"),
    GZIP("gz", "GZIP", "application/gzip"),
    BZIP2("bz2", "BZIP2", "application/x-bzip2"),
    XZ("xz", "XZ", "application/x-xz");

    companion object {
        fun fromFileName(fileName: String): ArchiveFormat? {
            val name = fileName.lowercase(Locale.ROOT)
            return when {
                name.endsWith(".tar.gz") || name.endsWith(".tgz") -> TAR_GZ
                name.endsWith(".tar.bz2") || name.endsWith(".tbz2") || name.endsWith(".tbz") -> TAR_BZ2
                name.endsWith(".tar.xz") || name.endsWith(".txz") -> TAR_XZ
                name.endsWith(".7z") -> SEVEN_Z
                name.endsWith(".tar") -> TAR
                name.endsWith(".zip") || name.endsWith(".zipx") -> ZIP
                name.endsWith(".gz") -> GZIP
                name.endsWith(".bz2") || name.endsWith(".bz") -> BZIP2
                name.endsWith(".xz") -> XZ
                else -> null
            }
        }
    }
}

internal enum class CompressionLevel(
    val title: String,
    val zipLevel: Int,
    val gzipLevel: Int,
    val bzipBlockSize: Int,
    val xzPreset: Int,
    val sevenZPreset: Int
) {
    FAST("سریع", 1, 1, 1, 1, 1),
    BALANCED("متعادل", 6, 6, 6, 4, 3),
    MAXIMUM("حداکثر فشرده‌سازی", 9, 9, 9, 6, 5)
}

internal data class ArchiveSource(
    val displayName: String,
    val size: Long?,
    val isDirectory: Boolean = false,
    val openStream: () -> InputStream
)

internal data class ArchiveProgress(
    val completedEntries: Int,
    val totalEntries: Int,
    val currentName: String,
    val bytesProcessed: Long
)

internal data class ExtractionSummary(
    val filesWritten: Int,
    val directoriesCreated: Int,
    val skippedEntries: Int,
    val bytesWritten: Long
)

internal interface ArchiveSink {
    fun createDirectory(relativePath: String)
    fun openFile(relativePath: String): OutputStream
}

/**
 * Streaming multi-format archive engine.
 *
 * ZIP, TAR and compressor streams work directly with streams. 7z uses a private
 * temporary file because the 7z format requires random access to write its index.
 */
internal object ArchiveEngine {
    const val DEFAULT_MAX_ENTRIES = 10_000
    const val DEFAULT_MAX_UNCOMPRESSED_BYTES = 1L * 1024L * 1024L * 1024L
    private const val BUFFER_SIZE = 32 * 1024
    private const val MAX_TEMP_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L

    fun createArchive(
        sources: List<ArchiveSource>,
        output: OutputStream,
        format: ArchiveFormat,
        level: CompressionLevel,
        tempDirectory: File,
        onProgress: (ArchiveProgress) -> Unit = {}
    ) {
        if (sources.isEmpty()) throw IOException("هیچ فایل یا پوشه‌ای برای فشرده‌سازی انتخاب نشده است.")
        if (sources.size > DEFAULT_MAX_ENTRIES) throw IOException("تعداد ورودی‌ها از حد مجاز بیشتر است.")
        if (format in setOf(ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ)) {
            if (sources.size != 1 || sources.single().isDirectory) {
                throw IOException("قالب ${format.title} فقط یک فایل را فشرده می‌کند؛ برای چند فایل ZIP یا TAR را انتخاب کن.")
            }
        }

        tempDirectory.mkdirs()
        val needsKnownSizes = format in setOf(
            ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR, ArchiveFormat.TAR_GZ,
            ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ
        )
        val prepared = if (needsKnownSizes) prepareKnownSizes(sources, tempDirectory) else PreparedSources(sources, emptyList())
        try {
            when (format) {
                ArchiveFormat.ZIP -> createZip(prepared.sources, output, level, onProgress)
                ArchiveFormat.SEVEN_Z -> createSevenZ(prepared.sources, output, level, tempDirectory, onProgress)
                ArchiveFormat.TAR -> createTar(prepared.sources, output, onProgress)
                ArchiveFormat.TAR_GZ -> createTar(
                    prepared.sources,
                    GzipCompressorOutputStream(BufferedOutputStream(output), gzipParameters(level)),
                    onProgress
                )
                ArchiveFormat.TAR_BZ2 -> createTar(
                    prepared.sources,
                    BZip2CompressorOutputStream(BufferedOutputStream(output), level.bzipBlockSize),
                    onProgress
                )
                ArchiveFormat.TAR_XZ -> createTar(
                    prepared.sources,
                    XZCompressorOutputStream(BufferedOutputStream(output), level.xzPreset),
                    onProgress
                )
                ArchiveFormat.GZIP -> createSingleCompressor(
                    prepared.sources.single(),
                    GzipCompressorOutputStream(BufferedOutputStream(output), gzipParameters(level)),
                    onProgress
                )
                ArchiveFormat.BZIP2 -> createSingleCompressor(
                    prepared.sources.single(),
                    BZip2CompressorOutputStream(BufferedOutputStream(output), level.bzipBlockSize),
                    onProgress
                )
                ArchiveFormat.XZ -> createSingleCompressor(
                    prepared.sources.single(),
                    XZCompressorOutputStream(BufferedOutputStream(output), level.xzPreset),
                    onProgress
                )
            }
        } finally {
            prepared.tempFiles.forEach { it.delete() }
        }
    }

    fun extractArchive(
        input: InputStream,
        sourceName: String,
        sink: ArchiveSink,
        tempDirectory: File,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxUncompressedBytes: Long = DEFAULT_MAX_UNCOMPRESSED_BYTES,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ExtractionSummary {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxUncompressedBytes > 0L) { "maxUncompressedBytes must be positive" }
        val format = ArchiveFormat.fromFileName(sourceName)
            ?: throw IOException("این قالب پشتیبانی نمی‌شود. قالب‌های مجاز: ZIP، 7Z، TAR، TAR.GZ، TAR.BZ2، TAR.XZ، GZ، BZ2 و XZ.")

        return when (format) {
            ArchiveFormat.ZIP -> extractZip(input, sink, maxEntries, maxUncompressedBytes, onProgress)
            ArchiveFormat.TAR -> extractTar(input, sink, maxEntries, maxUncompressedBytes, onProgress)
            ArchiveFormat.TAR_GZ -> extractTar(
                GzipCompressorInputStream(BufferedInputStream(input)),
                sink, maxEntries, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.TAR_BZ2 -> extractTar(
                BZip2CompressorInputStream(BufferedInputStream(input)),
                sink, maxEntries, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.TAR_XZ -> extractTar(
                XZCompressorInputStream(BufferedInputStream(input)),
                sink, maxEntries, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.GZIP -> extractSingleCompressed(
                GzipCompressorInputStream(BufferedInputStream(input)), sourceName, ".gz",
                sink, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.BZIP2 -> extractSingleCompressed(
                BZip2CompressorInputStream(BufferedInputStream(input)),
                sourceName, if (sourceName.endsWith(".bz", true)) ".bz" else ".bz2",
                sink, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.XZ -> extractSingleCompressed(
                XZCompressorInputStream(BufferedInputStream(input)), sourceName, ".xz",
                sink, maxUncompressedBytes, onProgress
            )
            ArchiveFormat.SEVEN_Z -> extractSevenZ(
                input, sink, tempDirectory, maxEntries, maxUncompressedBytes, onProgress
            )
        }
    }

    private fun createZip(
        sources: List<ArchiveSource>,
        output: OutputStream,
        level: CompressionLevel,
        onProgress: (ArchiveProgress) -> Unit
    ) {
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.setLevel(level.zipLevel)
            val usedNames = linkedSetOf<String>()
            var bytesProcessed = 0L
            sources.forEachIndexed { index, source ->
                checkInterrupted()
                val name = uniqueEntryName(source.displayName, usedNames)
                val entryName = if (source.isDirectory) "$name/" else name
                zip.putNextEntry(ZipEntry(entryName))
                if (!source.isDirectory) {
                    source.openStream().use { input ->
                        copyWithProgress(input, zip) { copied -> bytesProcessed += copied }
                    }
                }
                zip.closeEntry()
                onProgress(ArchiveProgress(index + 1, sources.size, entryName, bytesProcessed))
            }
            zip.finish()
        }
    }

    private fun createTar(
        sources: List<ArchiveSource>,
        output: OutputStream,
        onProgress: (ArchiveProgress) -> Unit
    ) {
        TarArchiveOutputStream(BufferedOutputStream(output), Charsets.UTF_8.name()).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            tar.setAddPaxHeadersForNonAsciiNames(true)
            var bytesProcessed = 0L
            val usedNames = linkedSetOf<String>()
            sources.forEachIndexed { index, source ->
                checkInterrupted()
                val name = uniqueEntryName(source.displayName, usedNames)
                val entry = TarArchiveEntry(if (source.isDirectory) "$name/" else name)
                entry.size = if (source.isDirectory) 0L else (source.size ?: 0L)
                tar.putArchiveEntry(entry)
                if (!source.isDirectory) {
                    source.openStream().use { input ->
                        copyWithProgress(input, tar) { copied -> bytesProcessed += copied }
                    }
                }
                tar.closeArchiveEntry()
                onProgress(ArchiveProgress(index + 1, sources.size, name, bytesProcessed))
            }
            tar.finish()
        }
    }

    private fun createSevenZ(
        sources: List<ArchiveSource>,
        output: OutputStream,
        level: CompressionLevel,
        tempDirectory: File,
        onProgress: (ArchiveProgress) -> Unit
    ) {
        val tempArchive = File.createTempFile("arzip-create-", ".7z", tempDirectory)
        try {
            SevenZOutputFile(tempArchive).use { sevenZ ->
                val options = LZMA2Options(level.sevenZPreset)
                sevenZ.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, options)))
                val usedNames = linkedSetOf<String>()
                var bytesProcessed = 0L
                sources.forEachIndexed { index, source ->
                    checkInterrupted()
                    val name = uniqueEntryName(source.displayName, usedNames)
                    val entry = SevenZArchiveEntry().apply {
                        setName(if (source.isDirectory) "$name/" else name)
                        setDirectory(source.isDirectory)
                        setHasStream(!source.isDirectory)
                        setSize(if (source.isDirectory) 0L else (source.size ?: 0L))
                    }
                    sevenZ.putArchiveEntry(entry)
                    if (!source.isDirectory) {
                        source.openStream().use { input ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                checkInterrupted()
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue
                                sevenZ.write(buffer, 0, count)
                                bytesProcessed += count
                            }
                        }
                    }
                    sevenZ.closeArchiveEntry()
                    onProgress(ArchiveProgress(index + 1, sources.size, name, bytesProcessed))
                }
                sevenZ.finish()
            }
            FileInputStream(tempArchive).use { archive ->
                BufferedOutputStream(output).use { destination ->
                    archive.copyTo(destination, BUFFER_SIZE)
                    destination.flush()
                }
            }
        } finally {
            tempArchive.delete()
        }
    }

    private fun createSingleCompressor(
        source: ArchiveSource,
        compressor: OutputStream,
        onProgress: (ArchiveProgress) -> Unit
    ) {
        try {
            var bytesProcessed = 0L
            source.openStream().use { input ->
                compressor.use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        checkInterrupted()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                        bytesProcessed += count
                        onProgress(ArchiveProgress(1, 1, source.displayName, bytesProcessed))
                    }
                }
            }
        } catch (error: Exception) {
            try { compressor.close() } catch (_: Exception) { }
            throw error
        }
    }

    private fun extractZip(
        input: InputStream,
        sink: ArchiveSink,
        maxEntries: Int,
        maxBytes: Long,
        onProgress: (ArchiveProgress) -> Unit
    ): ExtractionSummary {
        var files = 0
        var directories = 0
        var skipped = 0
        var bytes = 0L
        var entries = 0
        ZipInputStream(BufferedInputStream(input), Charsets.UTF_8).use { zip ->
            while (true) {
                checkInterrupted()
                val entry = zip.nextEntry ?: break
                entries++
                checkEntryLimit(entries, maxEntries)
                val safePath = ArchivePathPolicy.safeEntryPath(entry.name)
                val isDirectory = entry.isDirectory || entry.name.endsWith('/') || entry.name.endsWith('\\')
                if (safePath == null) {
                    bytes = drainEntry(zip, bytes, maxBytes)
                    skipped++
                } else if (isDirectory) {
                    bytes = drainEntry(zip, bytes, maxBytes)
                    sink.createDirectory(safePath)
                    directories++
                    onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                } else {
                    sink.openFile(safePath).use { output ->
                        bytes = transferBounded(zip, output, bytes, maxBytes)
                    }
                    files++
                    onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                }
                zip.closeEntry()
            }
        }
        return ExtractionSummary(files, directories, skipped, bytes)
    }

    private fun extractTar(
        input: InputStream,
        sink: ArchiveSink,
        maxEntries: Int,
        maxBytes: Long,
        onProgress: (ArchiveProgress) -> Unit
    ): ExtractionSummary {
        var files = 0
        var directories = 0
        var skipped = 0
        var bytes = 0L
        var entries = 0
        TarArchiveInputStream(BufferedInputStream(input), Charsets.UTF_8.name()).use { tar ->
            while (true) {
                checkInterrupted()
                val entry = tar.nextEntry ?: break
                entries++
                checkEntryLimit(entries, maxEntries)
                val safePath = ArchivePathPolicy.safeEntryPath(entry.name)
                when {
                    safePath == null -> {
                        bytes = drainEntry(tar, bytes, maxBytes)
                        skipped++
                    }
                    entry.isDirectory -> {
                        bytes = drainEntry(tar, bytes, maxBytes)
                        sink.createDirectory(safePath)
                        directories++
                        onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                    }
                    entry.isFile && tar.canReadEntryData(entry) -> {
                        sink.openFile(safePath).use { output ->
                            bytes = transferBounded(tar, output, bytes, maxBytes)
                        }
                        files++
                        onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                    }
                    else -> {
                        bytes = drainEntry(tar, bytes, maxBytes)
                        skipped++
                    }
                }
            }
        }
        return ExtractionSummary(files, directories, skipped, bytes)
    }

    private fun extractSevenZ(
        input: InputStream,
        sink: ArchiveSink,
        tempDirectory: File,
        maxEntries: Int,
        maxBytes: Long,
        onProgress: (ArchiveProgress) -> Unit
    ): ExtractionSummary {
        tempDirectory.mkdirs()
        val tempArchive = File.createTempFile("arzip-read-", ".7z", tempDirectory)
        try {
            FileOutputStream(tempArchive).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                var copied = 0L
                BufferedInputStream(input).use { source ->
                    while (true) {
                        checkInterrupted()
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (count.toLong() > MAX_TEMP_ARCHIVE_BYTES - copied) {
                            throw IOException("حجم فایل 7Z از حد مجاز موقت بیشتر است.")
                        }
                        output.write(buffer, 0, count)
                        copied += count
                    }
                }
            }

            var files = 0
            var directories = 0
            var skipped = 0
            var bytes = 0L
            var entries = 0
            SevenZFile(tempArchive).use { sevenZ ->
                while (true) {
                    checkInterrupted()
                    val entry = sevenZ.nextEntry ?: break
                    entries++
                    checkEntryLimit(entries, maxEntries)
                    val safePath = ArchivePathPolicy.safeEntryPath(entry.name)
                    when {
                        safePath == null || entry.isAntiItem -> {
                            bytes = drainSevenZEntry(sevenZ, bytes, maxBytes)
                            skipped++
                        }
                        entry.isDirectory -> {
                            sink.createDirectory(safePath)
                            directories++
                            onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                        }
                        entry.hasStream() -> {
                            sink.openFile(safePath).use { output ->
                                bytes = transferSevenZBounded(sevenZ, output, bytes, maxBytes)
                            }
                            files++
                            onProgress(ArchiveProgress(entries, -1, safePath, bytes))
                        }
                        else -> skipped++
                    }
                }
            }
            return ExtractionSummary(files, directories, skipped, bytes)
        } finally {
            tempArchive.delete()
        }
    }

    private fun extractSingleCompressed(
        input: InputStream,
        sourceName: String,
        suffix: String,
        sink: ArchiveSink,
        maxBytes: Long,
        onProgress: (ArchiveProgress) -> Unit
    ): ExtractionSummary {
        val rawName = if (sourceName.endsWith(suffix, true)) {
            sourceName.dropLast(suffix.length)
        } else {
            sourceName.substringBeforeLast('.', sourceName)
        }
        val safeName = ArchivePathPolicy.safeFileName(rawName)
        val bytes = sink.openFile(safeName).use { output ->
            transferBounded(input, output, 0L, maxBytes)
        }
        onProgress(ArchiveProgress(1, 1, safeName, bytes))
        return ExtractionSummary(1, 0, 0, bytes)
    }

    private fun transferBounded(
        input: InputStream,
        output: OutputStream?,
        previousTotal: Long,
        maxTotal: Long
    ): Long {
        var total = previousTotal
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > maxTotal - total) {
                throw IOException("حجم دادهٔ استخراج‌شده از سقف ۱ گیگابایت عبور کرد؛ برای امنیت عملیات متوقف شد.")
            }
            total += count
            output?.write(buffer, 0, count)
        }
        return total
    }

    private fun drainEntry(input: InputStream, previousTotal: Long, maxTotal: Long): Long =
        transferBounded(input, null, previousTotal, maxTotal)

    private fun transferSevenZBounded(
        input: SevenZFile,
        output: OutputStream,
        previousTotal: Long,
        maxTotal: Long
    ): Long {
        var total = previousTotal
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > maxTotal - total) {
                throw IOException("حجم دادهٔ استخراج‌شده از سقف ۱ گیگابایت عبور کرد؛ برای امنیت عملیات متوقف شد.")
            }
            total += count
            output.write(buffer, 0, count)
        }
        return total
    }

    private fun drainSevenZEntry(input: SevenZFile, previousTotal: Long, maxTotal: Long): Long {
        var total = previousTotal
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > maxTotal - total) {
                throw IOException("حجم دادهٔ استخراج‌شده از سقف ۱ گیگابایت عبور کرد.")
            }
            total += count
        }
        return total
    }

    private fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        onBytes: (Long) -> Unit
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            output.write(buffer, 0, count)
            onBytes(count.toLong())
        }
    }

    private data class PreparedSources(
        val sources: List<ArchiveSource>,
        val tempFiles: List<File>
    )

    private fun prepareKnownSizes(sources: List<ArchiveSource>, tempDirectory: File): PreparedSources {
        val tempFiles = mutableListOf<File>()
        var totalTemporaryBytes = 0L
        try {
            val prepared = sources.map { source ->
                checkInterrupted()
                if (source.isDirectory || source.size != null && source.size >= 0L) {
                    source
                } else {
                    val remainingBudget = MAX_TEMP_ARCHIVE_BYTES - totalTemporaryBytes
                    if (remainingBudget <= 0L) {
                        throw IOException("حجم مجموع فایل‌های نیازمند آماده‌سازی موقت از سقف ۲ گیگابایت بیشتر است.")
                    }
                    val temp = File.createTempFile("arzip-source-", ".bin", tempDirectory)
                    tempFiles += temp
                    val copiedBytes = FileOutputStream(temp).use { output ->
                        source.openStream().use { input ->
                            copyBoundedForTemporaryFile(input, output, remainingBudget)
                        }
                    }
                    totalTemporaryBytes += copiedBytes
                    source.copy(size = copiedBytes, openStream = { FileInputStream(temp) })
                }
            }
            return PreparedSources(prepared, tempFiles)
        } catch (error: Exception) {
            tempFiles.forEach { it.delete() }
            throw error
        }
    }

    private fun copyBoundedForTemporaryFile(
        input: InputStream,
        output: OutputStream,
        maximumBytes: Long
    ): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var copiedBytes = 0L
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count.toLong() > maximumBytes - copiedBytes) {
                throw IOException("حجم مجموع فایل‌های نیازمند آماده‌سازی موقت از سقف ۲ گیگابایت بیشتر است.")
            }
            output.write(buffer, 0, count)
            copiedBytes += count.toLong()
        }
        output.flush()
        return copiedBytes
    }

    private fun uniqueEntryName(rawName: String, usedNames: MutableSet<String>): String {
        val safePath = ArchivePathPolicy.safeEntryPath(rawName)
            ?: throw IOException("نام فایل نامعتبر است: $rawName")
        if (safePath !in usedNames) {
            usedNames += safePath
            return safePath
        }
        val parent = safePath.substringBeforeLast('/', "")
        val leaf = safePath.substringAfterLast('/')
        val uniqueLeaf = ArchivePathPolicy.uniqueFileName(leaf) { candidate ->
            val full = if (parent.isBlank()) candidate else "$parent/$candidate"
            full in usedNames
        }
        val candidate = if (parent.isBlank()) uniqueLeaf else "$parent/$uniqueLeaf"
        usedNames += candidate
        return candidate
    }

    private fun gzipParameters(level: CompressionLevel): GzipParameters =
        GzipParameters().apply { compressionLevel = level.gzipLevel }

    private fun checkEntryLimit(entries: Int, maximum: Int) {
        if (entries > maximum) throw IOException("تعداد فایل‌های داخل آرشیو از حد مجاز بیشتر است.")
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw java.io.InterruptedIOException("عملیات توسط کاربر لغو شد.")
        }
    }
}
