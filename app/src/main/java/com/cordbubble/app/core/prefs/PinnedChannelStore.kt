package com.cordbubble.app.core.prefs

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PinnedChannel(
    val id: String,
    val name: String,
    val url: String,
    val iconUrl: String? = null,
    val isDefault: Boolean = false,
    val order: Int = 0
) {
    val path: String
        get() {
            val idx = url.indexOf("/channels")
            return if (idx >= 0) url.substring(idx) else "/channels/@me"
        }

    val channelId: String
        get() {
            val m = Regex("^/channels/(?:@me|\\d+)/(\\d+)").find(path)
            return m?.groupValues?.getOrNull(1).orEmpty()
        }
}

object PinnedChannelStore {
    private const val PREFS_NAME = "cordbubble_pinned_channels"
    private const val KEY_CHANNELS_JSON = "pinned_channels_json"

    private val PREFIX_REGEX = Regex("^(\\(\\d+\\)\\s*|[•\\u2022\\u25CF\\*]\\s*)*(Discord\\s*\\|\\s*)+", RegexOption.IGNORE_CASE)
    private val SUFFIX_REGEX = Regex("\\s*[|\\-]\\s*Discord\\s*$", RegexOption.IGNORE_CASE)

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun cleanTitle(raw: String?): String {
        val cleaned = raw.orEmpty()
            .replace(PREFIX_REGEX, "")
            .replace(Regex("^\\(\\d+\\)\\s*"), "")
            .replace(Regex("^[•\\u2022\\u25CF\\*]\\s*"), "")
            .replace(Regex("^Discord\\s*\\|\\s*", RegexOption.IGNORE_CASE), "")
            .replace(SUFFIX_REGEX, "")
            .trim()
        return cleaned.ifBlank { "Kênh Discord" }
    }

    fun normalizeDiscordChannelUrl(input: String?): String? {
        if (input.isNullOrBlank()) return null
        val trimmed = input.trim()
        val candidate = when {
            trimmed.startsWith("/channels") -> "https://discord.com$trimmed"
            trimmed.startsWith("https://discord.com/channels") -> trimmed
            trimmed.startsWith("https://www.discord.com/channels") -> trimmed.replaceFirst("www.discord.com", "discord.com")
            trimmed.startsWith("https://ptb.discord.com/channels") -> trimmed.replaceFirst("ptb.discord.com", "discord.com")
            trimmed.startsWith("https://canary.discord.com/channels") -> trimmed.replaceFirst("canary.discord.com", "discord.com")
            else -> return null
        }
        return try {
            val uri = Uri.parse(candidate)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            val path = uri.path.orEmpty()
            if (scheme == "https" && host == "discord.com" && path.startsWith("/channels")) {
                "https://discord.com$path"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getAll(): List<PinnedChannel> {
        val raw = prefs.getString(KEY_CHANNELS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<PinnedChannel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = normalizeDiscordChannelUrl(obj.optString("url")) ?: continue
                val icon = if (obj.isNull("iconUrl")) null else obj.optString("iconUrl").takeIf { it.isNotBlank() }
                list.add(
                    PinnedChannel(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        name = cleanTitle(obj.optString("name")),
                        url = url,
                        iconUrl = icon,
                        isDefault = obj.optBoolean("isDefault", false),
                        order = obj.optInt("order", i)
                    )
                )
            }
            list.sortedBy { it.order }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAll(channels: List<PinnedChannel>) {
        val arr = JSONArray()
        channels.forEachIndexed { idx, ch ->
            arr.put(JSONObject().apply {
                put("id", ch.id)
                put("name", cleanTitle(ch.name))
                put("url", ch.url)
                put("iconUrl", ch.iconUrl ?: JSONObject.NULL)
                put("isDefault", ch.isDefault)
                put("order", idx)
            })
        }
        prefs.edit().putString(KEY_CHANNELS_JSON, arr.toString()).apply()
    }

    fun isPinned(urlOrPath: String?): Boolean {
        val normalized = normalizeDiscordChannelUrl(urlOrPath) ?: return false
        return getAll().any { it.url == normalized }
    }

    fun getPinnedChannelIds(): Set<String> =
        getAll().mapNotNull { it.channelId.takeIf { id -> id.isNotBlank() } }.toSet()

    fun getPinnedChannelNames(): Set<String> =
        getAll().map { cleanTitle(it.name) }.filter { it.isNotBlank() }.toSet()

    fun isDmOrPinned(
        channelId: String?,
        guildId: String?,
        path: String?,
        isDmFlag: Boolean = false
    ): Boolean {
        if (isDmFlag) return true
        if (guildId.isNullOrBlank() || guildId == "@me") return true
        if (!path.isNullOrBlank() && path.startsWith("/channels/@me")) return true
        if (!channelId.isNullOrBlank() && channelId in getPinnedChannelIds()) return true
        if (!path.isNullOrBlank() && isPinned(path)) return true
        return false
    }

    fun getDefaultChannel(): PinnedChannel? = getAll().firstOrNull { it.isDefault }

    fun addChannel(name: String, rawUrl: String, iconUrl: String? = null, setDefault: Boolean = false): PinnedChannel? {
        val normalized = normalizeDiscordChannelUrl(rawUrl) ?: return null
        val current = getAll().toMutableList()
        val existingIdx = current.indexOfFirst { it.url == normalized }
        val cleanName = cleanTitle(name)
        val entry = if (existingIdx >= 0) {
            val old = current[existingIdx]
            val updated = old.copy(
                name = cleanName,
                iconUrl = iconUrl ?: old.iconUrl,
                isDefault = setDefault || old.isDefault
            )
            current[existingIdx] = updated
            updated
        } else {
            val created = PinnedChannel(
                id = UUID.randomUUID().toString(),
                name = cleanName,
                url = normalized,
                iconUrl = iconUrl,
                isDefault = setDefault,
                order = current.size
            )
            current.add(created)
            created
        }
        val finalList = if (setDefault) {
            current.map { it.copy(isDefault = it.id == entry.id) }
        } else {
            current
        }
        saveAll(finalList)
        return entry
    }

    /** Returns true if pinned after toggle, false if unpinned. */
    fun togglePin(rawUrl: String, name: String, iconUrl: String? = null): Boolean {
        val normalized = normalizeDiscordChannelUrl(rawUrl) ?: return false
        val current = getAll().toMutableList()
        val existing = current.firstOrNull { it.url == normalized }
        return if (existing != null) {
            current.remove(existing)
            saveAll(current)
            false
        } else {
            addChannel(name = name, rawUrl = normalized, iconUrl = iconUrl)
            true
        }
    }

    fun removeById(id: String) {
        val next = getAll().filterNot { it.id == id }
        saveAll(next)
    }

    fun rename(id: String, newName: String) {
        val next = getAll().map {
            if (it.id == id) it.copy(name = cleanTitle(newName)) else it
        }
        saveAll(next)
    }

    fun setDefault(id: String?) {
        val next = getAll().map { it.copy(isDefault = id != null && it.id == id) }
        saveAll(next)
    }

    fun moveUp(id: String) {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx > 0) {
            val item = list.removeAt(idx)
            list.add(idx - 1, item)
            saveAll(list)
        }
    }

    fun moveDown(id: String) {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0 && idx < list.lastIndex) {
            val item = list.removeAt(idx)
            list.add(idx + 1, item)
            saveAll(list)
        }
    }
}
