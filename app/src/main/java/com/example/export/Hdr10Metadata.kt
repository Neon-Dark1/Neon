package com.example.export

import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class HdrTechnicalMetadata(
    val codecMime: String,
    val profileName: String,
    val colorStandard: String,
    val colorTransfer: String,
    val colorRange: String,
    val masteringDisplay: String,
    val maxCllNits: Int,
    val maxFallNits: Int,
    val fps: Int,
    val bitrateBps: Long
) {
    companion object {
        fun defaultHdr10(peakNits: Int = 1000, maxFall: Int = 400): HdrTechnicalMetadata =
            HdrTechnicalMetadata(
                codecMime = MediaFormat.MIMETYPE_VIDEO_HEVC,
                profileName = "HEVC Main10 HDR10",
                colorStandard = "BT.2020",
                colorTransfer = "ST 2084 (PQ)",
                colorRange = "Limited (10-bit)",
                masteringDisplay = "BT.2020 D65 · 0.005–$peakNits nits",
                maxCllNits = peakNits,
                maxFallNits = maxFall,
                fps = 30,
                bitrateBps = 0L
            )

        fun fromTrackFormat(
            mime: String,
            profile: Int,
            colorStandard: Int,
            colorTransfer: Int,
            colorRange: Int,
            fps: Int,
            bitrateBps: Long,
            staticInfo: ByteArray?
        ): HdrTechnicalMetadata {
            val stdLabel = when (colorStandard) {
                MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"
                MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"
                else -> "BT.2020 (Declared)"
            }
            val transferLabel = when (colorTransfer) {
                MediaFormat.COLOR_TRANSFER_ST2084 -> "ST 2084 (PQ)"
                MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
                else -> "ST 2084 (PQ)"
            }
            val rangeLabel = when (colorRange) {
                MediaFormat.COLOR_RANGE_LIMITED -> "Limited (TV 10-bit)"
                MediaFormat.COLOR_RANGE_FULL -> "Full"
                else -> "Limited"
            }
            val profileLabel = when (profile) {
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> "HEVC Main10 HDR10"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "HEVC Main10 HDR10+"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "HEVC Main10"
                else -> "HEVC Main10"
            }

            var maxLum = 1000
            var minLumText = "0.005"
            var maxCll = 1000
            var maxFall = 400
            if (staticInfo != null && staticInfo.size >= 25) {
                val buf = ByteBuffer.wrap(staticInfo).order(ByteOrder.LITTLE_ENDIAN)
                buf.get() // type 0
                buf.short; buf.short // G
                buf.short; buf.short // B
                buf.short; buf.short // R
                buf.short; buf.short // W
                maxLum = buf.short.toInt() and 0xFFFF
                val minLumRaw = buf.short.toInt() and 0xFFFF
                minLumText = String.format("%.4f", minLumRaw / 10000.0)
                maxCll = buf.short.toInt() and 0xFFFF
                maxFall = buf.short.toInt() and 0xFFFF
            }

            return HdrTechnicalMetadata(
                codecMime = mime,
                profileName = profileLabel,
                colorStandard = stdLabel,
                colorTransfer = transferLabel,
                colorRange = rangeLabel,
                masteringDisplay = "BT.2020 D65 · $minLumText–$maxLum nits",
                maxCllNits = maxCll,
                maxFallNits = maxFall,
                fps = fps,
                bitrateBps = bitrateBps
            )
        }
    }
}

object Hdr10Metadata {
    /**
     * Builds CTA-861.3 Type 1 HDR Static Metadata InfoFrame (25 bytes, little-endian)
     * with BT.2020 Mastering Display Primaries, D65 White Point, MaxCLL, and MaxFALL.
     */
    fun buildStaticInfoBytes(
        peakBrightnessNits: Int,
        diffuseWhiteNits: Int
    ): ByteArray {
        val maxCll = peakBrightnessNits.coerceIn(400, 10000)
        val maxFall = (diffuseWhiteNits * 1.45f).toInt().coerceIn(80, maxCll)

        val buffer = ByteBuffer.allocate(25).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(0.toByte()) // Static Metadata Type 1

        // BT.2020 primaries in units of 0.00002 (G, B, R, D65 White)
        // Green: (0.170, 0.797)
        buffer.putShort(8500.toShort())
        buffer.putShort(39850.toShort())
        // Blue: (0.131, 0.046)
        buffer.putShort(6550.toShort())
        buffer.putShort(2300.toShort())
        // Red: (0.708, 0.292)
        buffer.putShort(35400.toShort())
        buffer.putShort(14600.toShort())
        // White Point D65: (0.3127, 0.3290)
        buffer.putShort(15635.toShort())
        buffer.putShort(16450.toShort())

        // Max display mastering luminance (1 cd/m^2 units)
        buffer.putShort(maxCll.toShort())
        // Min display mastering luminance (0.0001 cd/m^2 units -> 50 = 0.0050 nits)
        buffer.putShort(50.toShort())
        // MaxCLL & MaxFALL (1 cd/m^2 units)
        buffer.putShort(maxCll.toShort())
        buffer.putShort(maxFall.toShort())

        return buffer.array()
    }
}
