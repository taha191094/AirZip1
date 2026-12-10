package com.arzip.app.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class MediaInfo(
    val videoMimeType: String? = null,
    val audioMimeType: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoBitrateBps: Int = 0,
    val audioBitrateBps: Int = 0,
    val durationMs: Long = 0L,
    val sourceBytes: Long = 0L
) {
    val hasVideo: Boolean get() = videoMimeType?.startsWith("video/") == true
    val hasAudio: Boolean get() = audioMimeType?.startsWith("audio/") == true
    val isValid: Boolean get() = hasVideo || hasAudio
}

enum class MediaQuality(
    val videoBitrateRatio: Float,
    val maximumAudioBitrateBps: Int,
    val title: String
) {
    SMALL(0.52f, 80_000, "کم‌حجم"),
    BALANCED(0.72f, 112_000, "متعادل"),
    HIGH(0.88f, 160_000, "کیفیت بالا")
}

data class MediaCompressionOptions(
    val quality: MediaQuality = MediaQuality.BALANCED,
    /** 0 keeps the source height; otherwise the requested height is only a maximum. */
    val targetVideoHeight: Int = 720
)

data class MediaCompressionPlan(
    val outputVideoHeight: Int,
    val targetVideoBitrateBps: Int?,
    val targetAudioBitrateBps: Int?,
    val videoBitrateEstimated: Boolean
)

object MediaCompressionPlanner {
    fun create(info: MediaInfo, options: MediaCompressionOptions): MediaCompressionPlan {
        require(info.isValid) { "فایل انتخاب‌شده دارای مسیر صوتی یا تصویری قابل‌پردازش نیست." }
        require(options.targetVideoHeight >= 0) { "ارتفاع خروجی نمی‌تواند منفی باشد." }

        val outputHeight = if (!info.hasVideo || info.videoHeight <= 0) {
            0
        } else if (options.targetVideoHeight <= 0) {
            info.videoHeight
        } else {
            min(info.videoHeight, options.targetVideoHeight)
        }

        val estimated = info.hasVideo && info.videoBitrateBps <= 0
        val videoBitrate = if (!info.hasVideo) {
            null
        } else {
            val sourceBitrate = info.videoBitrateBps.takeIf { it > 0 }
                ?: estimateVideoBitrate(info.videoWidth, info.videoHeight)
            val heightRatio = if (info.videoHeight > 0 && outputHeight > 0) {
                outputHeight.toDouble() / info.videoHeight.toDouble()
            } else {
                1.0
            }
            val scaleRatio = heightRatio * heightRatio
            val requested = (sourceBitrate * options.quality.videoBitrateRatio * scaleRatio)
                .roundToInt()
            // Never request a larger video bitrate than the measured or estimated source bitrate.
            min(sourceBitrate, max(64_000, requested))
        }

        val audioBitrate = if (!info.hasAudio) {
            null
        } else {
            val sourceBitrate = info.audioBitrateBps.takeIf { it > 0 }
                ?: options.quality.maximumAudioBitrateBps
            min(sourceBitrate, options.quality.maximumAudioBitrateBps).coerceAtLeast(32_000)
        }

        return MediaCompressionPlan(
            outputVideoHeight = outputHeight,
            targetVideoBitrateBps = videoBitrate,
            targetAudioBitrateBps = audioBitrate,
            videoBitrateEstimated = estimated
        )
    }

    private fun estimateVideoBitrate(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1_000_000
        return (width.toLong() * height.toLong() * 3L)
            .coerceIn(200_000L, 30_000_000L)
            .toInt()
    }
}

@OptIn(UnstableApi::class)
object MediaOptimizer {
    /**
     * Reads media tracks without decoding the media. The extractor is always released,
     * including when the file provider or container is malformed.
     */
    @Throws(IOException::class)
    fun inspect(context: Context, uri: Uri): MediaInfo {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var videoMime: String? = null
            var audioMime: String? = null
            var width = 0
            var height = 0
            var videoBitrate = 0
            var audioBitrate = 0
            var durationUs = 0L

            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                val trackDuration = safeLong(format, MediaFormat.KEY_DURATION)
                if (trackDuration > durationUs) durationUs = trackDuration

                when {
                    videoMime == null && mime.startsWith("video/") -> {
                        videoMime = mime
                        width = safeInt(format, MediaFormat.KEY_WIDTH)
                        height = safeInt(format, MediaFormat.KEY_HEIGHT)
                        videoBitrate = safeInt(format, MediaFormat.KEY_BIT_RATE)
                    }
                    audioMime == null && mime.startsWith("audio/") -> {
                        audioMime = mime
                        audioBitrate = safeInt(format, MediaFormat.KEY_BIT_RATE)
                    }
                }
            }

            val info = MediaInfo(
                videoMimeType = videoMime,
                audioMimeType = audioMime,
                videoWidth = width,
                videoHeight = height,
                videoBitrateBps = videoBitrate,
                audioBitrateBps = audioBitrate,
                durationMs = durationUs / 1_000L
            )
            if (!info.isValid) {
                throw IOException("این فایل، مسیر صوتی یا تصویری پشتیبانی‌شده‌ای ندارد.")
            }
            return info
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw IOException("خواندن مشخصات فایل رسانه‌ای ممکن نشد: ${error.localizedMessage ?: "قالب نامعتبر"}", error)
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun createEditedMediaItem(
        uri: Uri,
        info: MediaInfo,
        plan: MediaCompressionPlan
    ): EditedMediaItem {
        val videoEffects = mutableListOf<Effect>()
        if (info.hasVideo && plan.outputVideoHeight > 0 &&
            info.videoHeight > 0 && plan.outputVideoHeight < info.videoHeight
        ) {
            videoEffects += Presentation.createForHeight(plan.outputVideoHeight)
        }

        return EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()
    }

    fun createTransformer(
        context: Context,
        info: MediaInfo,
        plan: MediaCompressionPlan,
        listener: Transformer.Listener
    ): Transformer {
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setEnableFallback(true)
            .apply {
                plan.targetVideoBitrateBps?.let { bitrate ->
                    setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(bitrate).build()
                    )
                }
                plan.targetAudioBitrateBps?.let { bitrate ->
                    setRequestedAudioEncoderSettings(
                        AudioEncoderSettings.Builder().setBitrate(bitrate).build()
                    )
                }
            }
            .build()

        val builder = Transformer.Builder(context)
            .setEncoderFactory(encoderFactory)
            .addListener(listener)

        if (info.hasVideo) builder.setVideoMimeType(MimeTypes.VIDEO_H264)
        if (info.hasAudio) builder.setAudioMimeType(MimeTypes.AUDIO_AAC)

        return builder.build()
    }

    private fun safeInt(format: MediaFormat, key: String): Int =
        runCatching {
            if (format.containsKey(key)) format.getInteger(key) else 0
        }.getOrDefault(0).coerceAtLeast(0)

    private fun safeLong(format: MediaFormat, key: String): Long =
        runCatching {
            if (format.containsKey(key)) format.getLong(key) else 0L
        }.getOrDefault(0L).coerceAtLeast(0L)
}
