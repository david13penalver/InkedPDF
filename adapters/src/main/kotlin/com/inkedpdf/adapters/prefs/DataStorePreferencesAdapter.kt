package com.inkedpdf.adapters.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PreferencesPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStorePreferencesAdapter(
    private val context: Context,
) : PreferencesPort {

    private object Keys {
        val DEFAULT_AUTO_CROP = booleanPreferencesKey("default_auto_crop")
        val DEFAULT_VIEW_MODE = stringPreferencesKey("default_view_mode")
        val DEFAULT_TOOL = stringPreferencesKey("default_tool")
        val DEFAULT_HIGHLIGHT_COLOR = stringPreferencesKey("default_highlight_color")
        val DEFAULT_INK_COLOR = stringPreferencesKey("default_ink_color")
        val DEFAULT_INK_WIDTH = stringPreferencesKey("default_ink_width")
        val ALLOW_FINGER_DRAWING = booleanPreferencesKey("allow_finger_drawing")
        val TWO_FINGER_SWIPE_PAGINATION = booleanPreferencesKey("two_finger_swipe_pagination")
        val HARDWARE_KEY_PAGINATION = booleanPreferencesKey("hardware_key_pagination")
        val HIGHLIGHT_OPACITY = floatPreferencesKey("highlight_opacity")
    }

    override fun observeSettings(): Flow<AppSettings> =
        context.settingsDataStore.data.map { prefs ->
            AppSettings(
                defaultAutoCrop = prefs[Keys.DEFAULT_AUTO_CROP] ?: true,
                defaultViewMode = prefs[Keys.DEFAULT_VIEW_MODE]
                    ?.let { runCatching { ReadingViewMode.valueOf(it) }.getOrNull() }
                    ?: ReadingViewMode.PAGE,
                defaultTool = prefs[Keys.DEFAULT_TOOL]?.let { runCatching { ToolMode.valueOf(it) }.getOrNull() }
                    ?: ToolMode.HIGHLIGHT,
                defaultHighlightColor = prefs[Keys.DEFAULT_HIGHLIGHT_COLOR]
                    ?.let { runCatching { HighlightColor.valueOf(it) }.getOrNull() }
                    ?: HighlightColor.YELLOW,
                defaultInkColor = prefs[Keys.DEFAULT_INK_COLOR]
                    ?.let { runCatching { InkColor.valueOf(it) }.getOrNull() }
                    ?: InkColor.RED,
                defaultInkWidth = prefs[Keys.DEFAULT_INK_WIDTH]
                    ?.let { runCatching { StrokeWidth.valueOf(it) }.getOrNull() }
                    ?: StrokeWidth.MEDIUM,
                allowFingerDrawing = prefs[Keys.ALLOW_FINGER_DRAWING] ?: false,
                twoFingerSwipePagination = prefs[Keys.TWO_FINGER_SWIPE_PAGINATION] ?: true,
                hardwareKeyPagination = prefs[Keys.HARDWARE_KEY_PAGINATION] ?: true,
                highlightOpacity = (prefs[Keys.HIGHLIGHT_OPACITY] ?: 0.42f).coerceIn(0.20f, 0.70f),
            )
        }

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                defaultAutoCrop = prefs[Keys.DEFAULT_AUTO_CROP] ?: true,
                defaultViewMode = prefs[Keys.DEFAULT_VIEW_MODE]
                    ?.let { runCatching { ReadingViewMode.valueOf(it) }.getOrNull() }
                    ?: ReadingViewMode.PAGE,
                defaultTool = prefs[Keys.DEFAULT_TOOL]?.let { runCatching { ToolMode.valueOf(it) }.getOrNull() }
                    ?: ToolMode.HIGHLIGHT,
                defaultHighlightColor = prefs[Keys.DEFAULT_HIGHLIGHT_COLOR]
                    ?.let { runCatching { HighlightColor.valueOf(it) }.getOrNull() }
                    ?: HighlightColor.YELLOW,
                defaultInkColor = prefs[Keys.DEFAULT_INK_COLOR]
                    ?.let { runCatching { InkColor.valueOf(it) }.getOrNull() }
                    ?: InkColor.RED,
                defaultInkWidth = prefs[Keys.DEFAULT_INK_WIDTH]
                    ?.let { runCatching { StrokeWidth.valueOf(it) }.getOrNull() }
                    ?: StrokeWidth.MEDIUM,
                allowFingerDrawing = prefs[Keys.ALLOW_FINGER_DRAWING] ?: false,
                twoFingerSwipePagination = prefs[Keys.TWO_FINGER_SWIPE_PAGINATION] ?: true,
                hardwareKeyPagination = prefs[Keys.HARDWARE_KEY_PAGINATION] ?: true,
                highlightOpacity = prefs[Keys.HIGHLIGHT_OPACITY] ?: 0.42f,
            )
            val updated = transform(current)
            prefs[Keys.DEFAULT_AUTO_CROP] = updated.defaultAutoCrop
            prefs[Keys.DEFAULT_VIEW_MODE] = updated.defaultViewMode.name
            prefs[Keys.DEFAULT_TOOL] = updated.defaultTool.name
            prefs[Keys.DEFAULT_HIGHLIGHT_COLOR] = updated.defaultHighlightColor.name
            prefs[Keys.DEFAULT_INK_COLOR] = updated.defaultInkColor.name
            prefs[Keys.DEFAULT_INK_WIDTH] = updated.defaultInkWidth.name
            prefs[Keys.ALLOW_FINGER_DRAWING] = updated.allowFingerDrawing
            prefs[Keys.TWO_FINGER_SWIPE_PAGINATION] = updated.twoFingerSwipePagination
            prefs[Keys.HARDWARE_KEY_PAGINATION] = updated.hardwareKeyPagination
            prefs[Keys.HIGHLIGHT_OPACITY] = updated.highlightOpacity.coerceIn(0.20f, 0.70f)
        }
    }
}
