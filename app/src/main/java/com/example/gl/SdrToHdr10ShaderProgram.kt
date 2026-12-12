package com.example.gl

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import com.example.data.GradingParams
import java.io.IOException

/**
 * Custom OpenGL ES 3.0 shader program that transforms SDR frames into HDR10 (BT.2020 + ST 2084 PQ),
 * or into a tone-mapped preview approximation when rendered on an SDR-only display.
 */
@UnstableApi
class SdrToHdr10ShaderProgram(
    useHdr: Boolean,
    private val isPreviewToneMapped: Boolean,
    @Volatile var gradingParams: GradingParams
) : BaseGlShaderProgram(
    /* useHighPrecisionColorComponents = */ useHdr,
    /* texturePoolCapacity = */ 1
) {

    private val glProgram: GlProgram

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER_ES3, FRAGMENT_SHADER_ES3)
        } catch (e: GlUtil.GlException) {
            throw IllegalStateException("Failed to compile SDR-to-HDR10 GLSL ES 3.0 shader", e)
        } catch (e: IOException) {
            throw IllegalStateException("Failed to initialize GLSL program", e)
        }

        val identityMatrix = GlUtil.create4x4IdentityMatrix()
        glProgram.setFloatsUniform("uTransformationMatrix", identityMatrix)
        glProgram.setFloatsUniform("uTexTransformationMatrix", identityMatrix)
        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val params = gradingParams
        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        glProgram.setFloatUniform("uPeakNits", params.peakBrightnessNits)
        glProgram.setFloatUniform("uDiffuseWhite", params.diffuseWhiteNits)
        glProgram.setFloatUniform("uGamma", params.gamma)
        glProgram.setFloatUniform("uExposure", params.exposure)
        glProgram.setFloatUniform("uContrast", params.contrast)
        glProgram.setFloatUniform("uSaturation", params.saturation)
        glProgram.setFloatUniform("uHighlights", params.highlights)
        glProgram.setFloatUniform("uShadows", params.shadows)
        glProgram.setIntUniform("uCurveMode", params.curve.id)
        glProgram.setIntUniform("uPreviewToneMap", if (isPreviewToneMapped) 1 else 0)
        glProgram.bindAttributesAndUniforms()

        GLES30.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (_: GlUtil.GlException) {
            // Ignore GL teardown failures
        }
    }

    companion object {
        private const val VERTEX_SHADER_ES3 = """#version 300 es
in vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
out vec2 vTexSamplingCoord;

void main() {
    gl_Position = uTransformationMatrix * aFramePosition;
    vec4 texCoord = vec4(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
    vTexSamplingCoord = (uTexTransformationMatrix * texCoord).xy;
}
"""

        private const val FRAGMENT_SHADER_ES3 = """#version 300 es
precision highp float;

in vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;

uniform float uPeakNits;
uniform float uDiffuseWhite;
uniform float uGamma;
uniform float uExposure;
uniform float uContrast;
uniform float uSaturation;
uniform float uHighlights;
uniform float uShadows;
uniform int uCurveMode;       // 0 = BT.2446 Method A, 1 = Soft-knee, 2 = Linear
uniform int uPreviewToneMap;  // 1 = tone-map back to SDR sRGB for non-HDR preview panel

out vec4 fragColor;

// ITU-R BT.709 (Rec.709) -> ITU-R BT.2020 (Rec.2020) linear gamut conversion (column-major)
const mat3 BT709_TO_BT2020 = mat3(
    0.627404, 0.069097, 0.016391,
    0.329283, 0.919540, 0.088013,
    0.043313, 0.011362, 0.895595
);

// Inverse ITU-R BT.2020 -> BT.709 for SDR display preview approximation
const mat3 BT2020_TO_BT709 = mat3(
     1.660491, -0.124550, -0.018151,
    -0.587641,  1.132900, -0.100579,
    -0.072850, -0.008349,  1.118730
);

// SMPTE ST 2084 (PQ) OETF: linear nits [0..10000] -> PQ [0..1]
vec3 linearNitsToPq(vec3 nits) {
    vec3 L = clamp(nits / 10000.0, 0.0, 1.0);
    const float m1 = 0.1593017578125;
    const float m2 = 78.84375;
    const float c1 = 0.8359375;
    const float c2 = 18.8515625;
    const float c3 = 18.6875;
    vec3 Lm1 = pow(L, vec3(m1));
    return pow((c1 + c2 * Lm1) / (1.0 + c3 * Lm1), vec3(m2));
}

// BT.2446 Method A inverse mapping + Diffuse White / Peak anchoring
float mapLumaBt2446A(float lumaLin, float diffuseNits, float peakNits) {
    float E = pow(clamp(lumaLin, 0.0, 2.0), 1.0 / 2.4);
    float anchor = 0.72; // perceptual SDR diffuse reference
    float headroom = max(peakNits - diffuseNits, 100.0);
    float mapped;
    if (E <= anchor) {
        float t = E / anchor;
        mapped = diffuseNits * pow(t, 2.4);
    } else {
        float t = clamp((E - anchor) / (1.0 - anchor), 0.0, 1.8);
        float rho = 1.0 + 4.0 * (peakNits / 1000.0);
        float expPart = (pow(rho, t) - 1.0) / (rho - 1.0);
        mapped = diffuseNits + headroom * expPart;
    }
    return clamp(mapped, 0.0, peakNits);
}

// Soft-knee inverse mapping
float mapLumaSoftKnee(float lumaLin, float diffuseNits, float peakNits) {
    float baseNits = lumaLin * (diffuseNits * 1.45);
    float knee = peakNits * 0.62;
    if (baseNits <= knee) {
        return clamp(baseNits, 0.0, peakNits);
    }
    float excess = baseNits - knee;
    float span = max(peakNits - knee, 1.0);
    float shoulder = knee + span * tanh(excess / span);
    return clamp(shoulder, 0.0, peakNits);
}

// Linear luminance scaling anchored by diffuse white and peak
float mapLumaLinear(float lumaLin, float diffuseNits, float peakNits) {
    float scale = peakNits * (diffuseNits / 203.0);
    return clamp(lumaLin * scale, 0.0, peakNits);
}

void main() {
    vec4 tex = texture(uTexSampler, vTexSamplingCoord);
    vec3 sdr = clamp(tex.rgb, 0.0, 1.0);

    // 1. Linearize SDR using gamma slider
    vec3 lin709 = pow(max(sdr, vec3(0.0)), vec3(uGamma));

    // 2. Exposure
    lin709 *= uExposure;

    // 3. Shadows & Highlights tonal shaping
    float y0 = max(dot(lin709, vec3(0.2126, 0.7152, 0.0722)), 1e-6);
    float shadowMask = 1.0 - smoothstep(0.0, 0.35, y0);
    float highlightMask = smoothstep(0.40, 1.0, y0);
    float shadowGain = pow(2.0, uShadows * 1.15 * shadowMask);
    float highlightGain = pow(2.0, uHighlights * 1.15 * highlightMask);
    lin709 *= (shadowGain * highlightGain);

    // 4. Contrast around 18% mid-gray pivot
    lin709 = pow(max(lin709 / 0.18, vec3(0.00001)), vec3(uContrast)) * 0.18;

    // 5. Saturation in linear BT.709
    float luma709 = dot(lin709, vec3(0.2126, 0.7152, 0.0722));
    lin709 = max(vec3(0.0), mix(vec3(luma709), lin709, uSaturation));

    // 6. BT.709 -> BT.2020 gamut conversion
    vec3 lin2020 = max(vec3(0.0), BT709_TO_BT2020 * lin709);
    float luma2020 = max(dot(lin2020, vec3(0.2627, 0.6780, 0.0593)), 1e-6);

    // 7. SDR-to-HDR curve scaled by diffuse white and peak nits
    float targetNits;
    if (uCurveMode == 0) {
        targetNits = mapLumaBt2446A(luma2020, uDiffuseWhite, uPeakNits);
    } else if (uCurveMode == 1) {
        targetNits = mapLumaSoftKnee(luma2020, uDiffuseWhite, uPeakNits);
    } else {
        targetNits = mapLumaLinear(luma2020, uDiffuseWhite, uPeakNits);
    }

    vec3 hdr2020Nits = min(lin2020 * (targetNits / luma2020), vec3(uPeakNits));

    if (uPreviewToneMap == 1) {
        // Tone-mapped approximation for SDR displays so Studio preview accurately reflects grading
        vec3 normHdr = hdr2020Nits / max(uDiffuseWhite * 1.6, 1.0);
        vec3 mapped = normHdr / (1.0 + normHdr * (203.0 / max(uPeakNits, 400.0)));
        vec3 preview709 = clamp(BT2020_TO_BT709 * mapped, 0.0, 1.0);
        vec3 srgbPreview = pow(preview709, vec3(1.0 / 2.2));
        fragColor = vec4(srgbPreview, tex.a);
    } else {
        // 8. Encode into ST 2084 (PQ)
        vec3 pq = linearNitsToPq(hdr2020Nits);
        fragColor = vec4(pq, tex.a);
    }
}
"""
    }
}
