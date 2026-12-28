# FloatCord

[![Release](https://img.shields.io/github/v/release/toctizTTT/floatcord?label=APK&color=E31B1B)](https://github.com/toctizTTT/floatcord/releases/latest)

Ứng dụng bong bóng chat Discord cho Android (Android 9–15). Chạy Discord Web trong cửa sổ nổi (overlay) để đọc và trả lời tin nhắn khi đang dùng app khác hoặc chơi game.

Floating Discord chat bubble (chat head) for Android 9–15. Runs Discord Web inside an overlay window so you can read and reply without leaving your current app or game.

**Tải APK / Download:** [Releases (latest)](https://github.com/toctizTTT/floatcord/releases/latest)

---

## Tiếng Việt

- **Bong bóng nổi & khung chat ngang:** Đóng khung chat thì bong bóng tự nép nửa vào mép màn hình. Khi xoay ngang có bố cục 2 cột (thanh điều hướng thu gọn bên cạnh + khung chat chính), xử lý bàn phím nổi/IME.
- **Lọc thông báo:** Chỉ hiện thẻ xem trước và thông báo cho DM, nhóm DM và kênh đã ghim — bỏ qua tin chưa đọc từ server ngoài.
- **Ghim kênh & giữ phiên:** Chuyển kênh/DM bằng tab native, ẩn cột server/channel bên trái để đỡ tốn RAM. Giữ WebView (`RENDERER_PRIORITY_IMPORTANT`) để hạn chế tải lại trang, có hiển thị mức RAM đang dùng.
- **Giao diện & tùy biến:** 16 bảng màu (có Material You và tự chọn màu), 5 kiểu khung (Swiss, Bento, Brutalist, Gaming, Bubble), ảnh nền riêng nén/làm mờ sẵn, họa tiết nền nhẹ, nhập font `.ttf`/`.otf` cục bộ.
- **Plugin & CSS:** 43 plugin bật/tắt riêng (vuốt trả lời, chạm đúp, nút copy, dịch tại chỗ, tốc độ tin thoại, làm mờ màn hình riêng tư, khóa chỉ đọc, lọc từ khóa, dọn link rác, v.v.), nhập/xuất `.fctheme.json`, chỉnh CSS trực tiếp. Nhập `userScript` luôn hỏi xác nhận trước khi chạy, có tự hoàn tác sau 10 giây nếu giao diện lỗi.
- **Gửi ảnh/tệp:** Dùng `FileProvider` và tự ẩn tạm overlay khi mở trình chọn tệp để không che màn hình.
- **Cập nhật:** Tự kiểm tra bản mới trên GitHub Releases. Dùng khóa ký cố định nên cài đè không mất phiên đăng nhập, kênh ghim hay cài đặt (kể cả nâng cấp từ bản cũ `CordBubble`).

### Tương thích
- Android 9 (API 28) – Android 15 (API 35), không cần root.
- Có xử lý insets/quyền chạy nền cho Xiaomi/HyperOS/MIUI, Samsung OneUI, Oppo/Realme/OnePlus, Vivo/iQOO, Huawei/Honor và Pixel/AOSP.

### Giới hạn & an toàn
- Chỉ chỉnh giao diện phía client. Không self-bot, không gửi tin tự động, không đọc hay gửi User Token.
- Không dùng `@JavascriptInterface`; giao tiếp JS ↔ Android đi qua `WebViewCompat.addWebMessageListener` giới hạn origin `discord.com`.

---

## English

- **Floating bubble & landscape mode:** Collapses halfway into the screen edge when closed. Landscape uses a 2-column layout (collapsible side rail + chat view) with IME/floating-keyboard handling.
- **Filtered notifications:** Preview cards and notifications only trigger for DMs, group DMs, and pinned channels — unpinned server unread counts are ignored.
- **Pinned channels & keep-alive:** Switch channels/DMs through native tabs and hide Discord's sidebars to save memory. Keeps the WebView alive (`RENDERER_PRIORITY_IMPORTANT`) to avoid cold reloads, with a live RAM readout.
- **Theming:** 16 color palettes (including Material You and custom colors), 5 layout styles (Swiss, Bento, Brutalist, Gaming, Bubble), downscaled static-blurred wallpapers, simple CSS patterns, and local `.ttf`/`.otf` fonts.
- **Plugins & CSS:** 43 toggleable plugins (swipe to reply, double-tap actions, copy helpers, inline translate, voice message speed, privacy blur, read-only lock, keyword highlights, URL cleanup, etc.), `.fctheme.json` import/export, and live CSS. Imported `userScript` requires explicit confirmation before running, with a 10-second rollback guard on layout changes.
- **File uploads:** Uses `FileProvider` and temporarily hides the overlay while the system picker is open.
- **Updates:** Built-in GitHub Releases checker. Fixed signing key lets you install over older builds (including legacy `CordBubble`) without losing your login, pins, or settings.

### Compatibility & Safety
- Android 9 (API 28) – Android 15 (API 35), no root required.
- Accounts for OEM overlay/inset quirks (HyperOS/MIUI, OneUI, ColorOS, FuntouchOS/OriginOS, Huawei/Honor, AOSP).
- Client-side UI changes only. No self-bot, no automated messaging, no User Token access, and no `@JavascriptInterface`.

## Build
- Kotlin + XML ViewBinding · Gradle 8.10.2 · AGP 8.7.3 · Kotlin 2.0.21 · JDK 17 · `minSdk = 28` · `targetSdk = 35`
- `applicationId` stays `com.cordbubble.app` so updates from `CordBubble` keep existing app data.

## Search terms
`bong bong chat discord`, `bong bóng chat discord`, `discord android bubble`, `discord chat bubble`, `discord floating chat`, `chat head discord`, `discord overlay android`, `discord gaming overlay`, `discord mini chat`, `discord webview android`, `discord themes android`, `floatcord`, `cordbubble`
