package com.arzip.app

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedUriExtractorInstrumentedTest {
    @Test
    fun extractsSingleShareExtra() {
        val uri = Uri.parse("content://example.org/one.txt")
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri)

        assertEquals(listOf(uri), SharedUriExtractor.extract(intent))
    }

    @Test
    fun mergesMultipleShareExtraClipDataAndIntentDataWithoutDuplicates() {
        val first = Uri.parse("content://example.org/first.txt")
        val second = Uri.parse("content://example.org/second.txt")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, second))
            clipData = ClipData.newRawUri("first", first)
            data = second
        }

        assertEquals(listOf(first, second), SharedUriExtractor.extract(intent))
    }

    @Test
    fun nullIntentReturnsNoFiles() {
        assertEquals(emptyList<Uri>(), SharedUriExtractor.extract(null))
    }
}
