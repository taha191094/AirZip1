package com.arzip.app.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream

data class PdfOptimizationResult(
    val pageCount: Int,
    val inputBytes: Long,
    val outputBytes: Long,
    val metadataRemoved: Boolean
)

/**
 * Rewrites a PDF without rasterizing pages, preserving selectable text and vector content.
 * This is a structural/metadata cleanup, not a promise that every PDF becomes smaller.
 * Existing digital signatures cannot remain valid after any rewrite.
 */
object PdfOptimizer {
    const val MAX_INPUT_BYTES = 512L * 1024L * 1024L
    const val MAX_PAGES = 2_000
    private const val BUFFER_SIZE = 64 * 1024

    @Throws(IOException::class)
    fun optimize(
        context: Context,
        openInput: () -> InputStream,
        output: OutputStream,
        tempDirectory: File,
        removeMetadata: Boolean = true
    ): PdfOptimizationResult {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
        }
        if (!tempDirectory.exists() && !tempDirectory.mkdirs()) {
            throw IOException("ساخت پوشهٔ موقت ممکن نشد.")
        }
        val source = File.createTempFile("arzip-pdf-in-", ".pdf", tempDirectory)
        val rewritten = File.createTempFile("arzip-pdf-out-", ".pdf", tempDirectory)
        try {
            val inputBytes = BufferedInputStream(openInput()).use { input ->
                BufferedOutputStream(FileOutputStream(source)).use { target ->
                    copyBounded(input, target)
                }
            }
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
            }

            PDFBoxResourceLoader.init(context.applicationContext)
            val pageCount = PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { document ->
                val pages = document.numberOfPages
                if (pages <= 0 || pages > MAX_PAGES) {
                    throw IOException("تعداد صفحه‌های PDF خارج از محدودهٔ مجاز است.")
                }
                if (removeMetadata) {
                    document.documentCatalog.setMetadata(null)
                    val info = document.documentInformation
                    info.setTitle("")
                    info.setAuthor("")
                    info.setSubject("")
                    info.setKeywords("")
                    info.setCreator("")
                    info.setProducer("ArZip Studio")
                    info.cosObject.removeItem(COSName.CREATION_DATE)
                    info.cosObject.removeItem(COSName.MOD_DATE)
                }
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
                }
                document.save(rewritten)
                pages
            }

            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
            }
            val outputBytes = BufferedInputStream(FileInputStream(rewritten)).use { input ->
                BufferedOutputStream(output).use { target ->
                    copyBounded(input, target, Long.MAX_VALUE)
                }
            }
            return PdfOptimizationResult(pageCount, inputBytes, outputBytes, removeMetadata)
        } catch (error: OutOfMemoryError) {
            throw IOException("حافظهٔ کافی برای پردازش این PDF وجود ندارد.", error)
        } finally {
            source.delete()
            rewritten.delete()
        }
    }

    private fun copyBounded(
        input: InputStream,
        output: OutputStream,
        limit: Long = MAX_INPUT_BYTES
    ): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
            }
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (total > limit - count.toLong()) {
                throw IOException("حجم فایل از سقف مجاز پردازش PDF بیشتر است.")
            }
            output.write(buffer, 0, count)
            total += count.toLong()
        }
        output.flush()
        return total
    }
}
