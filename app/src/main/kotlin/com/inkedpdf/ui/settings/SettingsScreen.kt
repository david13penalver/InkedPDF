package com.inkedpdf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkedpdf.domain.model.*
import com.inkedpdf.ui.components.EInkButton
import com.inkedpdf.ui.components.EInkDivider
import com.inkedpdf.ui.theme.EInkColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasAllFilesAccess: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onToggleDefaultAutoCrop: (Boolean) -> Unit,
    onSelectDefaultViewMode: (ReadingViewMode) -> Unit,
    onToggleAllowFingerDrawing: (Boolean) -> Unit,
    onToggleTwoFingerSwipe: (Boolean) -> Unit,
    onToggleHardwareKeys: (Boolean) -> Unit,
    onSelectDefaultTool: (ToolMode) -> Unit,
    onAdjustHighlightOpacity: (Float) -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EInkColors.Background)
            .systemBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EInkButton(text = "← Back", onClick = onBack)
            Text(
                text = "Settings",
                color = EInkColors.Foreground,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        EInkDivider()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsToggleRow(
                title = "Auto Margin Cropping (Default)",
                subtitle = "Automatically trim academic white margins. Can always be toggled per document.",
                checked = settings.defaultAutoCrop,
                onToggle = { onToggleDefaultAutoCrop(!settings.defaultAutoCrop) },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, EInkColors.Foreground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Default Reading View", color = EInkColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    text = "Column Flow zooms into two-column prose while keeping abstracts, tables, and figures full-width.",
                    color = EInkColors.SecondaryBorder,
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EInkButton(
                        text = "Page",
                        selected = settings.defaultViewMode == ReadingViewMode.PAGE,
                        onClick = { onSelectDefaultViewMode(ReadingViewMode.PAGE) },
                    )
                    EInkButton(
                        text = "Column Flow",
                        selected = settings.defaultViewMode == ReadingViewMode.COLUMN_FLOW,
                        onClick = { onSelectDefaultViewMode(ReadingViewMode.COLUMN_FLOW) },
                    )
                }
            }

            SettingsToggleRow(
                title = "Allow Finger Drawing in Draw Mode",
                subtitle = "When OFF, Draw mode accepts stylus only (palm rejection). Highlight mode always accepts both.",
                checked = settings.allowFingerDrawing,
                onToggle = { onToggleAllowFingerDrawing(!settings.allowFingerDrawing) },
            )

            SettingsToggleRow(
                title = "Two-Finger Horizontal Swipe Pagination",
                subtitle = "Swipe horizontally with two fingers to turn pages without conflicting with highlights.",
                checked = settings.twoFingerSwipePagination,
                onToggle = { onToggleTwoFingerSwipe(!settings.twoFingerSwipePagination) },
            )

            SettingsToggleRow(
                title = "Hardware Volume / Page Key Pagination",
                subtitle = "Use Volume Down/Up or Page keys to turn pages.",
                checked = settings.hardwareKeyPagination,
                onToggle = { onToggleHardwareKeys(!settings.hardwareKeyPagination) },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, EInkColors.Foreground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Default Reader Tool", color = EInkColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ToolMode.HIGHLIGHT, ToolMode.DRAW, ToolMode.PAN).forEach { mode ->
                        EInkButton(
                            text = mode.name,
                            selected = settings.defaultTool == mode,
                            onClick = { onSelectDefaultTool(mode) },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, EInkColors.Foreground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Kaleido 3 Highlight Opacity: ${(settings.highlightOpacity * 100).toInt()}%",
                    color = EInkColors.Foreground,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.32f to "32%", 0.42f to "42%", 0.55f to "55%").forEach { (op, label) ->
                        EInkButton(
                            text = label,
                            selected = kotlin.math.abs(settings.highlightOpacity - op) < 0.03f,
                            onClick = { onAdjustHighlightOpacity(op) },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, EInkColors.Foreground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Android 11 Direct Folder Access", color = EInkColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    text = if (hasAllFilesAccess) {
                        "Granted: atomic in-place saves enabled for direct local Drive sync folders."
                    } else {
                        "Optional: grant All Files Access for direct local folder atomic renames, or keep using SAF '+ Folder'."
                    },
                    color = EInkColors.SecondaryBorder,
                    fontSize = 13.sp,
                )
                if (!hasAllFilesAccess) {
                    EInkButton(text = "Open Android Files Access", onClick = onRequestAllFilesAccess)
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EInkColors.Foreground)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = EInkColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = EInkColors.SecondaryBorder, fontSize = 13.sp)
        }
        EInkButton(
            text = if (checked) "ON" else "OFF",
            selected = checked,
            onClick = onToggle,
        )
    }
}
