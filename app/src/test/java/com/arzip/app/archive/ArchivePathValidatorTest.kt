package com.arzip.app.archive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivePathValidatorTest {
    @Test
    fun acceptsNormalRelativePaths() {
        assertTrue(ArchivePathValidator.isSafe("photos/2026/image.jpg"))
        assertTrue(ArchivePathValidator.isSafe("گزارش نهایی.pdf"))
        assertTrue(ArchivePathValidator.isSafe("folder/subfolder/"))
    }

    @Test
    fun rejectsTraversalAndAbsolutePaths() {
        assertFalse(ArchivePathValidator.isSafe("../outside.txt"))
        assertFalse(ArchivePathValidator.isSafe("folder/../../outside.txt"))
        assertFalse(ArchivePathValidator.isSafe("/storage/emulated/0/file.txt"))
        assertFalse(ArchivePathValidator.isSafe("C:\\Windows\\system.ini"))
        assertFalse(ArchivePathValidator.isSafe("folder/" + "a".repeat(256)))
        assertFalse(ArchivePathValidator.isSafe("folder/./secret.txt"))
        assertFalse(ArchivePathValidator.isSafe((1..65).joinToString("/") { "d" } + "/file.txt"))
        assertFalse(ArchivePathValidator.isSafe("a".repeat(513)))
        assertFalse(ArchivePathValidator.isSafe("folder//secret.txt"))
        assertFalse(ArchivePathValidator.isSafe("folder/\u007fsecret.txt"))
    }

    @Test
    fun rejectsEmptyAndNullByteNames() {
        assertFalse(ArchivePathValidator.isSafe(""))
        assertFalse(ArchivePathValidator.isSafe("folder/\u0000evil"))
    }
}
