package vn.anhnhanh.editor.ai

import android.graphics.Bitmap

data class AiEditRequest(
    val preset: AiPreset,
    val sourceBitmap: Bitmap,
    val maskBitmap: Bitmap? = null,
    val strength: Float = preset.strengthDefault
)

sealed class AiEditResult {
    data class Success(val outputBitmap: Bitmap) : AiEditResult()
    data class Error(val message: String) : AiEditResult()
}

interface AiEditService {
    suspend fun applyPreset(request: AiEditRequest): AiEditResult
}

/**
 * Stub tạm thời để app chạy UI trước khi nối endpoint AI thật.
 * Preset cần mask sẽ yêu cầu người dùng vẽ mask trước khi gọi service.
 */
class StubAiEditService : AiEditService {
    override suspend fun applyPreset(request: AiEditRequest): AiEditResult {
        if (request.preset.needsMask && request.maskBitmap == null) {
            return AiEditResult.Error("Preset '${request.preset.title}' cần vẽ/chọn mask trước khi chạy.")
        }
        return AiEditResult.Error("Chưa cấu hình endpoint AI cho '${request.preset.id}'.")
    }
}
