package com.arzip.app.archive

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A user-selected file or directory; no broad storage permission is required. */
data class SelectedSource(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean
)

/** A single file or directory that will become one ZIP entry. */
private data class ArchiveInput(
    val uri: Uri?,
    val entryName: String,
    val isDirectory: Boolean = false
)

/** Counts compressed bytes as they are written and aborts before the cache can exceed its limit. */
private class LimitedOutputStream(
    output: OutputStream,
    private val maximumBytes: Long
) : FilterOutputStream(output) {
    private var writtenBytes = 0L

    override fun write(value: Int) {
        require(writtenBytes < maximumBytes) { "حجم فایل ZIP خروجی از سقف ۲ گیگابایت بیشتر است." }
        out.write(value)
        writtenBytes += 1L
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        require(length >= 0 && length.toLong() <= maximumBytes - writtenBytes) {
            "حجم فایل ZIP خروجی از سقف ۲ گیگابایت بیشتر است."
        }
        out.write(buffer, offset, length)
        writtenBytes += length.toLong()
    }
}

/** Performs archive I/O away from the UI thread using the JDK ZIP stream implementation. */
class ArchiveEngine(private val context: Context) {

    companion object {
        private const val MAX_ENTRIES = 20_000
        private const val MAX_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_UNCOMPRESSED_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_DIRECTORY_DEPTH = 64
        private const val MAX_CENTRAL_DIRECTORY_BYTES = 32L * 1024L * 1024L
        private const val MAX_CENTRAL_DIRECTORY_GAP = 65_535L
    }

    /** Creates a standard ZIP file in app cache and returns it for copying to a SAF URI. */
    fun createZip(
        selections: List<SelectedSource>,
        compressionLevel: Int,
        onProgress: (done: Int, total: Int, label: String) -> Unit
    ): File {
        require(selections.isNotEmpty()) { "هیچ فایلی انتخاب نشده است." }
        require(compressionLevel in Deflater.BEST_SPEED..Deflater.BEST_COMPRESSION ||
            compressionLevel == Deflater.DEFAULT_COMPRESSION) {
            "سطح فشرده‌سازی معتبر نیست."
        }

        val inputs = collectInputs(selections)
        require(inputs.isNotEmpty()) { "پوشه‌های انتخاب‌شده فایل قابل فشرده‌سازی ندارند." }
        require(inputs.size <= MAX_ENTRIES) { "تعداد فایل‌ها بیش از حد مجاز است." }

        val output = File(context.cacheDir, "arzip_${UUID.randomUUID()}.zip")
        var sourceBytes = 0L

        try {
            val boundedOutput = LimitedOutputStream(FileOutputStream(output), MAX_ARCHIVE_BYTES)
            ZipOutputStream(BufferedOutputStream(boundedOutput)).use { zip ->
                zip.setLevel(compressionLevel)
                inputs.forEachIndexed { index, input ->
                    val entry = ZipEntry(input.entryName)
                    if (input.isDirectory) {
                        entry.method = ZipEntry.STORED
                        entry.size = 0L
                        entry.compressedSize = 0L
                        entry.crc = 0L
                    }
                    zip.putNextEntry(entry)

                    if (!input.isDirectory) {
                        val sourceUri = input.uri
                            ?: throw IllegalStateException("مسیر فایل ورودی مشخص نیست: ${input.entryName}")
                        val stream = context.contentResolver.openInputStream(sourceUri)
                            ?: throw IllegalStateException("خواندن فایل ممکن نیست: ${input.entryName}")
                        stream.use { source ->
                            sourceBytes = copyWithLimit(source, zip, sourceBytes, MAX_UNCOMPRESSED_BYTES)
                        }
                    }
                    zip.closeEntry()
                    onProgress(index + 1, inputs.size, input.entryName)
                }
            }

            require(output.exists() && output.length() > 0L) { "فایل ZIP ساخته نشد." }
            require(output.length() <= MAX_ARCHIVE_BYTES) {
                "حجم فایل ZIP خروجی از سقف ۲ گیگابایت بیشتر است."
            }
            return output
        } catch (error: Exception) {
            output.delete()
            throw error
        }
    }

    /** Extracts a standard ZIP into private temporary storage, then copies it to a user-selected folder. */
    fun extractZip(
        archiveUri: Uri,
        destinationTreeUri: Uri,
        onProgress: (message: String) -> Unit
    ): Int {
        val archiveFile = File(context.cacheDir, "arzip_in_${UUID.randomUUID()}.zip")
        val extractedRoot = File(context.cacheDir, "arzip_out_${UUID.randomUUID()}")
        try {
            onProgress("در حال خواندن آرشیو…")
            val source = context.contentResolver.openInputStream(archiveUri)
                ?: throw IllegalStateException("خواندن فایل ZIP ممکن نیست.")
            source.use { input ->
                FileOutputStream(archiveFile).use { output ->
                    copyWithLimit(input, output, 0L, MAX_ARCHIVE_BYTES)
                }
            }
            require(archiveFile.exists() && archiveFile.length() >= 22L) {
                "فایل انتخاب‌شده خالی یا نامعتبر است."
            }

            // Validate only fixed-size ZIP metadata; do not parse untrusted central-directory records.
            val endRecord = ZipEndRecordReader.read(
                archiveFile,
                MAX_ENTRIES,
                MAX_CENTRAL_DIRECTORY_BYTES,
                MAX_CENTRAL_DIRECTORY_GAP
            )

            require(extractedRoot.mkdirs()) { "ساخت پوشهٔ موقت ممکن نشد." }
            onProgress("در حال استخراج امن ${endRecord.entryCount} مورد…")
            val extractedCount = extractSequentially(
                archiveFile,
                endRecord.entryCount,
                extractedRoot,
                onProgress
            )

            val destination = DocumentFile.fromTreeUri(context, destinationTreeUri)
                ?: throw IllegalStateException("پوشهٔ مقصد قابل دسترسی نیست.")
            val baseName = "ArZip_${System.currentTimeMillis()}"
            val outputFolder = destination.createDirectory(uniqueDocumentName(destination, baseName))
                ?: throw IllegalStateException("ساخت پوشه در مقصد ممکن نشد.")

            val copiedCount = try {
                copyExtractedTree(extractedRoot, outputFolder).also { copied ->
                    require(copied == extractedCount) {
                        "تعداد فایل‌های ذخیره‌شده با تعداد فایل‌های استخراج‌شده برابر نیست."
                    }
                }
            } catch (error: Exception) {
                deleteDocumentTree(outputFolder)
                throw error
            }
            onProgress("استخراج تمام شد؛ $copiedCount فایل ذخیره شد.")
            return copiedCount
        } finally {
            archiveFile.delete()
            extractedRoot.deleteRecursively()
        }
    }

    /** Copies a stream while enforcing a running total limit, including streams that return zero bytes. */
    private fun copyWithLimit(
        source: InputStream,
        destination: java.io.OutputStream,
        initialTotal: Long,
        maximumTotal: Long
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = initialTotal
        while (true) {
            val read = source.read(buffer)
            if (read < 0) break
            if (read == 0) {
                val singleByte = source.read()
                if (singleByte < 0) break
                require(total < maximumTotal) { "حجم داده از سقف ایمنی مجاز بیشتر است." }
                destination.write(singleByte)
                total += 1L
                continue
            }
            require(read.toLong() <= maximumTotal - total) {
                "حجم داده از سقف ایمنی مجاز بیشتر است."
            }
            destination.write(buffer, 0, read)
            total += read.toLong()
        }
        return total
    }

    /** Extracts entries sequentially; no entry is ever materialized as a symbolic link. */
    private fun extractSequentially(
        archiveFile: File,
        expectedEntries: Int,
        root: File,
        onProgress: (message: String) -> Unit
    ): Int {
        val canonicalRoot = root.canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        var expandedBytes = 0L
        var extractedFiles = 0
        var entryCount = 0

        ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zipInput ->
            while (true) {
                val entry = zipInput.nextEntry ?: break
                entryCount += 1
                require(entryCount <= expectedEntries && entryCount <= MAX_ENTRIES) {
                    "تعداد ورودی‌های محلی آرشیو با اطلاعات پایان فایل سازگار نیست."
                }

                val originalName = entry.name
                require(ArchivePathValidator.isSafe(originalName)) {
                    "آرشیو دارای مسیر ناامن است و برای محافظت از فایل‌ها استخراج نشد."
                }
                val rawName = originalName.replace('\\', '/')
                val isDirectory = entry.isDirectory || rawName.endsWith('/')
                val relativeName = rawName.removeSuffix("/")
                require(ArchivePathValidator.isSafe(relativeName)) {
                    "آرشیو دارای مسیر ناامن است و برای محافظت از فایل‌ها استخراج نشد."
                }

                val target = File(canonicalRoot, relativeName).canonicalFile
                require(target.path.startsWith(rootPrefix)) {
                    "مسیر یکی از فایل‌های آرشیو از پوشهٔ موقت خارج می‌شود."
                }

                if (isDirectory) {
                    require(!target.exists() || target.isDirectory) {
                        "ساختار آرشیو دارای تداخل نام فایل و پوشه است."
                    }
                    require(target.isDirectory || target.mkdirs()) {
                        "ساخت پوشهٔ موقت ممکن نشد."
                    }
                    require(zipInput.read() == -1) {
                        "ورودی پوشه در آرشیو دارای دادهٔ غیرمجاز است."
                    }
                } else {
                    val parent = target.parentFile
                        ?: throw IllegalArgumentException("مسیر فایل آرشیو معتبر نیست.")
                    require(!target.exists()) { "آرشیو دارای نام تکراری یا متداخل است." }
                    require(parent.isDirectory || parent.mkdirs()) { "ساخت پوشهٔ موقت ممکن نشد." }
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = zipInput.read(buffer)
                            if (read < 0) break
                            require(read.toLong() <= MAX_UNCOMPRESSED_BYTES - expandedBytes) {
                                "حجم واقعی فایل‌های بازشده از سقف ایمنی ۲ گیگابایت بیشتر شد."
                            }
                            expandedBytes += read.toLong()
                            output.write(buffer, 0, read)
                        }
                    }
                    extractedFiles += 1
                }
                zipInput.closeEntry()
                onProgress("استخراج $entryCount از $expectedEntries: ${entry.name.take(80)}")
            }
        }
        require(entryCount == expectedEntries) {
            "تعداد ورودی‌های آرشیو با اطلاعات پایان فایل برابر نیست؛ آرشیو ناقص یا دست‌کاری‌شده است."
        }
        return extractedFiles
    }

    private fun collectInputs(selections: List<SelectedSource>): List<ArchiveInput> {
        val result = ArrayList<ArchiveInput>()
        val usedNames = HashSet<String>()
        var visitedNodes = 0

        fun visit(directory: DocumentFile, prefix: String, depth: Int) {
            require(depth <= MAX_DIRECTORY_DEPTH) { "عمق پوشه‌ها بیش از حد مجاز است." }
            val children = directory.listFiles()
            if (children.isEmpty()) {
                result.add(ArchiveInput(null, uniqueEntryName("$prefix/", usedNames), isDirectory = true))
                require(result.size <= MAX_ENTRIES) { "تعداد فایل‌ها و پوشه‌ها بیش از حد مجاز است." }
            }
            children.forEach { child ->
                visitedNodes += 1
                require(visitedNodes <= MAX_ENTRIES) { "تعداد فایل‌ها و پوشه‌ها بیش از حد مجاز است." }
                val childName = safeSegment(child.name ?: "بدون‌نام")
                if (child.isDirectory) {
                    visit(child, "$prefix/$childName", depth + 1)
                } else if (child.isFile) {
                    val path = uniqueEntryName("$prefix/$childName", usedNames)
                    result.add(ArchiveInput(child.uri, path))
                    require(result.size <= MAX_ENTRIES) { "تعداد فایل‌ها بیش از حد مجاز است." }
                }
            }
        }

        val usedRootNames = HashSet<String>()
        selections.forEach { selected ->
            val rootName = uniqueSimpleName(safeSegment(selected.name), usedRootNames)
            if (selected.isDirectory) {
                val root = DocumentFile.fromTreeUri(context, selected.uri)
                    ?: throw IllegalStateException("پوشه قابل خواندن نیست: ${selected.name}")
                visit(root, rootName, 0)
            } else {
                require(ArchivePathValidator.isSafe(rootName)) {
                    "نام یکی از فایل‌ها برای ساخت ZIP بیش از حد طولانی یا نامعتبر است."
                }
                result.add(ArchiveInput(selected.uri, rootName))
                require(result.size <= MAX_ENTRIES) { "تعداد فایل‌ها بیش از حد مجاز است." }
            }
        }
        return result
    }

    private fun deleteDocumentTree(document: DocumentFile) {
        if (document.isDirectory) {
            document.listFiles().forEach { child -> deleteDocumentTree(child) }
        }
        document.delete()
    }

    private fun copyExtractedTree(sourceDirectory: File, targetDirectory: DocumentFile): Int {
        var copied = 0
        val children = sourceDirectory.listFiles() ?: return 0
        children.forEach { child ->
            val safeName = safeSegment(child.name)
            if (child.isDirectory) {
                val nextDirectory = targetDirectory.createDirectory(uniqueDocumentName(targetDirectory, safeName))
                    ?: throw IllegalStateException("ساخت پوشه ممکن نشد: $safeName")
                copied += copyExtractedTree(child, nextDirectory)
            } else if (child.isFile) {
                val mime = mimeType(child.name)
                val target = targetDirectory.createFile(mime, uniqueDocumentName(targetDirectory, safeName))
                    ?: throw IllegalStateException("ساخت فایل ممکن نشد: $safeName")
                val output = context.contentResolver.openOutputStream(target.uri, "w")
                    ?: throw IllegalStateException("نوشتن فایل ممکن نشد: $safeName")
                output.use { outputStream ->
                    FileInputStream(child).use { inputStream -> inputStream.copyTo(outputStream) }
                }
                copied += 1
            }
        }
        return copied
    }

    private fun uniqueSimpleName(candidate: String, used: MutableSet<String>): String {
        if (used.add(candidate)) return candidate
        val dot = candidate.lastIndexOf('.').takeIf { it > 0 } ?: candidate.length
        val stem = candidate.substring(0, dot)
        val extension = candidate.substring(dot)
        var index = 2
        while (true) {
            val next = "$stem ($index)$extension"
            if (used.add(next)) return next
            index++
        }
    }

    private fun uniqueEntryName(candidate: String, used: MutableSet<String>): String {
        require(ArchivePathValidator.isSafe(candidate)) {
            "مسیر یکی از فایل‌ها یا پوشه‌ها برای ZIP بیش از حد طولانی یا نامعتبر است."
        }
        val isDirectory = candidate.endsWith('/')
        val normalized = candidate.removeSuffix("/")
        // Files and directories share one namespace inside a ZIP archive.
        if (used.add(normalized)) return candidate
        val slash = normalized.lastIndexOf('/')
        val directory = if (slash >= 0) normalized.substring(0, slash + 1) else ""
        val filename = normalized.substring(slash + 1)
        val dot = filename.lastIndexOf('.').takeIf { it > 0 } ?: filename.length
        val stem = filename.substring(0, dot)
        val extension = filename.substring(dot)
        var index = 2
        while (true) {
            val renamed = "$directory$stem ($index)$extension"
            val next = if (isDirectory) "$renamed/" else renamed
            if (used.add(renamed)) {
                require(ArchivePathValidator.isSafe(next)) {
                    "نام تکراری یکی از فایل‌ها پس از یکتا‌سازی بیش از حد طولانی می‌شود."
                }
                return next
            }
            index++
        }
    }

    private fun uniqueDocumentName(parent: DocumentFile, requested: String): String {
        if (parent.findFile(requested) == null) return requested
        val dot = requested.lastIndexOf('.').takeIf { it > 0 } ?: requested.length
        val stem = requested.substring(0, dot)
        val extension = requested.substring(dot)
        var index = 2
        while (index < 10_000) {
            val next = "$stem ($index)$extension"
            if (parent.findFile(next) == null) return next
            index++
        }
        throw IllegalStateException("نام یکتایی برای ذخیره‌سازی پیدا نشد.")
    }

    private fun safeSegment(value: String): String {
        val cleaned = value
            .replace('/', '_')
            .replace('\\', '_')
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
        return cleaned.take(120).ifBlank { "file" }
    }

    private fun mimeType(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }
}
