package com.inkreader.app.data.repo

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class ReaderTheme(
    val name: String,
    val bg: Long,
    val fg: Long,
    val muted: Long,
    val accent: Long
)

val ReaderThemes = listOf(
    ReaderTheme("纸白", 0xFFF7F3EC, 0xFF2B2620, 0xFF9A9082, 0xFF8A6A4B),
    ReaderTheme("米黄", 0xFFF1E5CB, 0xFF3B3225, 0xFF9C8E74, 0xFF8A6A4B),
    ReaderTheme("护眼", 0xFFD7E6D3, 0xFF243024, 0xFF7C8E7C, 0xFF4A6B4A),
    ReaderTheme("夜间", 0xFF1B1A18, 0xFFB9B2A6, 0xFF6B6459, 0xFFC9A77E),
    ReaderTheme("纯黑", 0xFF000000, 0xFFA8A39A, 0xFF5C5850, 0xFFC9A77E)
)

/** 应用外观：只管书架 / 云端 / 设置页，以及阅读菜单的深浅。 */
enum class AppThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色")
}

data class ReaderSettings(
    val fontSize: Int = 18,
    val lineHeight: Float = 1.75f,
    val letterSpacing: Float = 0.01f,
    val paraSpacing: Float = 0.6f,
    val marginH: Int = 22,
    val marginV: Int = 34,
    val fontFamily: String = "serif",
    val textAlign: String = "justify",
    /** 阅读纸张。全局唯一一份，只影响阅读正文与阅读菜单，不影响书架。 */
    val themeIndex: Int = 0,
    val appTheme: AppThemeMode = AppThemeMode.System,
    val keepScreenOn: Boolean = true,
    val volumeKeyTurn: Boolean = false
) {
    val theme: ReaderTheme
        get() = ReaderThemes.getOrElse(themeIndex) { ReaderThemes[0] }

    /** 传给 WebView 的 JSON */
    fun toJson(): String {
        val t = theme
        return JSONObject().apply {
            put("fontSize", fontSize)
            put("lineHeight", lineHeight.toDouble())
            put("letterSpacing", letterSpacing.toDouble())
            put("paraSpacing", paraSpacing.toDouble())
            put("marginH", marginH)
            put("marginV", marginV)
            put("fontFamily", fontFamily)
            put("textAlign", textAlign)
            put("themeIndex", themeIndex)
            put("bg", hex(t.bg))
            put("fg", hex(t.fg))
            put("muted", hex(t.muted))
            put("accent", hex(t.accent))
        }.toString()
    }

    private fun hex(argb: Long): String = String.format("#%06X", argb and 0xFFFFFF)
}

class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("ink_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    private fun load(): ReaderSettings {
        return ReaderSettings(
            fontSize = prefs.getInt("fontSize", 18).coerceIn(12, 34),
            lineHeight = prefs.getFloat("lineHeight", 1.75f).coerceIn(1.2f, 2.6f),
            letterSpacing = prefs.getFloat("letterSpacing", 0.01f).coerceIn(0f, 0.2f),
            paraSpacing = prefs.getFloat("paraSpacing", 0.6f).coerceIn(0f, 2f),
            marginH = prefs.getInt("marginH", 22).coerceIn(8, 60),
            marginV = prefs.getInt("marginV", 34).coerceIn(10, 80),
            // 「kai」已下线：Android 绝大多数机型没有内置楷体，选了等于没选
            fontFamily = if (prefs.getString("fontFamily", "serif") == "sans") "sans" else "serif",
            textAlign = prefs.getString("textAlign", "justify") ?: "justify",
            themeIndex = prefs.getInt("themeIndex", 0).coerceIn(0, ReaderThemes.size - 1),
            appTheme = runCatching {
                AppThemeMode.valueOf(prefs.getString("appTheme", null) ?: "")
            }.getOrDefault(AppThemeMode.System),
            keepScreenOn = prefs.getBoolean("keepScreenOn", true),
            volumeKeyTurn = prefs.getBoolean("volumeKeyTurn", false)
        )
    }

    fun update(transform: (ReaderSettings) -> ReaderSettings): ReaderSettings {
        val next = transform(_settings.value)
        prefs.edit().apply {
            putInt("fontSize", next.fontSize)
            putFloat("lineHeight", next.lineHeight)
            putFloat("letterSpacing", next.letterSpacing)
            putFloat("paraSpacing", next.paraSpacing)
            putInt("marginH", next.marginH)
            putInt("marginV", next.marginV)
            putString("fontFamily", next.fontFamily)
            putString("textAlign", next.textAlign)
            putInt("themeIndex", next.themeIndex)
            putString("appTheme", next.appTheme.name)
            putBoolean("keepScreenOn", next.keepScreenOn)
            putBoolean("volumeKeyTurn", next.volumeKeyTurn)
        }.apply()
        _settings.value = next
        return next
    }
}
