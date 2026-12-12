package com.example.data

enum class ToneCurve(
    val id: Int,
    val label: String,
    val shortDesc: String
) {
    BT2446_A(
        id = 0,
        label = "BT.2446 Method A",
        shortDesc = "ITU broadcast SDR-to-HDR expansion preserving midtones and natural skin tones."
    ),
    SOFT_KNEE(
        id = 1,
        label = "Soft-knee",
        shortDesc = "Smooth shoulder roll-off above diffuse white for gentle specular highlight bloom."
    ),
    LINEAR(
        id = 2,
        label = "Linear",
        shortDesc = "Direct linear luminance scaling from diffuse white toward target peak brightness."
    )
}

enum class FpsOption(val label: String, val fpsValue: Int?) {
    ORIGINAL("Original", null),
    FPS_30("30 fps", 30),
    FPS_60("60 fps", 60)
}

data class GradingParams(
    val peakBrightnessNits: Float = 1000f,
    val diffuseWhiteNits: Float = 203f,
    val gamma: Float = 2.40f,
    val exposure: Float = 1.0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val highlights: Float = 0.0f,
    val shadows: Float = 0.0f,
    val curve: ToneCurve = ToneCurve.BT2446_A,
    val fpsOption: FpsOption = FpsOption.ORIGINAL
)

enum class GradingControlId {
    PEAK_BRIGHTNESS,
    DIFFUSE_WHITE,
    GAMMA,
    EXPOSURE,
    CONTRAST,
    SATURATION,
    HIGHLIGHTS,
    SHADOWS
}

data class GradingControlMeta(
    val id: GradingControlId,
    val title: String,
    val unit: String,
    val range: ClosedFloatingPointRange<Float>,
    val defaultValue: Float,
    val pros: String,
    val risks: String,
    val beginnerTip: String
)

object GradingControlSpecs {
    val all: List<GradingControlMeta> = listOf(
        GradingControlMeta(
            id = GradingControlId.PEAK_BRIGHTNESS,
            title = "Target Peak Brightness",
            unit = "nits",
            range = 400f..1000f,
            defaultValue = 1000f,
            pros = "Defines maximum HDR specular luminance and mastering MaxCLL headroom for bright skies, reflections, and neon accents.",
            risks = "Setting 1000 nits on flat low-contrast footage can make specular highlights feel harsh or clipped on dimmer 400-nit panels.",
            beginnerTip = "Leave at 1000 nits for OLED phones and modern HDR TVs; drop to 600–700 nits for softer indoor scenes."
        ),
        GradingControlMeta(
            id = GradingControlId.DIFFUSE_WHITE,
            title = "Diffuse White",
            unit = "nits",
            range = 80f..300f,
            defaultValue = 203f,
            pros = "Anchors paper white, faces, and midtones at an exact nit level so normal objects feel comfortable without eye strain.",
            risks = "Values above 260 nits compress HDR headroom and make the entire frame look over-bright and washed out.",
            beginnerTip = "203 nits is the ITU-R BT.2408 broadcast standard. Keep between 180 and 220 nits for natural brightness."
        ),
        GradingControlMeta(
            id = GradingControlId.GAMMA,
            title = "Gamma (EOTF Linearize)",
            unit = "",
            range = 1.50f..2.80f,
            defaultValue = 2.40f,
            pros = "Controls how incoming SDR gamma is decoded to linear light before BT.2020 expansion, shaping shadow depth.",
            risks = "Too low (<1.90) lifts shadows into milky gray and reveals SDR compression noise; too high (>2.65) crushes dark detail.",
            beginnerTip = "Start at 2.40 (BT.1886 studio reference). Lower slightly to 2.20 if your source clip was shot outdoors in daylight."
        ),
        GradingControlMeta(
            id = GradingControlId.EXPOSURE,
            title = "Exposure",
            unit = "x",
            range = 0.50f..2.00f,
            defaultValue = 1.00f,
            pros = "Clean linear-light gain multiplier that brightens or darkens the scene uniformly before curve mapping.",
            risks = "Pushing exposure past 1.4x on bright daytime video can push skin tones into the specular highlight zone.",
            beginnerTip = "Adjust in small 0.05x steps to fix underexposed night clips before touching Highlights or Shadows."
        ),
        GradingControlMeta(
            id = GradingControlId.CONTRAST,
            title = "Contrast",
            unit = "x",
            range = 0.50f..1.50f,
            defaultValue = 1.00f,
            pros = "Pivots luminance around mid-gray (18% linear) to add punch and separation between subjects and backgrounds.",
            risks = "High contrast (>1.25) combined with high peak nits can lose subtle cloud textures and deep jacket folds.",
            beginnerTip = "Try 1.05–1.15 for cinematic punch, or 0.90 if your phone camera already baked in heavy contrast."
        ),
        GradingControlMeta(
            id = GradingControlId.SATURATION,
            title = "Saturation",
            unit = "x",
            range = 0.00f..2.00f,
            defaultValue = 1.00f,
            pros = "Expands color richness inside the wide BT.2020 gamut so reds, foliage, and sunsets feel vivid in HDR.",
            risks = "Exceeding 1.35x often makes skin tones look overly orange and pushes neon signs out of natural gamut.",
            beginnerTip = "Keep between 1.00 and 1.15. BT.2020 expansion already gives a cleaner, richer color volume than SDR."
        ),
        GradingControlMeta(
            id = GradingControlId.HIGHLIGHTS,
            title = "Highlights",
            unit = "",
            range = -1.00f..1.00f,
            defaultValue = 0.00f,
            pros = "Selectively lifts or tames upper-luminance regions (skies, chrome, lamps) without shifting midtone exposure.",
            risks = "Positive boost on clipped 8-bit SDR skies cannot invent missing detail and may exaggerate banding.",
            beginnerTip = "Use negative values (-0.15 to -0.35) to recover bright clouds, or +0.20 to make city lights sparkle."
        ),
        GradingControlMeta(
            id = GradingControlId.SHADOWS,
            title = "Shadows",
            unit = "",
            range = -1.00f..1.00f,
            defaultValue = 0.00f,
            pros = "Recovers dark foreground detail or deepens blacks for an OLED-friendly inkier HDR look.",
            risks = "Lifting shadows heavily (+0.50 or more) exposes 8-bit macroblocking and sensor grain in dark scenes.",
            beginnerTip = "A slight negative dip (-0.10) looks great on OLED HDR screens; lift (+0.20) only on backlit faces."
        )
    )

    fun get(id: GradingControlId): GradingControlMeta = all.first { it.id == id }
}
