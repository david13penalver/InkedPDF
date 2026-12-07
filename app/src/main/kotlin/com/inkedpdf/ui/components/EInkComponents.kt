package com.inkedpdf.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkedpdf.ui.theme.EInkColors

@Composable
fun EInkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    minHeight: Dp = 44.dp,
    fontSize: TextUnit = 14.sp,
) {
    val bg = when {
        !enabled -> EInkColors.Background
        selected -> EInkColors.ActiveFill
        else -> EInkColors.Background
    }
    val fg = when {
        !enabled -> EInkColors.Disabled
        selected -> EInkColors.ActiveContent
        else -> EInkColors.Foreground
    }
    val borderColor = if (enabled) EInkColors.Foreground else EInkColors.Disabled
    val borderWidth = if (selected) 2.dp else 1.5.dp

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = minHeight)
            .background(bg)
            .border(BorderStroke(borderWidth, borderColor))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = fontSize,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun EInkColorSwatch(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) EInkColors.Foreground else EInkColors.SecondaryBorder,
            )
            .padding(3.dp)
            .background(color)
            .clickable(onClick = onClick),
    )
}

@Composable
fun EInkDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = EInkColors.Foreground,
    )
}
