package com.cordbubble.app.core.patcher

enum class PluginCategory(val key: String, val labelVi: String) {
    PERFORMANCE("performance", "Hiệu năng"),
    UI("ui", "Giao diện"),
    UTILITY("utility", "Tiện ích"),
    SYSTEM("system", "Hệ thống")
}

data class PluginDefinition(
    val id: String,
    val name: String,
    val description: String,
    val category: PluginCategory,
    val defaultEnabled: Boolean
)

/**
 * Single source of truth for all 15 built-in Stage 1 plugins matching assets/mini_patcher.js.
 * Strictly client-side only — NO self-bot, NO token access, NO REST/Gateway spoofing.
 */
object PluginCatalog {

    const val SCHEMA_VERSION = 1

    val ALL: List<PluginDefinition> = listOf(
        // Nhóm 1 — Hiệu năng, RAM & Pin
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

        // Nhóm 2 — Giao diện Zalo / Vencord chuẩn Flux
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

        // Nhóm 3 — Đặc quyền Android Native ↔ Flux Bridge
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
        )
    )

    fun defaultEnabledMap(): Map<String, Boolean> =
        ALL.associate { it.id to it.defaultEnabled }
}
