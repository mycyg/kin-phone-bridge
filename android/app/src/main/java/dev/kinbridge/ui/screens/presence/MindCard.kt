package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type

internal const val NoThought = "这会儿没想什么。"

/** @param since 18 分钟前, or what she is busy with this minute. */
@Composable
internal fun MindCard(thought: String?, since: String?, isRead: Boolean, onTalk: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Micro(Card.MIND.title)
            if (since != null) Micro(since)
            Spacer(Modifier.weight(1f))
            TalkKey(onTalk)
        }
        if (isRead) RunsOut(thought ?: NoThought, Modifier.weight(1f).padding(end = 8.dp)) else Waiting(Modifier.padding(top = 10.dp, end = 8.dp), lines = 4)
    }
}

/** Small to look at, large enough for a thumb. */
@Composable
private fun TalkKey(onTalk: () -> Unit) {
    Box(Modifier.glassClickable(24.dp, onClick = onTalk).height(48.dp), Alignment.Center) {
        Box(Modifier.height(32.dp).glassKey(glassColors, 16.dp).padding(horizontal = 16.dp), Alignment.Center) { Words("和她聊聊", style = type.label.onLight(), lines = 1) }
    }
}

/** Her words in the room there is. What does not fit fades instead of being cut off. */
@Composable
private fun RunsOut(text: String, modifier: Modifier) {
    var goesOn by remember(text) { mutableStateOf(false) }
    Box(modifier.fillMaxWidth(), Alignment.CenterStart) {
        Text(
            text,
            Modifier
                .graphicsLayer { compositingStrategy = if (goesOn) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                .drawWithCache {
                    val far = 34.dp.toPx()
                    val fade = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - far, endY = size.height - 2.dp.toPx())
                    onDrawWithContent {
                        drawContent()
                        if (goesOn) drawRect(fade, blendMode = BlendMode.DstIn)
                    }
                },
            glassColors.ink, style = type.voiceM.copy(fontSize = 15.sp, lineHeight = 22.sp).onLight(), overflow = TextOverflow.Clip,
            onTextLayout = { goesOn = it.hasVisualOverflow },
        )
    }
}
