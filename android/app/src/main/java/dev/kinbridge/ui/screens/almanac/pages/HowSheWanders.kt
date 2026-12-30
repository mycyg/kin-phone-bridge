package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.ExploreHabits
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.OutingPace
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.ExploreChange
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Toggle
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word

private const val Hour = 60
private val apart = listOf(
    0 to "不用等", 30 to "半小时", Hour to "1 小时", 2 * Hour to "2 小时", 4 * Hour to "4 小时", 8 * Hour to "8 小时",
    24 * Hour to "一天", 72 * Hour to "三天", 168 * Hour to "一周",
)

/** What stands there now is among the choices, also if somebody chose it elsewhere. */
internal fun gapsWith(now: Int?): List<Pair<Int, String>> =
    if (now == null || apart.any { it.first == now }) apart else (apart + (now to (Words.saySpan(now * 60_000L) ?: "$now 分钟"))).sortedBy { it.first }

/** How often she goes out, and where to. Everything counts at once; there is nothing to save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HowSheWanders(habits: ExploreHabits, now: Long, vm: KinViewModel, from: Unfold?, close: () -> Unit) {
    val menus = LocalMenus.current
    fun change(change: ExploreChange) { vm.shelf.explore(change) }
    GlassSheet("怎么逛", close, from = from) {
        if (!habits.resting) Words.cadenceSays(habits, now)?.let { Quiet(it, Modifier.padding(bottom = 8.dp)) }
        Toggle("她可以自己出门", !habits.resting) { change(ExploreChange(resting = !it)) }
        if (!habits.resting) {
            Choice("多久出门一次", habits.pace?.word) {
                menus.open("多久出门一次") {
                    OutingPace.entries.map { pace -> MenuItem(pace.word, isChosen = pace == habits.pace) { change(ExploreChange(pace = pace)) } }
                }
            }
            Choice("两次之间至少隔", gapsWith(habits.gapMinutes).firstOrNull { it.first == habits.gapMinutes }?.second) {
                menus.open("两次之间至少隔") {
                    gapsWith(habits.gapMinutes).map { (minutes, words) ->
                        MenuItem(words, isChosen = minutes == habits.gapMinutes) { change(ExploreChange(gapMinutes = minutes)) }
                    }
                }
            }
        }
        Words("去看什么", Modifier.padding(top = 14.dp, bottom = 2.dp), type.title3)
        var writing by remember { mutableStateOf("") }
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp)) {
            habits.directions.forEach { way -> Tag(way) { change(ExploreChange(directions = habits.directions - way)) } }
            ShortField(writing, "再加一样", { writing = it }, {
                val wanted = writing.trim()
                writing = ""
                if (wanted.isNotEmpty() && wanted !in habits.directions) change(ExploreChange(directions = habits.directions + wanted))
            })
        }
        val minds = habits.interests.take(4)
        if (minds.isNotEmpty()) Quiet("她自己最近在意${Words.inARow(minds)}。", Modifier.padding(top = 10.dp, bottom = 6.dp))
    }
}

/** What is so now, and the menu to have it otherwise. */
@Composable
private fun Choice(label: String, value: String?, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().glassClickable(16.dp, onClick = open).heightIn(min = 52.dp).padding(vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Words(label, Modifier.weight(1f))
        value?.let { Words(it, color = glassColors.ink2, lines = 1) }
        GlassIcon(GlassIcons.ChevronDown, glassColors.ink3, 15.dp)
    }
}
