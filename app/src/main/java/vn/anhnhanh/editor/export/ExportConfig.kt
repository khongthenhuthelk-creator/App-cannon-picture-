package vn.anhnhanh.editor.export

enum class ExportFormatOption(val label: String) {
    JPEG("JPEG"),
    TIFF_16("TIFF 16-bit"),
    PNG_16("PNG 16-bit")
}

enum class SharpenLevel(val label: String) {
    OFF("Tắt"),
    LIGHT("Nhẹ"),
    MEDIUM("Vừa"),
    STRONG("Mạnh")
}

data class ExportConfig(
    val format: ExportFormatOption = ExportFormatOption.JPEG,
    val quality: Int = 98,
    val longEdgePx: Int? = null,
    val sharpen: SharpenLevel = SharpenLevel.LIGHT,
    val keepExif: Boolean = true,
    val keepGps: Boolean = false,
    val exportAll: Boolean = false
)
