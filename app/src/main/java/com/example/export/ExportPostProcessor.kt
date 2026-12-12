package com.example.export

import com.example.data.GradingParams
import java.io.File

/**
 * Pipeline extension point executed after Media3 Transformer finishes writing the HDR10 MP4
 * and before committing the final asset to MediaStore (Movies/RyzenDVStudio).
 *
 * TODO (Phase 2 - Dolby Vision / RPU Integration):
 * Plug in FFmpeg / dovi_tool post-processing here:
 * 1. Extract the HEVC Main10 elementary stream from [hdr10Mp4File].
 * 2. Generate dynamic RPU metadata (Dolby Vision Profile 8.1 / 8.4) using graded luminance stats.
 * 3. Inject RPU NALUs via dovi_tool and remux with the untouched audio track into a new MP4.
 */
interface ExportPostProcessor {
    suspend fun process(hdr10Mp4File: File, params: GradingParams): File
}

/**
 * Phase 1 implementation: HDR10 output only. Passes the Transformer output directly to MediaStore.
 */
class Phase1Hdr10PassThroughPostProcessor : ExportPostProcessor {
    override suspend fun process(hdr10Mp4File: File, params: GradingParams): File {
        // Phase 1: No DV/RPU post-processing. Return HDR10 MP4 unchanged.
        return hdr10Mp4File
    }
}
