package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.delay

private val Margin = 46.dp

/** What was begun under a page and not sent waits there. */
private object BegunUnderPages {
    val words = mutableStateMapOf<String, String>()
}

/** The red line of an exercise book, down the whole page. */
@Composable
internal fun Modifier.marginOfTheDiary(): Modifier {
    val light = glassColors.lum.copy(alpha = 0.42f)
    return drawBehind { drawRect(light, Offset(Margin.toPx() - 12.dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) }
}

/** A page of her diary. What you write under it stands there in your hand. */
@Composable
internal fun DiaryPageInside(leaf: Leaf.FromDiary, takesReplies: Boolean, now: Long, vm: KinViewModel, openSettings: () -> Unit) {
    val page = leaf.page
    val state by vm.state.collectAsState()
    var sending by remember(page.ref) { mutableStateOf<String?>(null) }
    val mine = sending?.takeIf { said -> page.replies.none { it.text == said } }
    LaunchedEffect(page.replies.size) { if (sending != null) { delay(1_000); sending = null } }
    val focus = LocalFocusManager.current
    Column(Modifier.padding(start = Margin, end = PaneSide)) {
        Words(leaf.title(now), Modifier.padding(bottom = 8.dp), type.title2)
        WrittenOnLines(page.text)
        page.replies.forEach { Handwritten(it.text, it.at?.let { at -> Words.sayDay(dayOf(at), dayOf(now)) }) }
        mine?.let { Handwritten(it, "刚刚", Modifier.arrives(0)) }
        if (takesReplies) {
            val begun = BegunUnderPages.words[page.ref.raw].orEmpty()
            fun leave() {
                val said = begun.trim()
                if (said.isEmpty()) return
                sending = said
                BegunUnderPages.words -= page.ref.raw
                // The keyboard goes, so that one sees the line where it stands now.
                focus.clearFocus()
                vm.shelf.answerDiary(page.ref, said)
            }
            Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(9.dp), Alignment.Bottom) {
                Field(begun, "在下面写一句，她会看到", Modifier.weight(1f), multi = true) { BegunUnderPages.words[page.ref.raw] = it }
                LivingGlassButton("留下", ::leave, enabled = begun.isNotBlank() && mine == null)
            }
        } else LivingGlassButton("想在下面写一句，去设置里打开", openSettings, Modifier.padding(top = 8.dp), GlassButtonStyle.BARE)
        if (state.shelf.diaryCursor != null && state.shelf.diary.lastOrNull()?.ref == page.ref)
            LivingGlassButton("加载更早", vm::loadOlderDiary, style = GlassButtonStyle.BARE)
    }
}

/** Written by hand: each line stands on its rule, and one stays empty between two thoughts. */
@Composable
internal fun WrittenOnLines(text: String, modifier: Modifier = Modifier) {
    val written = remember(text) { paragraphs(text).joinToString("\n\n") }
    val hand = type.voiceM.copy(fontSize = 17.5.sp).onLines(ReadingLine)
    Words(written, modifier.fillMaxWidth().ruled(glassColors, hand), hand)
}

/** Your line, leaning, from the right. */
@Composable
private fun Handwritten(text: String, day: String?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.End) {
        Words(text, Modifier.widthIn(max = 270.dp), type.voiceM.copy(fontSize = 17.sp, lineHeight = 28.sp, fontStyle = FontStyle.Italic, textAlign = TextAlign.End), glassColors.lum)
        if (day != null) Words(day, style = type.small, color = glassColors.ink2, lines = 1)
    }
}
