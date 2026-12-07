package com.inkedpdf.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode

/**
 * High-contrast E-ink color tokens (Spec 04 §1.2).
 */
object EInkColors {
    val Background = Color(0xFFFFFFFF)
    val Foreground = Color(0xFF000000)
    val ActiveFill = Color(0xFF000000)
    val ActiveContent = Color(0xFFFFFFFF)
    val SecondaryBorder = Color(0xFF444444)
    val Disabled = Color(0xFF888888)
}

/**
 * Zero-ripple indication for E-ink displays to avoid ghosting and partial refresh artifacts.
 */
object NoRippleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : androidx.compose.ui.Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }

    override fun hashCode(): Int = -1
    override fun equals(other: Any?): Boolean = other === this
}

private val EInkColorScheme = lightColorScheme(
    primary = EInkColors.Foreground,
    onPrimary = EInkColors.ActiveContent,
    secondary = EInkColors.SecondaryBorder,
    onSecondary = EInkColors.ActiveContent,
    background = EInkColors.Background,
    onBackground = EInkColors.Foreground,
    surface = EInkColors.Background,
    onSurface = EInkColors.Foreground,
    surfaceVariant = EInkColors.Background,
    onSurfaceVariant = EInkColors.Foreground,
    outline = EInkColors.Foreground,
    outlineVariant = EInkColors.SecondaryBorder,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InkedPdfTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = EInkColorScheme,
    ) {
        CompositionLocalProvider(
            LocalIndication provides NoRippleIndication,
            LocalOverscrollFactory provides null,
        ) {
            content()
        }
    }
}
