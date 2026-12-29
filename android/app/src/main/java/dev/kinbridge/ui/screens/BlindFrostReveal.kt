package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

@Composable internal fun BlindFrostReveal(batch: String, reduced: Boolean, reveal: () -> Unit) {
    val c = glassColors
    val haptics = rememberLivingGlassHaptics()
    val latest by rememberUpdatedState(reveal)
    val progress = remember(batch) { mutableFloatStateOf(0f) }
    val shimmer = if (!reduced) rememberInfiniteTransition(label = "霜光").animateFloat(0f, 1f,
        infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Reverse), label = "晶面") else null
    fun open() { haptics.click(); latest() }
    Box(Modifier.fillMaxWidth().height(154.dp).clip(RoundedCornerShape(20.dp))
        .pointerInput(batch) {
            var distance = 0f
            detectHorizontalDragGestures(onDragStart = { distance = 0f },
                onDragCancel = { progress.floatValue = 0f },
                onDragEnd = { if (progress.floatValue >= .6f) open(); progress.floatValue = 0f }) { change, dx ->
                change.consume()
                distance += dx
                progress.floatValue = (abs(distance) / size.width).coerceAtMost(1f)
            }
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val offset = (shimmer?.value ?: .5f) * size.width
            drawRect(Brush.linearGradient(listOf(c.depth, c.lifted, c.depth)))
            for (i in -4..20) {
                val x = i * size.width / 16
                val alpha = (.06f + .28f * (1 - abs(x - offset) / size.width)).coerceIn(.04f, .4f)
                drawLine(c.spec, Offset(x, 0f), Offset(x + size.height * .45f, size.height),
                    if (i % 2 == 0) 12.dp.toPx() else 2.dp.toPx(), alpha = alpha * (1 - progress.floatValue))
            }
            drawLine(c.lum, Offset(0f, size.height), Offset(size.width * progress.floatValue, size.height), 8.dp.toPx())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Words("盲审中 · 横向擦开", style = type.voiceM)
            LivingGlassButton("一起揭开", ::open, icon = GlassIcons.Lock)
        }
    }
}
