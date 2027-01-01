package vn.anhnhanh.editor.camera

import vn.anhnhanh.editor.state.CameraProfile
import vn.anhnhanh.editor.state.PhotoEditorState

object CameraTetherGuide {
    fun guideForModel(modelKey: String): List<String> = when (modelKey.lowercase()) {
        "canon_connect" -> listOf(
            "Mở Canon Camera Connect và chọn thư mục lưu ảnh trên máy/điện thoại.",
            "Bật theo dõi thư mục trong app để tự nhận ảnh mới mỗi giây."
        )
        "sony_zv_e10" -> listOf(
            "Trên ZV-E10, kiểm tra chế độ USB Connection / PC Remote (tùy firmware có thể khác tên mục).",
            "Nếu không nhận trực tiếp trên điện thoại, chuyển sang chụp lưu thư mục theo dõi hoặc tether trên máy tính."
        )
        "sony_fx30" -> listOf(
            "FX30 có cấu trúc menu quay/chụp khác dòng alpha/ZV; kiểm tra mục kết nối USB trước khi bấm nhận ảnh.",
            "Khi có lỗi kết nối, báo rõ trạng thái thay vì giả lập đã nhận ảnh."
        )
        else -> listOf(
            "Chọn chế độ chụp qua USB hoặc thư mục lưu ảnh, sau đó bật Hồ sơ ảnh tự động."
        )
    }

    fun applyProfileOnIncomingPhoto(
        photoId: String,
        profile: CameraProfile,
        keepPerPhotoNormalization: Boolean = true
    ): PhotoEditorState {
        val template = profile.templateState
        return template.copy(
            photoId = photoId,
            autoNormalized = if (keepPerPhotoNormalization) true else template.autoNormalized
        )
    }
}
