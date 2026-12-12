package com.example.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display

object CodecCapabilityChecker {

    fun checkHevcMain10HardwareSupport(
        width: Int,
        height: Int,
        fps: Int
    ): CodecSupportStatus {
        if (width <= 0 || height <= 0) {
            return CodecSupportStatus(
                isSupported = false,
                reason = "Invalid video dimensions (${width}×${height})."
            )
        }

        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        val hevcEncoders = codecList.codecInfos.filter { info ->
            info.isEncoder &&
                info.isHardwareAccelerated &&
                !info.isSoftwareOnly &&
                info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }
        }

        if (hevcEncoders.isEmpty()) {
            return CodecSupportStatus(
                isSupported = false,
                reason = "No hardware HEVC (H.265) encoder was found on this device."
            )
        }

        var foundMain10Codec: String? = null
        var maxSupportedDesc = ""

        for (info in hevcEncoders) {
            val caps = runCatching {
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)
            }.getOrNull() ?: continue

            val hasMain10 = caps.profileLevels.any { pl ->
                pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                    pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
            }

            if (!hasMain10) continue
            foundMain10Codec = info.name

            val videoCaps = caps.videoCapabilities ?: continue
            val directSupported = videoCaps.areSizeAndRateSupported(width, height, fps.toDouble())
            val swappedSupported = videoCaps.areSizeAndRateSupported(height, width, fps.toDouble())

            if (directSupported || swappedSupported) {
                return CodecSupportStatus(
                    isSupported = true,
                    codecName = info.name
                )
            } else {
                val maxW = videoCaps.supportedWidths.upper
                val maxH = videoCaps.supportedHeights.upper
                val maxFps = videoCaps.supportedFrameRates.upper
                maxSupportedDesc = "Max supported: ${maxW}×${maxH} @ ${maxFps}fps."
            }
        }

        return if (foundMain10Codec == null) {
            CodecSupportStatus(
                isSupported = false,
                reason = "Hardware HEVC encoder exists, but 10-bit Main10 HDR10 profile is not supported on this GPU/SoC."
            )
        } else {
            CodecSupportStatus(
                isSupported = false,
                codecName = foundMain10Codec,
                reason = "Hardware HEVC Main10 ($foundMain10Codec) does not support ${width}×${height} @ ${fps}fps. $maxSupportedDesc Try lowering FPS."
            )
        }
    }

    fun isHdr10DisplaySupported(context: Context): Boolean {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val hdrCaps = display.hdrCapabilities ?: return false
        val supportedTypes = hdrCaps.supportedHdrTypes
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            display.isHdr && supportedTypes.contains(Display.HdrCapabilities.HDR_TYPE_HDR10)
        } else {
            supportedTypes.contains(Display.HdrCapabilities.HDR_TYPE_HDR10)
        }
    }
}
