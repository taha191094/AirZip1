package com.arzip.app

import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Reads the URI shapes used by Android's Sharesheet and Storage Access Framework.
 * Duplicate URIs are removed while retaining the order supplied by the sender.
 */
internal object SharedUriExtractor {
    fun extract(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val result = linkedSetOf<Uri>()

        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let(result::add)
            }
        }
        intent.data?.let(result::add)

        // SEND and SEND_MULTIPLE use different Parcelable shapes under EXTRA_STREAM.
        // Some third-party apps send an unexpected shape, so one bad extra must not crash startup.
        runCatching { readSingleUri(intent) }.getOrNull()?.let(result::add)
        runCatching { readMultipleUris(intent) }.getOrNull()?.forEach(result::add)

        return result.toList()
    }

    private fun readSingleUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }

    private fun readMultipleUris(intent: Intent): ArrayList<Uri>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        }
}
