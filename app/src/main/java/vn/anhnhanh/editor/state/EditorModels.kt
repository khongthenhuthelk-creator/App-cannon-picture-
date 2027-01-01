package vn.anhnhanh.editor.state

enum class EditorMode {
    SIMPLE,
    PRO
}

enum class SimpleStep(val title: String) {
    AUTO_NORMALIZE("Chuẩn hóa"),
    PRESET_COLOR("Màu có sẵn"),
    PORTRAIT("Chỉnh chân dung"),
    BLUR_BG("Xóa phông"),
    REMOVE_OBJECT("Xóa vật thể")
}

enum class MakeupStyle(val label: String) {
    NATURAL("Tự nhiên"),
    KOREAN("Hàn Quốc"),
    BRIDAL("Cô dâu"),
    CLASSIC_RED("Đỏ cổ điển"),
    SHARP("Sắc sảo")
}

enum class ExportFormat(val label: String) {
    JPEG("JPEG"),
    PNG("PNG"),
    TIFF_16("TIFF 16-bit"),
    RAW("RAW gốc")
}

data class PortraitSettings(
    val skinEnabled: Boolean = false,
    val skinSmoothStrength: Float = 0.35f,
    val blemishEnabled: Boolean = false,
    val keepMoles: Boolean = true,
    val ignoredBlemishIds: Set<String> = emptySet(),
    val makeupStyle: MakeupStyle? = null,
    val bodyReshape: Float = 0.1f,
    val teethWhitening: Float = 0.15f
)

data class EffectLayer(
    val id: String,
    val name: String,
    val intensity: Float = 0.5f,
    val seed: Long = 1L,
    val sunDirectionHint: String = "auto"
)

data class ProSettings(
    val histogramEnabled: Boolean = true,
    val edgeSharpen: Float = 0.2f,
    val referenceColorId: String? = null,
    val curvePoints: List<Pair<Float, Float>> = listOf(0f to 0f, 1f to 1f),
    val hslHueShift: Float = 0f,
    val hasRegionMask: Boolean = false,
    val compositeLayerId: String? = null,
    val effectLayers: List<EffectLayer> = emptyList()
)

data class PhotoEditorState(
    val photoId: String,
    val mode: EditorMode = EditorMode.SIMPLE,
    val simpleStep: SimpleStep = SimpleStep.AUTO_NORMALIZE,
    val autoNormalized: Boolean = true,
    val presetId: String? = null,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val portrait: PortraitSettings = PortraitSettings(),
    val pro: ProSettings = ProSettings()
)

data class CameraProfile(
    val id: String,
    val name: String,
    val cameraHint: String,
    val autoApplyOnCapture: Boolean = true,
    val templateState: PhotoEditorState
)

data class BatchCopyOptions(
    val copyColorPreset: Boolean = true,
    val copyPortrait: Boolean = true,
    val copyEffects: Boolean = true,
    val copyProCurves: Boolean = false,
    val keepPerPhotoNormalization: Boolean = true
)
