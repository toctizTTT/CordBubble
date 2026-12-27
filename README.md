# FloatCord

Ứng dụng Android bong bóng chat Discord nổi kiểu Zalo — hỗ trợ Android 9 (API 28) đến Android 15 (API 35), tương thích đa hãng máy (Xiaomi/HyperOS/MIUI, Samsung OneUI, Oppo/Realme/OnePlus ColorOS, Vivo/iQOO, Huawei/Honor, Pixel/AOSP), hệ thống 16 bộ màu giao diện, 5 kiểu hình khối, nền & phông chữ riêng cùng Xưởng Code có tự hoàn tác 10 giây.

## Tải APK mới nhất
- [Tải bản phát hành mới nhất (FloatCord Releases)](https://github.com/toctizTTT/CordBubble/releases/latest)

## Tính năng nổi bật
- **16 bộ màu giao diện + Material You + Tự phối màu:** Đồng bộ tức thì cho cả màn hình chính, bóng nổi, khung chat và Discord Web (kể cả gói sáng ban ngày).
- **5 kiểu hình khối (`UiArchetype`):** Lưới Thụy Sĩ, Bo mềm Bento, Viền dày cơ khí, Gọn chơi game, Bong bóng Zalo.
- **Nền & Phông chữ cục bộ siêu nhẹ:** Nén ảnh nền tối đa `1440px`, làm mờ tĩnh 1 lần, 3 họa tiết nhẹ (`Chấm lưới`, `Kẻ ô mảnh`, `Sọc ngang nhẹ`), nhập phông chữ `.ttf`/`.otf` phục vụ cùng miền không vướng CSP.
- **Xưởng Code & Tự hoàn tác 10 giây:** Mã `.fctheme.json`, CSS tùy chỉnh trực tiếp, đoạn mã mở rộng an toàn, chạm lấy tên vùng giao diện và tự khôi phục nếu xảy ra lỗi.
- **Bong bóng nổi kiểu Zalo & Bảo mật:** Không dùng `@JavascriptInterface`, không đọc User Token, giữ nguyên đăng nhập khi cài đè từ CordBubble.

## Kiến trúc
- **Ngôn ngữ:** 100% Kotlin + XML ViewBinding
- **Build:** Gradle 8.10.2, AGP 8.7.3, Kotlin 2.0.21, JDK 17
- **SDK:** `minSdk = 28`, `targetSdk = 35`, `compileSdk = 35`
