package dev.kinbridge.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Verbatim
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.theme.LivingGlassTheme

@Composable
internal fun ToolDetail(detail: Verbatim) {
    val colors = glassColors
    BasicText(
        detail.text, Modifier.fillMaxWidth().glassWell(colors, 12.dp).padding(12.dp),
        LivingGlassTheme.typography.small.copy(fontFamily = FontFamily.Monospace, color = colors.ink2),
    )
}
