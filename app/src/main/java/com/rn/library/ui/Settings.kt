package com.rn.library.ui

import android.content.Context
import androidx.core.content.edit
import com.rn.library.ui.theme.ThemePalette

/**
 * Общие настройки приложения (SharedPreferences).
 * Сейчас используется только шаг инкремента числовых полей.
 */
object AppSettings {

    private const val PREFS_NAME = "app_prefs"
    private const val KEY_INCREMENT_STEP = "increment_step"
    private const val KEY_DYNAMIC_COLORS_ENABLED = "dynamic_colors_enabled"
    private const val KEY_THEME_PALETTE = "theme_palette"
    private const val KEY_USE_CUSTOM_ACCENT = "use_custom_accent"
    private const val KEY_CUSTOM_ACCENT_ARGB = "custom_accent_argb"
    private const val KEY_USE_CUSTOM_STATS_COLOR = "use_custom_stats_color"
    private const val KEY_CUSTOM_STATS_ARGB = "custom_stats_argb"
    private const val KEY_USE_CUSTOM_BG_COLOR = "use_custom_bg_color"
    private const val KEY_CUSTOM_BG_COLOR_ARGB = "custom_bg_color_argb"
    private const val KEY_USE_CUSTOM_ICON_COLOR = "use_custom_icon_color"
    private const val KEY_CUSTOM_ICON_COLOR_ARGB = "custom_icon_color_argb"
    private const val KEY_USE_CUSTOM_TEXT_COLOR = "use_custom_text_color"
    private const val KEY_CUSTOM_TEXT_COLOR_ARGB = "custom_text_color_argb"
    private const val KEY_USE_CUSTOM_BUTTON_COLOR = "use_custom_button_color"
    private const val KEY_CUSTOM_BUTTON_COLOR_ARGB = "custom_button_color_argb"
    private const val KEY_SEARCH_OTHER_SOURCES = "search_other_sources"
    private const val KEY_TAB_LABEL_PREFIX = "tab_label_"
    private const val KEY_TAB_ICON_PREFIX = "tab_icon_"
    private const val KEY_TAB_ICON_URI_PREFIX = "tab_icon_uri_"
    private const val KEY_READER_FONT_SIZE = "reader_font_size"
    private const val KEY_READER_LINE_SPACING = "reader_line_spacing"
    private const val KEY_READER_DARK = "reader_dark"
    private const val KEY_READER_FIT_WIDTH = "reader_fit_width"
    private const val KEY_READER_RTL = "reader_rtl"

    /**
     * Возвращает шаг инкремента для числовых полей.
     * Минимальное значение шага — 1.
     */
    fun getIncrementStep(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getInt(KEY_INCREMENT_STEP, 1)
        return stored.coerceAtLeast(1)
    }

    /**
     * Сохраняет шаг инкремента для числовых полей.
     * Значение меньше 1 автоматически приводится к 1.
     */
    fun setIncrementStep(context: Context, step: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val safeStep = step.coerceAtLeast(1)
        prefs.edit {
            putInt(KEY_INCREMENT_STEP, safeStep)
        }
    }

    fun isDynamicColorsEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_DYNAMIC_COLORS_ENABLED, false)
    }

    fun setDynamicColorsEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putBoolean(KEY_DYNAMIC_COLORS_ENABLED, enabled)
        }
    }

    fun getThemePalette(context: Context): ThemePalette {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_THEME_PALETTE, ThemePalette.DEFAULT.name) ?: ThemePalette.DEFAULT.name
        return ThemePalette.entries.firstOrNull { it.name == raw } ?: ThemePalette.DEFAULT
    }

    fun setThemePalette(context: Context, palette: ThemePalette) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putString(KEY_THEME_PALETTE, palette.name)
        }
    }

    fun isUseCustomAccent(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_USE_CUSTOM_ACCENT, false)
    }

    fun setUseCustomAccent(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_ACCENT, enabled)
        }
    }

    /** ARGB; по умолчанию — фиолетовый акцент Material. */
    fun getCustomAccentArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_ACCENT_ARGB, 0xFF6750A4.toInt())
    }

    fun setCustomAccentArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_ACCENT_ARGB, argb)
        }
    }

    fun isUseCustomStatsColor(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_CUSTOM_STATS_COLOR, false)
    }

    fun setUseCustomStatsColor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_STATS_COLOR, enabled)
        }
    }

    fun getCustomStatsArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_STATS_ARGB, 0xFF7C4DFF.toInt())
    }

    fun setCustomStatsArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_STATS_ARGB, argb)
        }
    }

    fun isUseCustomBgColor(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_CUSTOM_BG_COLOR, false)
    }

    fun setUseCustomBgColor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_BG_COLOR, enabled)
        }
    }

    fun getCustomBgColorArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_BG_COLOR_ARGB, 0xFF1B1B1B.toInt())
    }

    fun setCustomBgColorArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_BG_COLOR_ARGB, argb)
        }
    }

    fun isUseCustomIconColor(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_CUSTOM_ICON_COLOR, false)
    }

    fun setUseCustomIconColor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_ICON_COLOR, enabled)
        }
    }

    fun getCustomIconColorArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_ICON_COLOR_ARGB, 0xFFEAEAEA.toInt())
    }

    fun setCustomIconColorArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_ICON_COLOR_ARGB, argb)
        }
    }

    fun isUseCustomTextColor(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_CUSTOM_TEXT_COLOR, false)
    }

    fun setUseCustomTextColor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_TEXT_COLOR, enabled)
        }
    }

    fun getCustomTextColorArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_TEXT_COLOR_ARGB, 0xFFEDEDED.toInt())
    }

    fun setCustomTextColorArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_TEXT_COLOR_ARGB, argb)
        }
    }

    fun isUseCustomButtonColor(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_CUSTOM_BUTTON_COLOR, false)
    }

    fun setUseCustomButtonColor(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_USE_CUSTOM_BUTTON_COLOR, enabled)
        }
    }

    fun getCustomButtonColorArgb(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_CUSTOM_BUTTON_COLOR_ARGB, 0xFF6750A4.toInt())
    }

    fun setCustomButtonColorArgb(context: Context, argb: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_CUSTOM_BUTTON_COLOR_ARGB, argb)
        }
    }

    fun isSearchOtherSourcesEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SEARCH_OTHER_SOURCES, false)
    }

    fun setSearchOtherSourcesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_SEARCH_OTHER_SOURCES, enabled)
        }
    }

    fun getTabLabel(context: Context, tabKey: String): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TAB_LABEL_PREFIX + tabKey, null)
            ?.takeIf { it.isNotBlank() }
    }

    fun setTabLabel(context: Context, tabKey: String, label: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (label.isNullOrBlank()) remove(KEY_TAB_LABEL_PREFIX + tabKey)
            else putString(KEY_TAB_LABEL_PREFIX + tabKey, label.trim().take(32))
        }
    }

    fun getTabIcon(context: Context, tabKey: String): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TAB_ICON_PREFIX + tabKey, null)
    }

    fun setTabIcon(context: Context, tabKey: String, iconKey: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (iconKey.isNullOrBlank()) remove(KEY_TAB_ICON_PREFIX + tabKey)
            else putString(KEY_TAB_ICON_PREFIX + tabKey, iconKey)
        }
    }

    fun getTabIconUri(context: Context, tabKey: String): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TAB_ICON_URI_PREFIX + tabKey, null)
            ?.takeIf { it.isNotBlank() }
    }

    fun setTabIconUri(context: Context, tabKey: String, uri: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (uri.isNullOrBlank()) remove(KEY_TAB_ICON_URI_PREFIX + tabKey)
            else putString(KEY_TAB_ICON_URI_PREFIX + tabKey, uri)
        }
    }

    fun getReaderFontSize(context: Context): Float = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getFloat(KEY_READER_FONT_SIZE, 18f).coerceIn(12f, 36f)

    fun setReaderFontSize(context: Context, value: Float) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putFloat(KEY_READER_FONT_SIZE, value.coerceIn(12f, 36f)) }
    }

    fun getReaderLineSpacing(context: Context): Float = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getFloat(KEY_READER_LINE_SPACING, 1.35f)

    fun setReaderLineSpacing(context: Context, value: Float) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putFloat(KEY_READER_LINE_SPACING, value) }
    }

    fun isReaderDark(context: Context): Boolean = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_READER_DARK, false)

    fun setReaderDark(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putBoolean(KEY_READER_DARK, value) }
    }

    fun isReaderFitWidth(context: Context): Boolean = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_READER_FIT_WIDTH, true)

    fun setReaderFitWidth(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putBoolean(KEY_READER_FIT_WIDTH, value) }
    }

    fun isReaderRtl(context: Context): Boolean = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_READER_RTL, false)

    fun setReaderRtl(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putBoolean(KEY_READER_RTL, value) }
    }

    fun getLanguage(context: Context): Language = LanguageState.storedLanguage(context)
}

