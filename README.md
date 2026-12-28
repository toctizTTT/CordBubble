# FloatCord — Bong bóng chat Discord cho Android | Floating Discord Chat Bubbles

[![Latest Release](https://img.shields.io/github/v/release/toctizTTT/floatcord?label=Download%20APK&color=E31B1B)](https://github.com/toctizTTT/floatcord/releases/latest)
[![Platform](https://img.shields.io/badge/Android-9%20–%2015%20(API%2028–35)-0A0A0A)](https://github.com/toctizTTT/floatcord)
[![Language](https://img.shields.io/badge/Kotlin-XML%20ViewBinding-141414)](https://github.com/toctizTTT/floatcord)
[![Security](https://img.shields.io/badge/No%20Root-No%20Token%20Access-262626)](https://github.com/toctizTTT/floatcord)

**FloatCord** là ứng dụng **bong bóng chat Discord nổi kiểu Zalo / Messenger cho Android** (Android 9–15), tối ưu siêu nhẹ để vừa chơi game vừa nhắn tin Discord không cần thoát ứng dụng.

**FloatCord** is a lightweight **floating Discord chat bubble / chat head overlay app for Android** (Android 9–15), inspired by Messenger & Zalo bubbles so you can read and reply to Discord DMs and pinned channels while gaming or multitasking.

---

## Tải về / Download

- **Bản APK mới nhất / Latest APK:** [Tải FloatCord (GitHub Releases Latest)](https://github.com/toctizTTT/floatcord/releases/latest)
- Ký bằng khóa cố định — **cài đè bản mới giữ nguyên 100% tài khoản Discord, kênh ghim và tùy biến** (hỗ trợ cả nâng cấp thẳng từ bản cũ `CordBubble`).
- Fixed signing key — **update right over older installs without losing your Discord login, pinned channels, or settings** (seamless upgrade from legacy `CordBubble`).

---

## Tiếng Việt — Tính năng nổi bật

- **Bong bóng chat Discord nổi kiểu Zalo / Messenger:** Tự nép 50% vào mép màn hình và làm mờ nhẹ khi đóng để không che tầm nhìn khi chơi game; hỗ trợ chọn hình dáng bong bóng (tròn, bo góc, lục giác...), ảnh đại diện riêng và hiệu ứng lò xo mượt.
- **Bố cục ngang chơi game (Landscape Gaming Overlay):** Chế độ 2 cột gọn kiểu khung chat mini trong game, tách riêng cột điều hướng thu gọn (Collapsible Navigation Rail) và khung nhắn tin thuần túy, tương thích bàn phím nổi / IME.
- **Xem trước tin nhắn nổi & Lọc thông báo thông minh:** Thẻ preview tin nhắn mới cạnh bong bóng; **chỉ báo tin nhắn DM / nhóm DM và kênh đã ghim**, tránh làm phiền bởi tin chưa đọc từ server ngoài.
- **Ghim kênh (Pinned Channels) & Quản lý RAM:** Chuyển nhanh giữa các kênh/DM bằng thanh tab native siêu nhẹ, ẩn cột server nặng, giữ tiến trình WebView sống ổn định (`RENDERER_PRIORITY_IMPORTANT`) không load lại Discord từ đầu, kèm Chip theo dõi RAM trực tiếp.
- **16 bộ màu + Material You + Tự phối màu & 5 kiểu hình khối:** Lưới Thụy Sĩ (Swiss Minimal), Bo mềm Bento, Viền dày cơ khí, Gọn chơi game, Bong bóng Zalo — đồng bộ nóng cả màn hình app, khung nổi lẫn Discord Web.
- **Ảnh nền, họa tiết & phông chữ riêng:** Ảnh nền nén tối ưu làm mờ tĩnh 1 lần, 3 họa tiết nhẹ (`Chấm lưới`, `Kẻ ô mảnh`, `Sọc ngang nhẹ`), nhập phông `.ttf`/`.otf` cục bộ phục vụ cùng miền không vướng CSP.
- **43 tiện ích mở rộng & Xưởng Code an toàn:** Gồm `TrueBubbleLayout`, `SwipeToReply`, `DoubleTapAction`, `QuickMessageToolbar`, `InlineTranslate`, `VoiceMessagePlus`, `BetterCodeblocks`, `ClearURLs`, `PrivacyBlurMode`, `KeywordHighlighter`, `SilentTyping`, `ReadOnlyLock`, `QuickMacros`, v.v.; hỗ trợ `.fctheme.json`, CSS tùy chỉnh, cảnh báo cách ly `userScript` và **tự hoàn tác sau 10 giây** nếu lỗi.
- **Gửi ảnh/tệp mượt & Chống kẹt popup:** Tải ảnh/tài liệu qua `FileProvider` (tự ẩn overlay khi mở bộ chọn), thoát nhanh mọi popup/Apps Launcher/Emoji Picker và giữ phiên đăng nhập ổn định.
- **Tự động kiểm tra & cập nhật APK từ GitHub Releases** ngay trong ứng dụng.

---

## English — Key Features

- **Messenger / Zalo-Style Floating Discord Chat Bubbles:** Collapses 50% into the screen edge and dims automatically when closed so it stays out of your way while gaming; customizable shapes, avatar, physics, and opacity.
- **Landscape Gaming Overlay:** Split 2-column compact chat layout with a Spring-animated Collapsible Navigation Rail and clean IME/floating-keyboard handling.
- **Floating Message Previews & Smart Filtering:** Pop-up preview card beside the bubble; **only notifies for DMs, group DMs, and pinned channels** (no spam from muted/unpinned servers).
- **Pinned Channels & Keep-Alive WebView:** Switch channels/DMs instantly with native tabs, hide heavy Discord sidebars, keep WebView alive (`RENDERER_PRIORITY_IMPORTANT`) to avoid cold reloads, and monitor live RAM usage.
- **16 Theme Packs + Material You + 5 UI Archetypes:** Swiss Minimal, Bento Soft, Neo-Brutalist, Gaming Compact, and Zalo Bubble — hot-reloaded across native screens, overlays, and Discord Web.
- **Local Wallpaper, Patterns & Custom Fonts:** Downscaled static-blurred wallpapers, subtle CSS patterns, and local `.ttf`/`.otf` font serving on same-origin interception with zero Base64 IPC bloat.
- **43 Built-in Client Plugins & Code Studio:** `TrueBubbleLayout`, `SwipeToReply`, `DoubleTapAction`, `QuickMessageToolbar`, `InlineTranslate`, `VoiceMessagePlus`, `BetterCodeblocks`, `ClearURLs`, `PrivacyBlurMode`, `KeywordHighlighter`, `SilentTyping`, `ReadOnlyLock`, `QuickMacros`, and more; `.fctheme.json` import/export (with `userScript` quarantine prompt), live QuickCSS, and **10-second safety rollback**.
- **Reliable Uploads & Overlay Escape:** `FileProvider`-backed photo/file picker that temporarily hides the overlay, fast dismissal for Discord modals/Apps Launcher/Emoji Picker, and persistent cookies/session storage.
- **Built-in GitHub Releases Auto-Updater** with consistent signing for seamless in-place upgrades.

---

## Tương thích / Compatibility

- **Android:** Android 9 (API 28) – Android 15 (API 35)
- **OEM:** Xiaomi / HyperOS / MIUI, Samsung OneUI, Oppo / Realme / OnePlus ColorOS, Vivo / iQOO FuntouchOS / OriginOS, Huawei / Honor, Pixel / AOSP
- **Không cần Root / No Root Required**

## Bảo mật & An toàn tài khoản / Security & Account Safety

- 100% can thiệp giao diện phía client — **không self-bot, không spam/tự động gửi tin, không đọc/lưu/gửi User Token**.
- Không dùng `@JavascriptInterface`; giao tiếp JS ↔ Android qua `WebViewCompat.addWebMessageListener` khóa chặt origin `discord.com`.
- Client-side UI customization only — **no self-bot, no automated messaging, no User Token access, no `@JavascriptInterface`**.

## Kiến trúc / Tech Stack

- **Ngôn ngữ / Language:** 100% Kotlin + XML ViewBinding
- **Build:** Gradle 8.10.2 · AGP 8.7.3 · Kotlin 2.0.21 · JDK 17 · `minSdk = 28` · `targetSdk = 35`
- **Lưu ý / Note:** `applicationId` giữ nguyên `com.cordbubble.app` để nâng cấp cài đè từ `CordBubble` không mất dữ liệu.

## Từ khóa phổ biến / Keywords

`bong bóng chat discord` · `bong bóng chat discord android` · `discord bong bóng nổi` · `discord kiểu zalo` · `discord kiểu messenger` · `ứng dụng chat discord chơi game` · `chat head discord` · `discord chat bubble` · `discord chat bubbles android` · `floating discord chat` · `discord floating bubble` · `discord overlay android` · `discord gaming overlay` · `discord mini chat` · `discord popup chat` · `discord multitasking android` · `discord webview android` · `discord custom theme android` · `discord pinned channels overlay` · `floatcord` · `cordbubble`
