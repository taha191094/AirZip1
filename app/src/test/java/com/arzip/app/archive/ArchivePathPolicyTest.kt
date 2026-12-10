package com.arzip.app.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchivePathPolicyTest {
    @Test
    fun acceptsSafeNestedPath() {
        assertEquals("documents/notes.txt", ArchivePathPolicy.safeEntryPath("documents/notes.txt"))
    }

    @Test
    fun normalizesWindowsSeparators() {
        assertEquals("folder/image.png", ArchivePathPolicy.safeEntryPath("folder\\image.png"))
    }

    @Test
    fun rejectsParentTraversal() {
        assertNull(ArchivePathPolicy.safeEntryPath("../outside.txt"))
        assertNull(ArchivePathPolicy.safeEntryPath("folder/../../outside.txt"))
    }

    @Test
    fun rejectsAbsolutePaths() {
        assertNull(ArchivePathPolicy.safeEntryPath("/storage/emulated/0/private.txt"))
        assertNull(ArchivePathPolicy.safeEntryPath("C:\\private\\file.txt"))
        assertNull(ArchivePathPolicy.safeEntryPath("\\\\server\\share\\file.txt"))
    }

    @Test
    fun rejectsBlankAndControlCharacterNames() {
        assertNull(ArchivePathPolicy.safeEntryPath(""))
        assertNull(ArchivePathPolicy.safeEntryPath("folder/\u0000file.txt"))
    }

    @Test
    fun generatesNonConflictingNamesAndPreservesExtension() {
        val used = mutableSetOf("image.png", "image (2).png")
        assertEquals("image (3).png", ArchivePathPolicy.uniqueFileName("image.png") { it in used })
    }
}
