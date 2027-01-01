package vn.anhnhanh.editor.ai

import android.graphics.Bitmap

object RedEyeHelper {
    fun fixRedEyeStub(source: Bitmap): Pair<Bitmap, String> {
        val copy = source.copy(Bitmap.Config.ARGB_8888, false)
            ?: return source to "Không thể sao chép ảnh để xử lý mắt đỏ."
        return copy to "Chưa gắn model nhận diện mắt đỏ; giữ nguyên ảnh gốc."
    }
}
