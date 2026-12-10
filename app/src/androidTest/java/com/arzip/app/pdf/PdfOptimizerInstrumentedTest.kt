package com.arzip.app.pdf

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfOptimizerInstrumentedTest {
    @Test
    fun rewritesPdfPreservesPagesAndRemovesMetadata() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        val input = File.createTempFile("arzip-pdf-test-in-", ".pdf", context.cacheDir)
        val outputFile = File.createTempFile("arzip-pdf-test-out-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                document.addPage(PDPage())
                document.documentInformation.setTitle("Private test title")
                document.documentInformation.setAuthor("Private author")
                document.save(input)
            }
            val output = ByteArrayOutputStream()
            val result = PdfOptimizer.optimize(
                context = context,
                openInput = { FileInputStream(input) },
                output = output,
                tempDirectory = context.cacheDir
            )
            FileOutputStream(outputFile).use { it.write(output.toByteArray()) }
            assertEquals(1, result.pageCount)
            assertTrue(result.outputBytes > 0)
            PDDocument.load(outputFile).use { optimized ->
                assertEquals(1, optimized.numberOfPages)
                assertTrue(optimized.documentInformation.title.isNullOrEmpty())
                assertTrue(optimized.documentInformation.author.isNullOrEmpty())
            }
        } finally {
            input.delete()
            outputFile.delete()
        }
    }
}
