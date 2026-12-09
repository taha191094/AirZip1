package com.arzip.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveNameTest {

    @Test
    fun appendsZipExtensionWhenMissing() {
        assertEquals("reports.zip", ArchiveName.normalize("reports"))
    }

    @Test
    fun doesNotAppendExtensionTwice() {
        assertEquals("photos.ZIP", ArchiveName.normalize("photos.ZIP"))
    }

    @Test
    fun stripsDirectoriesAndUnsafeCharacters() {
        assertEquals("final_report.zip", ArchiveName.normalize("../../final:report"))
    }

    @Test
    fun usesSafeFallbackForBlankNames() {
        assertEquals("archive.zip", ArchiveName.normalize("  "))
    }

    @Test
    fun capsOutputNameLength() {
        val name = ArchiveName.normalize("a".repeat(200))
        assertEquals(94, name.length)
        assertEquals(".zip", name.takeLast(4))
    }
}
