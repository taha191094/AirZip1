package com.arzip.app.archive

import java.io.File
import java.io.RandomAccessFile

/** Fixed-size metadata used to bound sequential ZIP streaming without parsing the central directory. */
data class ZipEndRecord(
    val entryCount: Int,
    val centralDirectoryOffset: Long,
    val centralDirectorySize: Long,
    val recordOffset: Long
)

/**
 * Reads only the classic ZIP End of Central Directory (EOCD) record.
 * ZIP64 and multi-disk archives are intentionally unsupported in this first release.
 */
object ZipEndRecordReader {
    private const val EOCD_SIGNATURE = 0x06054b50L
    private const val CENTRAL_DIRECTORY_SIGNATURE = 0x02014b50L
    private const val LOCAL_FILE_SIGNATURE = 0x04034b50L
    private const val ZIP64_LOCATOR_SIGNATURE = 0x07064b50L
    private const val EOCD_FIXED_SIZE = 22
    private const val MAX_COMMENT_BYTES = 65_535

    fun read(
        file: File,
        maxEntries: Int,
        maxCentralDirectoryBytes: Long,
        maxCentralDirectoryGap: Long
    ): ZipEndRecord {
        RandomAccessFile(file, "r").use { input ->
            val fileLength = input.length()
            require(fileLength >= EOCD_FIXED_SIZE) { "ساختار فایل ZIP معتبر نیست." }
            val tailLength = minOf(fileLength, (EOCD_FIXED_SIZE + MAX_COMMENT_BYTES).toLong()).toInt()
            val tail = ByteArray(tailLength)
            val tailStart = fileLength - tailLength
            input.seek(tailStart)
            input.readFully(tail)

            fun unsignedShort(offset: Int): Int {
                return (tail[offset].toInt() and 0xff) or
                    ((tail[offset + 1].toInt() and 0xff) shl 8)
            }

            fun unsignedInt(offset: Int): Long {
                return unsignedShort(offset).toLong() or (unsignedShort(offset + 2).toLong() shl 16)
            }

            for (offset in tail.size - EOCD_FIXED_SIZE downTo 0) {
                if (unsignedInt(offset) != EOCD_SIGNATURE) continue
                val commentLength = unsignedShort(offset + 20)
                if (offset + EOCD_FIXED_SIZE + commentLength != tail.size) continue

                val diskNumber = unsignedShort(offset + 4)
                val centralDirectoryDisk = unsignedShort(offset + 6)
                val entriesOnDisk = unsignedShort(offset + 8)
                val totalEntries = unsignedShort(offset + 10)
                val centralDirectorySize = unsignedInt(offset + 12)
                val centralDirectoryOffset = unsignedInt(offset + 16)
                val absoluteEocdOffset = tailStart + offset

                // A ZIP64 locator, when present, is exactly 20 bytes before the classic EOCD.
                if (absoluteEocdOffset >= 20L) {
                    val locator = ByteArray(20)
                    input.seek(absoluteEocdOffset - 20L)
                    input.readFully(locator)
                    fun locatorUnsignedInt(start: Int): Long =
                        (locator[start].toLong() and 0xffL) or
                            ((locator[start + 1].toLong() and 0xffL) shl 8) or
                            ((locator[start + 2].toLong() and 0xffL) shl 16) or
                            ((locator[start + 3].toLong() and 0xffL) shl 24)
                    if (locatorUnsignedInt(0) == ZIP64_LOCATOR_SIGNATURE &&
                        locatorUnsignedInt(4) == 0L && locatorUnsignedInt(16) == 1L) {
                        throw IllegalArgumentException("آرشیو ZIP64 پشتیبانی نمی‌شود.")
                    }
                }

                require(diskNumber == 0 && centralDirectoryDisk == 0 && entriesOnDisk == totalEntries) {
                    "آرشیو چندبخشی پشتیبانی نمی‌شود."
                }
                require(totalEntries != 0xffff && centralDirectorySize != 0xffffffffL &&
                    centralDirectoryOffset != 0xffffffffL) {
                    "آرشیو ZIP64 پشتیبانی نمی‌شود."
                }
                require(totalEntries <= maxEntries) { "آرشیو بیش از تعداد فایل مجاز دارد." }
                require(centralDirectorySize <= maxCentralDirectoryBytes) {
                    "فهرست داخلی آرشیو بیش از حد بزرگ است."
                }

                val centralDirectoryEnd = centralDirectoryOffset + centralDirectorySize
                require(centralDirectoryEnd <= absoluteEocdOffset) {
                    "ساختار فهرست داخلی آرشیو معتبر نیست."
                }
                require(absoluteEocdOffset - centralDirectoryEnd <= maxCentralDirectoryGap) {
                    "ساختار آرشیو پشتیبانی نمی‌شود یا آسیب دیده است."
                }

                if (totalEntries == 0) {
                    require(centralDirectorySize == 0L && centralDirectoryOffset == 0L && absoluteEocdOffset == 0L) {
                        "ساختار آرشیو خالی معتبر نیست."
                    }
                } else {
                    require(centralDirectorySize >= totalEntries.toLong() * 46L) {
                        "اندازهٔ فهرست داخلی آرشیو با تعداد ورودی‌ها سازگار نیست."
                    }
                    require(centralDirectoryOffset + 4L <= fileLength) {
                        "آغاز فهرست داخلی آرشیو خارج از فایل است."
                    }
                    input.seek(centralDirectoryOffset)
                    require(readUnsignedInt(input) == CENTRAL_DIRECTORY_SIGNATURE) {
                        "امضای فهرست داخلی آرشیو معتبر نیست."
                    }
                    input.seek(0L)
                    require(readUnsignedInt(input) == LOCAL_FILE_SIGNATURE) {
                        "آرشیو خوداجرا یا دارای پیشوند پشتیبانی نمی‌شود."
                    }
                }

                return ZipEndRecord(
                    entryCount = totalEntries,
                    centralDirectoryOffset = centralDirectoryOffset,
                    centralDirectorySize = centralDirectorySize,
                    recordOffset = absoluteEocdOffset
                )
            }
        }
        throw IllegalArgumentException("پایان‌نامهٔ معتبر ZIP پیدا نشد؛ فایل ممکن است ناقص یا خراب باشد.")
    }

    private fun readUnsignedInt(input: RandomAccessFile): Long {
        val first = input.read()
        val second = input.read()
        val third = input.read()
        val fourth = input.read()
        require(first >= 0 && second >= 0 && third >= 0 && fourth >= 0) {
            "ساختار فایل ZIP ناقص است."
        }
        return first.toLong() or (second.toLong() shl 8) or
            (third.toLong() shl 16) or (fourth.toLong() shl 24)
    }
}
