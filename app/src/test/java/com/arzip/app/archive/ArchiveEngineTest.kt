package com.arzip.app.archive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveEngineTest {
    @Test
    fun createsAndExtractsSeveralFiles() {
        val sources = listOf(
            ArchiveSource("readme.txt") { ByteArrayInputStream("hello".toByteArray()) },
            ArchiveSource("report.txt") { ByteArrayInputStream("arzip".toByteArray()) }
        )
        val bytes = ByteArrayOutputStream()
        ArchiveEngine.createZip(sources, bytes)
        val sink = MemorySink()
        val result = ArchiveEngine.extractZip(ByteArrayInputStream(bytes.toByteArray()), sink)
        assertEquals(2, result.filesWritten)
        assertArrayEquals("hello".toByteArray(), sink.files["readme.txt"])
        assertArrayEquals("arzip".toByteArray(), sink.files["report.txt"])
    }

    @Test
    fun duplicateSourceNamesAreKeptAsSeparateFiles() {
        val sources = listOf(
            ArchiveSource("photo.jpg") { ByteArrayInputStream(byteArrayOf(1)) },
            ArchiveSource("photo.jpg") { ByteArrayInputStream(byteArrayOf(2)) }
        )
        val bytes = ByteArrayOutputStream()
        ArchiveEngine.createZip(sources, bytes)
        val sink = MemorySink()
        ArchiveEngine.extractZip(ByteArrayInputStream(bytes.toByteArray()), sink)
        assertTrue(sink.files.containsKey("photo.jpg"))
        assertTrue(sink.files.containsKey("photo (2).jpg"))
    }

    @Test
    fun unsafeTraversalEntriesAreSkipped() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("../outside.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("safe/inside.txt"))
            zip.write("good".toByteArray())
            zip.closeEntry()
        }
        val sink = MemorySink()
        val result = ArchiveEngine.extractZip(ByteArrayInputStream(bytes.toByteArray()), sink)
        assertEquals(1, result.skippedEntries)
        assertArrayEquals("good".toByteArray(), sink.files["safe/inside.txt"])
    }

    @Test
    fun rejectsArchiveThatExceedsEntryLimit() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            repeat(3) { index ->
                zip.putNextEntry(ZipEntry("file$index.txt"))
                zip.write(index)
                zip.closeEntry()
            }
        }
        val error = runCatching {
            ArchiveEngine.extractZip(ByteArrayInputStream(bytes.toByteArray()), MemorySink(), maxEntries = 2)
        }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun rejectsArchiveThatExceedsUncompressedSizeLimit() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("large.txt"))
            zip.write(ByteArray(128) { 7 })
            zip.closeEntry()
        }
        val error = runCatching {
            ArchiveEngine.extractZip(
                ByteArrayInputStream(bytes.toByteArray()),
                MemorySink(),
                maxUncompressedBytes = 32
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    private class MemorySink : ArchiveSink {
        val files = linkedMapOf<String, ByteArray>()
        override fun createDirectory(relativePath: String) = Unit
        override fun openFile(relativePath: String): ByteArrayOutputStream =
            object : ByteArrayOutputStream() {
                override fun close() {
                    files[relativePath] = toByteArray()
                    super.close()
                }
            }
    }
}
