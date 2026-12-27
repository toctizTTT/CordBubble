package com.cordbubble.app.core.patcher

enum class PluginCategory(val key: String, val labelVi: String) {
    PERFORMANCE("performance", "Hiệu năng"),
    MESSAGING("messaging", "Nhắn tin"),
    UI("ui", "Giao diện"),
    PRIVACY("privacy", "Riêng tư"),
    UTILITY("utility", "Tiện ích"),
    SYSTEM("system", "Hệ thống")
}

data class PluginDefinition(
    val id: String,
    val name: String,
    val description: String,
    val category: PluginCategory,
    val defaultEnabled: Boolean,
    val hasSettings: Boolean = false
)

/**
 * Single source of truth for all 44 built-in plugins (Stage 1: 15, Stage 2: 29).
 * Matches assets/mini_patcher.js and assets/plugins_phase2.js identically.
 * Strictly client-side only — NO self-bot, NO token access, NO REST/Gateway spoofing.
 */
object PluginCatalog {

    const val SCHEMA_VERSION = 1

    val ALL: List<PluginDefinition> = listOf(
        // === STAGE 1: Nhóm Hiệu năng, RAM & Pin ===
        PluginDefinition(
            id = "NoHeavyCosmetics",
            name = "Tắt hiệu ứng trang trí nặng",
            description = "Ẩn khung viền ảnh đại diện, hiệu ứng hồ sơ, bảng tên động và hạt phản ứng.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ZeroClutterUI",
            name = "Ẩn nút Nitro và quảng cáo",
            description = "Loại bỏ nút tặng Nitro, cửa hàng, nhiệm vụ và khung gợi ý nâng cấp.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "SmartMediaDownscaler",
            name = "Thu nhỏ ảnh đại diện & biểu cảm",
            description = "Tải ảnh đại diện tĩnh cỡ nhỏ (64px) cho nhẹ máy, bấm xem full vẫn giữ ảnh gốc.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "NoAutoPlayMedia",
            name = "Tắt tự chạy ảnh động & video",
            description = "Giữ GIF và video ở trạng thái dừng để đỡ tốn pin, chạm vào mới phát.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "LiteEmbeds",
            name = "Rút gọn khung video nhúng",
            description = "Đổi khung YouTube, Spotify, TikTok nặng thành thẻ bấm gọn nhẹ.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "NoClientTelemetry",
            name = "Chặn gửi dữ liệu đo lường",
            description = "Ngừng gửi báo cáo sử dụng và lỗi nền để tiết kiệm pin và dung lượng mạng.",
            category = PluginCategory.PERFORMANCE,
            defaultEnabled = true
        ),

        // === STAGE 1: Nhóm Giao diện ===
        PluginDefinition(
            id = "TrueBubbleLayout",
            name = "Tin nhắn bong bóng kiểu Zalo",
            description = "Đẩy tin của bạn sang phải, tin người khác sang trái và bo góc theo cụm.",
            category = PluginCategory.UI,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "LandscapeGamingHUD",
            name = "Giao diện gọn khi xoay ngang",
            description = "Thu gọn khoảng cách dòng tin khi chơi game ngang cùng thanh bên đóng mở.",
            category = PluginCategory.UI,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "RoleColorEverywhere",
            name = "Hiện màu vai trò ở khung trả lời",
            description = "Đồng bộ màu tên theo vai trò trong trích dẫn trả lời và tiêu đề tin nhắn.",
            category = PluginCategory.UI,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "PlatformIndicators",
            name = "Hiện biểu tượng thiết bị người gửi",
            description = "Gắn ký hiệu nhỏ cho biết người gửi đang dùng máy tính, web hay điện thoại.",
            category = PluginCategory.UI,
            defaultEnabled = false
        ),

        // === STAGE 1: Nhóm Hệ thống & Cầu nối Native ===
        PluginDefinition(
            id = "InstantFluxNavigation",
            name = "Chuyển kênh tức thì không tải lại",
            description = "Dùng bộ điều hướng sẵn có của Discord khi chạm tab kênh ghim.",
            category = PluginCategory.SYSTEM,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "RealtimeDispatcherBridge",
            name = "Đồng bộ tin mới trực tiếp",
            description = "Nhận tin nhắn và số chưa đọc tức thì để bật thẻ xem trước cạnh bóng.",
            category = PluginCategory.SYSTEM,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "NativeMarkAsRead",
            name = "Nút đánh dấu đã đọc nhanh",
            description = "Thêm nút 1 chạm trên thanh điều khiển để đánh dấu đã đọc kênh đang mở.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "HapticBridge",
            name = "Rung phản hồi thông minh",
            description = "Rung nhẹ khi có nhắc tên mới, sao chép tin nhắn hoặc bấm nút nhanh.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ContextAwareAutoProfile",
            name = "Tự đổi chế độ theo hướng xoay",
            description = "Tự bật giao diện nhẹ khi xoay ngang chơi game và trả lại khi xoay dọc.",
            category = PluginCategory.SYSTEM,
            defaultEnabled = true
        ),

        // === STAGE 2: Nhóm Nhắn tin & Media ===
        PluginDefinition(
            id = "SwipeToReply",
            name = "Vuốt ngang để trả lời",
            description = "Vuốt sang trái hoặc phải trên khối tin nhắn để mở khung trả lời kèm rung nhẹ.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "DoubleTapAction",
            name = "Chạm đúp sửa tin hoặc thả cảm xúc",
            description = "Chạm 2 lần vào tin của bạn để sửa, tin người khác để thả emoji nhanh.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "QuickMessageToolbar",
            name = "Thanh sao chép nhanh trên tin nhắn",
            description = "Chạm 1 lần để chép chữ, chép văn bản gốc, chép liên kết tin hoặc ID người gửi.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "NoReplyMention",
            name = "Tự tắt nhắc tên khi trả lời",
            description = "Tự gạt @BẬT thành @TẮT khi trả lời tin nhắn, trừ người nằm trong ngoại lệ.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "SilentTyping",
            name = "Ẩn trạng thái đang nhập",
            description = "Ngừng gửi tín hiệu đang gõ phím để người khác không thấy bạn đang nhập.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "SplitLargeMessages",
            name = "Tự tách tin nhắn quá dài",
            description = "Khi tin vượt 2000 ký tự, cho chọn tách từng phần để bấm gửi hoặc gửi tệp .txt.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "QuickMacros",
            name = "Gõ tắt tự bung câu",
            description = "Tự thay thế phím tắt như ;dc hoặc /shrug bằng câu đầy đủ trước khi gửi.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "TimestampPicker",
            name = "Chọn giờ tự đổi theo múi giờ",
            description = "Thêm nút nhỏ cạnh ô nhập để chọn ngày giờ và chèn dạng <t:unix:R>.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "BetterCodeblocks",
            name = "Khung mã có nút chép nhanh",
            description = "Thêm nút chép mã 1 chạm và cuộn ngang mượt không làm tràn khung bóng.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ClearURLs",
            name = "Xóa mã theo dõi khỏi liên kết",
            description = "Tự lọc bỏ tham số ?si=, utm_*, fbclid khi dán hoặc mở liên kết ngoài.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "FixMediaLinks",
            name = "Sửa liên kết xem trước video/ảnh",
            description = "Đổi x.com sang fxtwitter.com, tiktok.com sang vxtiktok.com, instagram sang ddinstagram.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "EnhancedMediaViewer",
            name = "Phóng to và tải ảnh 1 chạm",
            description = "Chụm 2 ngón phóng to ảnh ngay trong khung chat và lưu về thư mục Tải xuống.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "VoiceMessagePlus",
            name = "Tăng tốc và tải tin nhắn thoại",
            description = "Thêm nút tốc độ 1x / 1.25x / 1.5x / 2x và nút lưu tệp âm thanh .ogg.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "InlineTranslate",
            name = "Dịch tin nhắn ngay bên dưới",
            description = "Hiện nút Dịch gọn trên tin nhắn để xem bản dịch tiếng Việt tức thì.",
            category = PluginCategory.MESSAGING,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "SessionMessageLogger",
            name = "Giữ tin vừa xóa hoặc sửa trong RAM",
            description = "Chỉ lưu cục bộ trong RAM phiên hiện tại, mất ngay khi tải lại hoặc tắt bóng.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = false
        ),

        // === STAGE 2: Nhóm Riêng tư, Tùy biến sâu & Tiện ích ===
        PluginDefinition(
            id = "PrivacyBlurMode",
            name = "Làm mờ nhanh chống nhìn trộm",
            description = "Nút gạt 1 chạm làm mờ ảnh, tên và tin nhắn. Chạm giữ lên tin để xem tạm.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "KeywordHighlighter",
            name = "Tô sáng và báo từ khóa riêng",
            description = "Tô nổi tin chứa từ khóa tự chọn và bật xem trước dù không bị nhắc tên.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "HideBlockedMessages",
            name = "Ẩn gọn tin nhắn đã chặn",
            description = "Xóa dòng thông báo tin bị chặn và hỗ trợ danh sách ẩn riêng trên máy.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "ReadOnlyLock",
            name = "Khóa tạm ô nhập khi chơi game",
            description = "Khóa ô gõ chữ, nút gửi ảnh và nút gọi để không bấm nhầm lúc đang chơi.",
            category = PluginCategory.PRIVACY,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "LocalNicknames",
            name = "Biệt danh hiển thị trên máy",
            description = "Đặt tên gợi nhớ riêng cho bạn bè, chỉ hiển thị trên thiết bị của bạn.",
            category = PluginCategory.UI,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "CustomTimestamps",
            name = "Định dạng giờ 24h hoặc tương đối",
            description = "Chuyển nhãn thời gian tin nhắn sang dạng 24 giờ rõ ràng hoặc thời gian trước đó.",
            category = PluginCategory.UI,
            defaultEnabled = false,
            hasSettings = true
        ),
        PluginDefinition(
            id = "MiniProfileExtras",
            name = "Hiện ngày tạo tài khoản",
            description = "Giải mã ngày lập tài khoản từ mã số người dùng ngay cạnh tên.",
            category = PluginCategory.UI,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "CustomChatWallpaper",
            name = "Ảnh nền tùy chỉnh cho khung chat",
            description = "Chọn ảnh nền từ máy kèm chỉnh độ tối và độ mờ nhẹ.",
            category = PluginCategory.UI,
            defaultEnabled = false,
            hasSettings = true
        ),
        PluginDefinition(
            id = "DynamicSystemTheme",
            name = "Đồng bộ màu hệ thống Android 12+",
            description = "Tự lấy màu nhấn từ hình nền máy (trên Android 12 trở lên).",
            category = PluginCategory.UI,
            defaultEnabled = false
        ),
        PluginDefinition(
            id = "TypographyControl",
            name = "Kiểu chữ và bo góc khung tin",
            description = "Chọn phông chữ, độ bo góc và căn chỉnh chữ dễ đọc hơn.",
            category = PluginCategory.UI,
            defaultEnabled = true,
            hasSettings = true
        ),
        PluginDefinition(
            id = "NativeQuickSwitcher",
            name = "Tìm nhanh kênh trên lớp gốc",
            description = "Mở hộp tìm nhanh kênh ghim và kênh vừa nhắn ngay từ thanh điều khiển.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ClipboardImageBridge",
            name = "Gợi ý dán ảnh vừa chụp",
            description = "Phát hiện ảnh trong khay nhớ tạm để dán nhanh vào khung chat 1 chạm.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ChatExporter",
            name = "Xuất lịch sử kênh ra tệp",
            description = "Lưu các tin đang hiển thị trong kênh hiện tại thành tệp .txt hoặc .md.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        ),
        PluginDefinition(
            id = "ConfigBackupRestore",
            name = "Sao lưu và khôi phục cài đặt",
            description = "Xuất hoặc nhập toàn bộ cấu hình, kênh ghim và tiện ích ra 1 tệp JSON.",
            category = PluginCategory.UTILITY,
            defaultEnabled = true
        )
    )

    fun defaultEnabledMap(): Map<String, Boolean> =
        ALL.associate { it.id to it.defaultEnabled }
}
