# CordBubble

Ứng dụng Android bong bóng chat Discord nổi kiểu Zalo — hỗ trợ Android 9 (API 28) đến Android 15 (API 35), tương thích đa hãng máy (Xiaomi/HyperOS/MIUI, Samsung OneUI, Oppo/Realme/OnePlus ColorOS, Vivo/iQOO, Huawei/Honor, Pixel/AOSP) và tùy biến sâu với Live Preview trực tiếp.

## Tải APK mới nhất
- [Tải CordBubble-debug.apk](https://github.com/toctizTTT/CordBubble/releases/download/latest/CordBubble-debug.apk)

## Tính năng nổi bật
- **Bong bóng nổi kiểu Zalo**: Kéo thả mượt với `SpringAnimation` + `VelocityTracker`, vùng hủy `X` hút nam châm, tự nép mép và làm mờ khi rảnh, giữ tỉ lệ vị trí khi xoay ngang/dọc.
- **Tùy biến sâu & cập nhật nóng (Hot-Reload)**: Hình dáng (Tròn, Squircle, Bo vuông, Lục giác), kích thước, viền phát sáng/gradient, độ mờ, kích thước & độ trong suốt khung chat, 4 preset 1 chạm và chọn ảnh đại diện tùy chỉnh lưu trong `filesDir`.
- **WebView bền vững & Bảo mật**:
  - KHÔNG dùng `@JavascriptInterface` — dùng `WebViewCompat.addWebMessageListener` khóa chặt miền `https://discord.com` và `https://*.discord.com`.
  - KHÔNG đọc/trích xuất `localStorage.token`, `sessionStorage` hay `document.cookie`.
  - Chế độ quản lý RAM 3 tầng: `ACTIVE`, `STANDBY`, `HIBERNATED`.
  - Theo dõi `<title>` đồng bộ chấm đỏ chưa đọc kể cả khi bật DND.
  - Chuyển kênh tức thì 0ms qua thanh tab nhanh và khi nhấn `Notification`.
- **Hỗ trợ đa thiết bị & Android 9–15**:
  - Foreground Service chuẩn `specialUse` cho Android 14–15.
  - Predictive Back (API 33+) kết hợp `KEYCODE_BACK` (API 28–32).
  - Bám theo bàn phím bằng `WindowInsetsCompat.Type.ime()` (hỗ trợ cả bàn phím nổi và màn hình ngang).
  - Checklist cấp quyền riêng theo từng hãng máy + Quick Settings Tile bật/tắt 1 chạm.

## Kiến trúc
- **Ngôn ngữ**: 100% Kotlin + XML ViewBinding
- **Build**: Gradle 8.10.2, AGP 8.7.3, Kotlin 2.0.21, JDK 17
- **SDK**: `minSdk = 28`, `targetSdk = 35`, `compileSdk = 35`
