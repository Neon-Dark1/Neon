package com.example.export

import android.content.Context
import android.media.MediaCodecInfo
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

/**
 * Custom Codec.EncoderFactory that enforces HEVC Main10 (10-bit), BT.2020, ST.2084 PQ,
 * and embeds CTA-861.3 HDR10 static metadata (MaxCLL, MaxFALL, mastering display).
 */
@UnstableApi
class Hdr10EncoderFactory(
    context: Context,
    private val targetFps: Int,
    private val peakBrightnessNits: Int,
    private val diffuseWhiteNits: Int,
    private val targetBitrateBps: Int
) : Codec.EncoderFactory {

    private val delegate: DefaultEncoderFactory = DefaultEncoderFactory.Builder(context)
        .setEnableFallback(false)
        .setRequestedVideoEncoderSettings(
            VideoEncoderSettings.Builder()
                .setBitrate(targetBitrateBps)
                .setEncodingProfileLevel(
                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                    VideoEncoderSettings.NO_VALUE
                )
                .build()
        )
        .build()

    override fun createForAudioEncoding(format: Format): Codec {
        return delegate.createForAudioEncoding(format)
    }

    override fun createForVideoEncoding(format: Format): Codec {
        val hdrStaticInfo = Hdr10Metadata.buildStaticInfoBytes(
            peakBrightnessNits = peakBrightnessNits,
            diffuseWhiteNits = diffuseWhiteNits
        )
        val hdr10ColorInfo = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .setHdrStaticInfo(hdrStaticInfo)
            .build()

        val hdrFormat = format.buildUpon()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setColorInfo(hdr10ColorInfo)
            .setFrameRate(targetFps.toFloat())
            .setAverageBitrate(targetBitrateBps)
            .build()

        return try {
            delegate.createForVideoEncoding(hdrFormat)
        } catch (_: Exception) {
            // Fallback to HEVCProfileMain10 if encoder rejects HEVCProfileMain10HDR10 level negotiation
            val main10Fallback = DefaultEncoderFactory.Builder(delegateContextFallback)
                .setEnableFallback(true)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(targetBitrateBps)
                        .setEncodingProfileLevel(
                            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                            VideoEncoderSettings.NO_VALUE
                        )
                        .build()
                )
                .build()
            main10Fallback.createForVideoEncoding(hdrFormat)
        }
    }

    private val delegateContextFallback: Context = context.applicationContext

    override fun audioNeedsEncoding(): Boolean = delegate.audioNeedsEncoding()

    override fun videoNeedsEncoding(): Boolean = true

    companion object {
        fun computeRecommendedBitrate(width: Int, height: Int, fps: Int): Int {
            val pixels = width.toLong() * height.toLong()
            val base1080p30 = 18_000_000L
            val refPixels = 1920L * 1080L
            val pixelRatio = (pixels.toDouble() / refPixels.toDouble()).coerceIn(0.4, 4.5)
            val fpsRatio = (fps / 30.0).coerceIn(0.8, 2.0)
            return (base1080p30 * pixelRatio * fpsRatio).toInt().coerceIn(8_000_000, 60_000_000)
        }
    }
}
