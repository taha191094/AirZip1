package com.arzip.app.archive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class StandardZipSmokeTest {

    @Test
    fun roundTripsUnicodeFileAndEmptyDirectory() {
        val expected = "ArZip ZIP smoke test — فشرده‌سازی فارسی 📦".toByteArray(Charsets.UTF_8)
        val archiveBytes = ByteArrayOutputStream()

        ZipOutputStream(archiveBytes).use { writer ->
            writer.putNextEntry(ZipEntry("پوشهٔ خالی/"))
            writer.closeEntry()
            writer.putNextEntry(ZipEntry("گزارش/نمونه فارسی.txt"))
            writer.write(expected)
            writer.closeEntry()
        }

        ZipInputStream(ByteArrayInputStream(archiveBytes.toByteArray())).use { reader ->
            val emptyDirectory = reader.nextEntry
            assertEquals("پوشهٔ خالی/", emptyDirectory.name)
            assertTrue(emptyDirectory.isDirectory)
            assertTrue(reader.readBytes().isEmpty())

            val file = reader.nextEntry
            assertEquals("گزارش/نمونه فارسی.txt", file.name)
            assertArrayEquals(expected, reader.readBytes())
            assertNull(reader.nextEntry)
        }
    }

    @Test
    fun acceptsAnEmptyStandardZip() {
        val archiveBytes = ByteArrayOutputStream()
        ZipOutputStream(archiveBytes).use { }
        ZipInputStream(ByteArrayInputStream(archiveBytes.toByteArray())).use { reader ->
            assertNull(reader.nextEntry)
        }
    }
}
