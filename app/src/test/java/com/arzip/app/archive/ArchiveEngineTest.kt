package com.arzip.app.archive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveEngineTest {
    @Test
    fun roundTripsMultiEntryFormats() {
        val temp = Files.createTempDirectory("arzip-roundtrip").toFile()
        try {
            val payload = ByteArray(32 * 1024) { (it % 239).toByte() }
            val formats = listOf(
                ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR,
                ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ
            )
            formats.forEach { format ->
                val bytes = ByteArrayOutputStream()
                ArchiveEngine.createArchive(
                    listOf(
                        ArchiveSource("folder/readme.txt", 5L) {
                            ByteArrayInputStream("hello".toByteArray())
                        },
                        ArchiveSource("folder/payload.bin", payload.size.toLong()) {
                            ByteArrayInputStream(payload)
                        }
                    ),
                    bytes, format, CompressionLevel.FAST, temp
                )
                val sink = MemorySink()
                val result = ArchiveEngine.extractArchive(
                    ByteArrayInputStream(bytes.toByteArray()),
                    "sample." + format.extension, sink, temp
                )
                assertEquals(format.title, 2, result.filesWritten)
                assertArrayEquals("hello".toByteArray(), sink.files["folder/readme.txt"])
                assertArrayEquals(payload, sink.files["folder/payload.bin"])
            }
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun roundTripsSingleFileCompressorFormats() {
        val temp = Files.createTempDirectory("arzip-compressors").toFile()
        try {
            val payload = "repeated line\n".repeat(100).toByteArray()
            listOf(ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ).forEach { format ->
                val bytes = ByteArrayOutputStream()
                ArchiveEngine.createArchive(
                    listOf(ArchiveSource("notes.txt", payload.size.toLong()) {
                        ByteArrayInputStream(payload)
                    }),
                    bytes, format, CompressionLevel.FAST, temp
                )
                val sink = MemorySink()
                val result = ArchiveEngine.extractArchive(
                    ByteArrayInputStream(bytes.toByteArray()),
                    "notes.txt." + format.extension, sink, temp
                )
                assertEquals(1, result.filesWritten)
                assertArrayEquals(payload, sink.files["notes.txt"])
            }
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun duplicateNamesNeverOverwriteEarlierEntries() {
        val temp = Files.createTempDirectory("arzip-duplicates").toFile()
        try {
            val bytes = ByteArrayOutputStream()
            ArchiveEngine.createArchive(
                listOf(
                    ArchiveSource("photo.jpg", 1L) { ByteArrayInputStream(byteArrayOf(1)) },
                    ArchiveSource("photo.jpg", 1L) { ByteArrayInputStream(byteArrayOf(2)) }
                ),
                bytes, ArchiveFormat.ZIP, CompressionLevel.BALANCED, temp
            )
            val sink = MemorySink()
            ArchiveEngine.extractArchive(ByteArrayInputStream(bytes.toByteArray()), "sample.zip", sink, temp)
            assertArrayEquals(byteArrayOf(1), sink.files["photo.jpg"])
            assertArrayEquals(byteArrayOf(2), sink.files["photo (2).jpg"])
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun extractionRejectsZipSlipPaths() {
        val temp = Files.createTempDirectory("arzip-slip").toFile()
        try {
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
            val result = ArchiveEngine.extractArchive(
                ByteArrayInputStream(bytes.toByteArray()), "sample.zip", sink, temp
            )
            assertEquals(1, result.skippedEntries)
            assertNull(sink.files["../outside.txt"])
            assertArrayEquals("good".toByteArray(), sink.files["safe/inside.txt"])
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun extractionStopsAtExpandedSizeLimit() {
        val temp = Files.createTempDirectory("arzip-limit").toFile()
        try {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("large.bin"))
                zip.write(ByteArray(512) { 7 })
                zip.closeEntry()
            }
            val error = runCatching {
                ArchiveEngine.extractArchive(
                    ByteArrayInputStream(bytes.toByteArray()), "large.zip",
                    MemorySink(), temp, maxUncompressedBytes = 128L
                )
            }.exceptionOrNull()
            assertTrue(error is IOException)
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun singleStreamFormatsRejectMultipleFiles() {
        val temp = Files.createTempDirectory("arzip-single").toFile()
        try {
            val error = runCatching {
                ArchiveEngine.createArchive(
                    listOf(
                        ArchiveSource("one.txt", 1L) { ByteArrayInputStream(byteArrayOf(1)) },
                        ArchiveSource("two.txt", 1L) { ByteArrayInputStream(byteArrayOf(2)) }
                    ),
                    ByteArrayOutputStream(), ArchiveFormat.GZIP, CompressionLevel.FAST, temp
                )
            }.exceptionOrNull()
            assertTrue(error is IOException)
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun stagingUnknownSizeSourceStopsPromptlyWhenCancelledAndDeletesTemporaryFiles() {
        val temp = Files.createTempDirectory("arzip-staging-cancel").toFile()
        val source = ArchiveSource("unknown.bin", null) {
            object : java.io.InputStream() {
                override fun read(): Int {
                    if (Thread.currentThread().isInterrupted) {
                        throw java.io.InterruptedIOException("cancelled")
                    }
                    Thread.currentThread().interrupt()
                    return 1
                }
            }
        }

        val error = try {
            runCatching {
                ArchiveEngine.createArchive(
                    listOf(source),
                    ByteArrayOutputStream(),
                    ArchiveFormat.TAR,
                    CompressionLevel.FAST,
                    temp
                )
            }.exceptionOrNull()
        } finally {
            Thread.interrupted()
        }

        assertTrue(error is java.io.InterruptedIOException)
        assertTrue(temp.listFiles().isNullOrEmpty())
        temp.deleteRecursively()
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
