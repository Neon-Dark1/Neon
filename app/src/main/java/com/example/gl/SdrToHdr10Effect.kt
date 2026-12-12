package com.example.gl

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.data.GradingParams

/**
 * Media3 GlEffect wrapping SdrToHdr10ShaderProgram.
 * Holds a live GradingParams provider so ExoPlayer preview updates instantaneously when sliders move.
 */
@UnstableApi
class SdrToHdr10Effect(
    private val isPreviewToneMapped: Boolean,
    private val paramsProvider: () -> GradingParams
) : GlEffect {

    @Volatile
    private var activeProgram: SdrToHdr10ShaderProgram? = null

    fun updateParams(params: GradingParams) {
        activeProgram?.gradingParams = params
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return SdrToHdr10ShaderProgram(
            useHdr = useHdr,
            isPreviewToneMapped = isPreviewToneMapped,
            gradingParams = paramsProvider()
        ).also {
            activeProgram = it
        }
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}
