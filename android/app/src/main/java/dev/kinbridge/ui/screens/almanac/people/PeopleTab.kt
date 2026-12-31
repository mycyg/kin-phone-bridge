package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.ContactRules
import dev.kinbridge.ui.Feature
import dev.kinbridge.ui.ImpressionCard
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PeopleState
import dev.kinbridge.ui.Stranger
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.PageBody
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.arrives
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.LivingRows
import dev.kinbridge.ui.screens.almanac.days.dayOf
import dev.kinbridge.ui.screens.almanac.days.rememberMinute
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.delay

/** 人物: everybody she knows, as beads. One of them slides over the list when one wants to know more. */
@Composable
internal fun PeopleTab(state: KinUiState, vm: KinViewModel, room: PeopleRoom) {
    val people = state.people
    val seesPeople = state.house.features[Feature.IMPRESSIONS] != false
    PageBody {
        Column(Modifier.arrives(0).fillMaxWidth().panel().padding(horizontal = 10.dp, vertical = 10.dp)) {
            if (seesPeople) {
                val progress = state.almanac.impressionRefresh[""]
                dev.kinbridge.ui.glass.LivingGlassButton(when {
                    progress?.running == true -> "正在整理"
                    progress?.hasMore == true -> "接着整理"
                    else -> "重新整理全部"
                }, { vm.refreshImpressions("") }, enabled = progress?.running != true)
                progress?.message?.let { Words(it, style = type.body) }
                progress?.summary?.let { Words(it, style = type.body) }
            }
            if (people.people.isEmpty() && people.groups.isEmpty()) Unread(state.error, { vm.selectAlmanacTab(AlmanacTab.PEOPLE) }, Modifier.padding(10.dp))
            else PeopleList(people, seesPeople, rememberMinute(), room) { someoneLines(it, seesPeople, room, vm) }
        }
    }
}

/** What one would ask her about somebody. */
private val Someone.asks: String
    get() = if (isYou) "在你眼里，我是个怎样的人？" else if (isGroup) "说说「$who」这个群最近在聊什么" else "说说你眼里的「$who」"

/** What can be done with somebody, from the list and from their page. */
internal fun someoneLines(
    one: Someone, seesPeople: Boolean, room: PeopleRoom, vm: KinViewModel,
    think: () -> Unit = {
        room.open(Guest.Somebody(one.ref))
        vm.refreshImpressions(one.ref.raw)
    },
): List<MenuItem> = listOfNotNull(
    MenuItem(if (one.isYou) "问她怎么看你" else "和她聊聊", GlassIcons.Presence) { vm.talk(one.asks) },
    MenuItem("改名字和账号", GlassIcons.Pencil) { room.open(Guest.Somebody(one.ref), details = true) },
    MenuItem("再想想", GlassIcons.Refresh, "她翻翻有关的话", act = think).takeIf { seesPeople && !one.isGroup },
    MenuItem("移走", GlassIcons.Trash, isDanger = true, opensGroup = true) {
        room.close()
        when (one) {
            is Someone.One -> vm.people.removePerson(one.person)
            is Someone.Several -> vm.people.removeGroup(one.group)
        }
    }.takeIf { !one.isYou },
)

private sealed interface PeopleRow {
    data class Name(val text: String) : PeopleRow
    data class Known(val one: Someone, val card: ImpressionCard?) : PeopleRow
    data class Unknown(val stranger: Stranger) : PeopleRow
}

@Composable
private fun PeopleList(people: PeopleState, seesPeople: Boolean, now: Long, room: PeopleRoom, lines: (Someone) -> List<MenuItem>) {
    val rows = remember(people.people, people.groups, people.strangers, people.impressions, seesPeople) { rowsOf(people, seesPeople) }
    LivingRows(rows, { row -> when (row) { is PeopleRow.Name -> row.text; is PeopleRow.Known -> row.one.ref; is PeopleRow.Unknown -> "?" + row.stranger.ref.raw } }) { row ->
        when (row) {
            is PeopleRow.Name -> Words(row.text, Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp), type.small, glassColors.ink3)
            is PeopleRow.Known -> KnownRow(row.one, row.card, { room.open(Guest.Somebody(row.one.ref)) }) { lines(row.one) }
            is PeopleRow.Unknown -> UnknownRow(row.stranger, now) { room.open(Guest.New(row.stranger)) }
        }
    }
    Hair(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
    Door("介绍一个人", null, GlassIcons.Plus) { room.open(Guest.New(null)) }
    Door("她怎么找人", mannersSay(people.rules), GlassIcons.Bell) { room.open(Guest.Manners) }
}

private fun rowsOf(people: PeopleState, seesPeople: Boolean): List<PeopleRow> {
    fun known(one: Someone) = PeopleRow.Known(one, people.impressions[one.ref.raw]?.takeIf { seesPeople })
    val (deciding, others) = people.people.partition { it.isYou || it.isOwner }
    return buildList {
        deciding.sortedByDescending { it.isYou }.forEach { add(known(Someone.One(it))) }
        if (others.isNotEmpty()) add(PeopleRow.Name("认识的"))
        others.forEach { add(known(Someone.One(it))) }
        if (people.groups.isNotEmpty()) add(PeopleRow.Name("群"))
        people.groups.forEach { add(known(Someone.Several(it))) }
        if (people.strangers.isNotEmpty()) add(PeopleRow.Name("还不认识的"))
        people.strangers.forEach { add(PeopleRow.Unknown(it)) }
    }
}

private fun mannersSay(rules: ContactRules?): String? =
    if (rules == null) null else if (!rules.on) "现在不主动找人" else Words.quietSays(rules)?.let { "$it 不打扰" }

@Composable
private fun KnownRow(one: Someone, card: ImpressionCard?, onOpen: () -> Unit, lines: () -> List<MenuItem>) {
    val wants = card?.items?.any { it.change != null } == true
    val small = if (one.isYou) null else if (one is Someone.One && one.person.isOwner) "和你一起做主" else one.places.ifEmpty { null }
    Line(
        one.title, small, onOpen, Modifier.holdsMenu(one.title, lines), news = if (wants) "她有句话想改" else if (card?.waiting == true) "又有新的了" else null, isWarm = wants,
    ) { Bead(one) }
}

@Composable
private fun UnknownRow(stranger: Stranger, now: Long, onOpen: () -> Unit) {
    val place = stranger.app ?: "别处"
    Line(
        stranger.name ?: if (stranger.isGroup) "一个群" else "有个人",
        Words.beside(stranger.at?.let { Words.sayDay(dayOf(it), dayOf(now)) }, "在", place, "说过话"), onOpen, isQuiet = true,
    ) { Hollow(stranger.isGroup) { Words("?", style = type.title3, color = glassColors.ink2, lines = 1) } }
}

@Composable
private fun Door(name: String, small: String?, icon: ImageVector, onOpen: () -> Unit) =
    Line(name, small, onOpen, isQuiet = true) { Hollow { GlassIcon(icon, glassColors.ink2, 18.dp) } }

/** Where there is no face yet. */
@Composable
private fun Hollow(isGroup: Boolean = false, sign: @Composable () -> Unit) {
    val colors = glassColors
    Box(
        Modifier.size(44.dp).background(colors.void.copy(alpha = 0.22f), if (isGroup) RoundedCornerShape(14.dp) else CircleShape).clearAndSetSemantics { },
        Alignment.Center,
    ) { sign() }
}

@Composable
private fun Line(
    name: String, small: String?, onOpen: () -> Unit, modifier: Modifier = Modifier, news: String? = null, isWarm: Boolean = false, isQuiet: Boolean = false,
    bead: @Composable () -> Unit,
) {
    val colors = glassColors
    Row(
        modifier.fillMaxWidth().glassClickable(20.dp, onClick = onOpen).semantics { if (news != null) stateDescription = news }.heightIn(min = 62.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        bead()
        Column(Modifier.weight(1f)) {
            Words(name, style = type.body.copy(fontWeight = if (isQuiet) FontWeight.Normal else FontWeight.Medium), color = if (isQuiet) colors.ink2 else colors.ink)
            if (small != null) Words(small, Modifier.padding(top = 1.dp), type.small, colors.ink3)
        }
        if (news != null) News(isWarm)
        GlassIcon(GlassIcons.ChevronRight, colors.ink3, 15.dp)
    }
}

/** She would like to change a sentence, or has heard something new. The line itself says which. */
@Composable
private fun News(isWarm: Boolean) {
    val colors = glassColors
    Spacer(
        Modifier.size(12.dp).drawBehind {
            if (!isWarm) return@drawBehind drawCircle(colors.lum, 3.dp.toPx(), alpha = 0.85f)
            drawCircle(colors.warn, 7.dp.toPx(), alpha = 0.18f)
            val side = 6.4.dp.toPx()
            rotate(45f) { drawRect(colors.warn, Offset((size.width - side) / 2f, (size.height - side) / 2f), Size(side, side)) }
        },
    )
}

/** Nothing is here yet: it is on its way, or it did not come. */
@Composable
internal fun Unread(error: String?, onAgain: () -> Unit, modifier: Modifier = Modifier, lines: Int = 5) {
    var hasFailed by remember { mutableStateOf(false) }
    LaunchedEffect(error) { if (error != null) hasFailed = true }
    LaunchedEffect(hasFailed) {
        if (hasFailed) return@LaunchedEffect
        delay(12_000)
        hasFailed = true
    }
    if (!hasFailed) Waiting(modifier, lines) else Again({
        hasFailed = false
        onAgain()
    }, modifier)
}
