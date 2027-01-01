# Ảnh Nhanh (Android)

Ứng dụng Android Kotlin chỉnh ảnh cơ bản: chọn ảnh bằng Android Photo Picker, cân sáng và tương phản, áp dụng preset màu, xoay/cắt ảnh và xem so sánh trước/sau bằng thanh kéo. AutoColor và theo dõi ảnh mới là hai chế độ riêng; cả hai mặc định tắt. Ảnh chọn thủ công được giữ nguyên cho tới khi bật theo dõi ảnh mới.

## Hiệu ứng AI

Danh sách preset nằm trong `app/src/main/assets/presets.json` và `presets_extended.json`; `AiPresetRepository.loadAllPresets()` gộp hai danh sách. `AiPresetBarView` và `MaskCanvasView` phủ vùng xem ảnh; preset có `matrixPreset` xem trước màu cục bộ bằng `ColorFilterEngine`, strength từ 0.0 đến 1.0 và mask được gửi kèm tới service stub. Đây là hiệu ứng màu cục bộ, không phải kết quả AI tạo sinh. `StubAiEditService` vẫn báo endpoint AI chưa cấu hình thay vì giả lập ảnh đầu ra. `RedEyeHelper` hiện chỉ là stub và chưa sửa mắt đỏ.

## Canon Connect và hướng dẫn pose

Màn hình studio chỉ quét MediaStore các thư mục Canon/Camera Connect mỗi giây khi bật **Theo dõi ảnh mới** và Activity đang hiển thị. AutoColor chỉ điều khiển cân sáng cho ảnh, không tự bật watcher. Nếu Android không cho truy cập vị trí Camera Connect, chọn thư mục qua SAF; cây SAF được quét giới hạn ba cấp. `poses_lowpoly.json` cung cấp các pose và framing để bật lưới hướng dẫn; đây là overlay bố cục, không phải ảnh 3D được sinh tự động.

## Điều khiển studio và theo dõi Camera Connect

Chọn **Thư mục**, cấp quyền cho thư mục ảnh trong Android Storage Access Framework rồi bật **Theo dõi ảnh mới**. Khi tắt theo dõi, watcher không được phép thay ảnh đang chọn. Các công cụ AI, ảnh gần đây, pose và preset màu được chia thành tab để dành phần lớn màn hình cho ảnh trước/sau. Android sẽ dừng hoặc giới hạn hoạt động khi ứng dụng ở nền; đây không phải dịch vụ đồng bộ nền liên tục.

## Xuất ảnh

JPEG được ghi vào `Pictures/AnhNhanh`; hiện dùng ảnh xử lý tối đa 2048 px. TIFF 16-bit và PNG 16-bit chỉ lưu cấu hình trong giao diện, cần native/backend để xuất dữ liệu 16-bit thực sự. EXIF/GPS chưa được sao chép.

## Camera Canon qua cáp

Bản này chưa triển khai giao thức USB/PTP để tải ảnh trực tiếp từ máy ảnh. Tương thích USB phụ thuộc model Canon, firmware, chế độ USB và quyền của thiết bị Android; hiện hỗ trợ luồng thực tế là mở thư mục đã được Camera Connect đồng bộ. Không sử dụng preset hay tài nguyên độc quyền từ ứng dụng khác; các hiệu ứng trong app là preset màu nguyên bản.

## Build

Yêu cầu Android SDK 35 và Gradle 8.9+ (Android Gradle Plugin 8.7.3). Từ thư mục dự án:

```sh
./gradlew assembleDebug
```

APK debug được tạo tại `app/build/outputs/apk/debug/app-debug.apk`.
