package dev.kinbridge.ui.screens.almanac.memory

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.ElsewhereTurn
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.Patiently
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.ImmutableList

/** What was said in other places, hers and theirs. Only to read, and to go on talking about. */
@Composable
internal fun ElsewherePart(turns: ImmutableList<ElsewhereTurn>, asked: String, link: LinkState, now: Long, talk: (String) -> Unit) {
    val found = remember(turns, asked) { if (asked.isEmpty()) turns else turns.filter { litRanges(it.text, asked).isNotEmpty() } }
    if (found.isEmpty()) return if (asked.isNotEmpty()) Empty("别处没人说起「$asked」。") else Patiently(3, link) { Empty("她最近没在别处说过话。") }
    Sifted(found, { it.ref.raw }) { turn, place ->
        Column(Modifier.comesIn(place)) {
            if (place > 0) Hair(Modifier.padding(start = 54.dp, end = 10.dp))
            TurnRow(turn, asked, now, talk)
        }
    }
}

@Composable
private fun TurnRow(turn: ElsewhereTurn, asked: String, now: Long, talk: (String) -> Unit) {
    val context = LocalContext.current
    val notices = Notices.current
    fun menu() = listOf(
        MenuItem("和她聊聊", GlassIcons.Presence) { talk(turn.text) },
        MenuItem("复制", GlassIcons.Copy) {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", turn.text))
            notices.show("已复制")
        },
    )
    Row(Modifier.fillMaxWidth().holdsMenu(turn.text, ::menu).padding(start = 6.dp, top = 13.dp, end = 2.dp, bottom = 13.dp)) {
        Bead(turn.app ?: "其他", turn.app ?: "其他", isGroup = true)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            LitWords(turn.text, asked, voice)
            Words(turn.saidWhere(now), Modifier.padding(top = 2.dp), type.small.withNumerals(), glassColors.ink2, 2)
        }
        More("这句话", Modifier.offset(y = (-9).dp), ::menu)
    }
}

/** 今天 10:50，她在 微信里说. */
internal fun ElsewhereTurn.saidWhere(now: Long): String {
    val where = when (val place = app) { null -> "在别处"; "群里" -> "在群里"; else -> Words.beside("在", place, "里") }
    return listOfNotNull(at?.let { Words.sayWhen(it, now) }, Words.beside(Words.speaker(this), where, "说"), "发送失败".takeIf { !arrived }).joinToString("，")
}
