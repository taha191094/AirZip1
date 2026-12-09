package com.arzip.app.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipEndRecordReaderTest {

    @Test
    fun readsClassicZipWithOneEntry() {
        val directory = Files.createTempDirectory("arzip-eocd-test").toFile()
        val archive = directory.resolve("one.zip")
        try {
            createZip(archive, includeEntry = true)
            val result = ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            assertEquals(1, result.entryCount)
            assertEquals(1L, result.centralDirectorySize / 46L)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun acceptsValidEmptyZip() {
        val directory = Files.createTempDirectory("arzip-empty-eocd-test").toFile()
        val archive = directory.resolve("empty.zip")
        try {
            createZip(archive, includeEntry = false)
            val result = ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            assertEquals(0, result.entryCount)
            assertEquals(0L, result.centralDirectorySize)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsMultiDiskAndTooManyEntries() {
        val directory = Files.createTempDirectory("arzip-invalid-eocd-test").toFile()
        val archive = directory.resolve("one.zip")
        try {
            createZip(archive, includeEntry = true)
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(archive, 0, 1024 * 1024, 65_535)
            }
            mutateEocdShort(archive, fieldOffset = 4, value = 1)
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            }
        } finally {
            directory.deleteRecursively()
        }
    }



    @Test
    fun rejectsZip64Locator() {
        val directory = Files.createTempDirectory("arzip-zip64-locator-test").toFile()
        val archive = directory.resolve("zip64-locator.zip")
        try {
            createZip(archive, includeEntry = true)
            val original = archive.readBytes()
            val eocdOffset = original.size - 22
            val locator = byteArrayOf(
                0x50, 0x4b, 0x06, 0x07, // ZIP64 locator signature
                0, 0, 0, 0,             // disk containing ZIP64 EOCD
                0, 0, 0, 0, 0, 0, 0, 0, // ZIP64 EOCD offset
                1, 0, 0, 0              // total disks
            )
            archive.writeBytes(original.copyOfRange(0, eocdOffset) + locator + original.copyOfRange(eocdOffset, original.size))
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsPrefixedEmptyZip() {
        val directory = Files.createTempDirectory("arzip-prefixed-empty-test").toFile()
        val archive = directory.resolve("prefixed-empty.zip")
        try {
            createZip(archive, includeEntry = false)
            val original = archive.readBytes()
            archive.writeBytes(byteArrayOf(1, 2, 3, 4) + original)
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsCorruptCentralDirectoryAndNonZipInput() {
        val directory = Files.createTempDirectory("arzip-corrupt-eocd-test").toFile()
        val archive = directory.resolve("one.zip")
        val nonZip = directory.resolve("not-zip.bin")
        try {
            createZip(archive, includeEntry = true)
            val result = ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            RandomAccessFile(archive, "rw").use { file ->
                file.seek(result.centralDirectoryOffset)
                file.write(byteArrayOf(0, 0, 0, 0))
            }
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(archive, 20, 1024 * 1024, 65_535)
            }
            FileOutputStream(nonZip).use { it.write("not a zip".toByteArray()) }
            assertThrows(IllegalArgumentException::class.java) {
                ZipEndRecordReader.read(nonZip, 20, 1024 * 1024, 65_535)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun createZip(file: File, includeEntry: Boolean) {
        ZipOutputStream(FileOutputStream(file)).use { output ->
            if (includeEntry) {
                output.putNextEntry(ZipEntry("hello.txt"))
                output.write("hello".toByteArray())
                output.closeEntry()
            }
        }
    }

    private fun mutateEocdShort(file: File, fieldOffset: Long, value: Int) {
        RandomAccessFile(file, "rw").use { input ->
            val eocdOffset = input.length() - 22L
            input.seek(eocdOffset + fieldOffset)
            input.write(value and 0xff)
            input.write((value shr 8) and 0xff)
        }
    }
}
