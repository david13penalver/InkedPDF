package com.inkedpdf.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PreferencesPort
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesPort: PreferencesPort,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = preferencesPort.observeSettings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun setDefaultAutoCrop(enabled: Boolean) = update { it.copy(defaultAutoCrop = enabled) }
    fun setDefaultViewMode(mode: ReadingViewMode) = update { it.copy(defaultViewMode = mode) }
    fun setDefaultTool(tool: ToolMode) = update { it.copy(defaultTool = tool) }
    fun setDefaultHighlightColor(color: HighlightColor) = update { it.copy(defaultHighlightColor = color) }
    fun setDefaultInkColor(color: InkColor) = update { it.copy(defaultInkColor = color) }
    fun setDefaultInkWidth(width: StrokeWidth) = update { it.copy(defaultInkWidth = width) }
    fun setAllowFingerDrawing(enabled: Boolean) = update { it.copy(allowFingerDrawing = enabled) }
    fun setTwoFingerSwipePagination(enabled: Boolean) = update { it.copy(twoFingerSwipePagination = enabled) }
    fun setHardwareKeyPagination(enabled: Boolean) = update { it.copy(hardwareKeyPagination = enabled) }
    fun setHighlightOpacity(opacity: Float) = update { it.copy(highlightOpacity = opacity.coerceIn(0.20f, 0.70f)) }

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            preferencesPort.updateSettings(transform)
        }
    }
}
