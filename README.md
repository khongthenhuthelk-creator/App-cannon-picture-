# Ảnh Nhanh (Android)

Ứng dụng Android Kotlin/Jetpack Compose chỉnh ảnh cơ bản: mở ảnh, cân sáng và tương phản, áp dụng các preset màu tự thiết kế, xoay, cắt vuông giữa ảnh, tự cân sáng theo độ sáng trung bình và lưu ảnh JPEG vào `Pictures/AnhNhanh`. Tính năng tự chỉnh hiện là thuật toán xử lý ảnh cục bộ, chưa dùng mô hình AI, nhận diện ngược sáng theo chủ thể hay sửa mắt đỏ.

## Hiệu ứng AI

Danh sách preset nằm trong `app/src/main/assets/presets.json` và `presets_extended.json`; `AiPresetRepository.loadAllPresets()` gộp hai danh sách. `AiPresetBarView` và `MaskCanvasView` phủ vùng xem ảnh; preset có `matrixPreset` xem trước màu cục bộ bằng `ColorFilterEngine`, strength từ 0.0 đến 1.0 và mask được gửi kèm tới service stub. Đây là hiệu ứng màu cục bộ, không phải kết quả AI tạo sinh. `StubAiEditService` vẫn báo endpoint AI chưa cấu hình thay vì giả lập ảnh đầu ra. `RedEyeHelper` hiện chỉ là stub và chưa sửa mắt đỏ.

## Canon Connect và hướng dẫn pose

Màn hình studio quét MediaStore các thư mục Canon/Camera Connect mỗi giây khi Activity đang hiển thị và AutoColor bật. Nếu Android không cho truy cập vị trí của Camera Connect, chọn thư mục ảnh qua SAF; cây SAF được quét giới hạn ba cấp. Android có thể dừng quét khi ứng dụng ở nền. `poses_lowpoly.json` cung cấp các pose và framing để bật lưới hướng dẫn; đây là overlay bố cục, không phải ảnh 3D được sinh tự động.

## Theo dõi thư mục Camera Connect

Chọn **Theo dõi thư mục** và cấp quyền cho thư mục ảnh Camera Connect trong Android Storage Access Framework. Khi ứng dụng đang mở, thư mục được kiểm tra mỗi giây; ảnh mới xuất hiện sẽ được mở để chỉnh sửa. Android sẽ dừng hoặc giới hạn hoạt động khi ứng dụng ở nền, do đó đây không phải dịch vụ đồng bộ nền liên tục.

## Camera Canon qua cáp

Bản này chưa triển khai giao thức USB/PTP để tải ảnh trực tiếp từ máy ảnh. Tương thích USB phụ thuộc model Canon, firmware, chế độ USB và quyền của thiết bị Android; hiện hỗ trợ luồng thực tế là mở thư mục đã được Camera Connect đồng bộ. Không sử dụng preset hay tài nguyên độc quyền từ ứng dụng khác; các hiệu ứng trong app là preset màu nguyên bản.

## Build

Yêu cầu Android SDK 35 và Gradle 8.9+ (Android Gradle Plugin 8.7.3). Từ thư mục dự án:

```sh
./gradlew assembleDebug
```

APK debug được tạo tại `app/build/outputs/apk/debug/app-debug.apk`.
