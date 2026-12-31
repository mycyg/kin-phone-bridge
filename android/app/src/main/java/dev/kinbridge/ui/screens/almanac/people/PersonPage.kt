package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.Delivery
import dev.kinbridge.ui.DeliveryState
import dev.kinbridge.ui.Feature
import dev.kinbridge.ui.ImpressionCard
import dev.kinbridge.ui.ImpressionRefreshUi
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PeopleState
import dev.kinbridge.ui.Reach
import dev.kinbridge.ui.ReachReason
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.DeliveryAct
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingGlassSwitch
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.PageBody
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.Phrases
import dev.kinbridge.ui.screens.almanac.days.rememberMinute
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.coroutines.delay

/** More than so many portions in one go, and one had better come back later. */
private const val MostRounds = 8

/** The page that lies over the list of people, whoever it is about. */
@Composable
internal fun PersonOver(room: PeopleRoom, state: KinUiState, vm: KinViewModel, modifier: Modifier = Modifier) {
    val guest = room.guest ?: return
    val people = state.people
    val now = rememberMinute()
    // Whoever is taken off the list stays to be seen until their page has gone.
    val kept = remember(guest) { arrayOfNulls<Someone>(1) }
    val one = (guest as? Guest.Somebody)?.let { people.someone(it.ref)?.also { found -> kept[0] = found } ?: kept[0] }
    val title = when (guest) {
        is Guest.Somebody -> one?.who.orEmpty()
        Guest.Manners -> "主动联系设置"
        is Guest.New -> "添加联系人"
    }
    RoomPage(room, title, modifier) {
        AnimatedContent(guest, transitionSpec = { fadeIn(tween(220, 80)) togetherWith fadeOut(tween(150)) }, label = "guest", contentKey = { if (it is Guest.New) "new" else it }) { shown ->
            when (shown) {
                is Guest.Somebody -> if (one != null) Somebody(one, people, now, state, room, vm)
                Guest.Manners -> RoomBody(room) { Manners(people.rules, people.deliveries, now, vm, state.error) }
                is Guest.New -> RoomBody(room) { Meeting(shown.stranger, people, now, vm, room) }
            }
        }
    }
}

/** The way back, what can be done, and below it one pane that scrolls. */
@Composable
internal fun RoomBody(room: PeopleRoom, menu: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    PageBody(Modifier.padding(horizontal = LocalShellSpace.current.edge).imePadding()) {
        Column(Modifier.padding(top = 6.dp).fillMaxWidth().panel()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp, end = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                RoundKey(GlassIcons.Back, "返回联系人", room::close)
                menu()
            }
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 6.dp, end = 12.dp, bottom = 14.dp), content = content)
        }
    }
}

@Composable
private fun Somebody(one: Someone, people: PeopleState, now: Long, state: KinUiState, room: PeopleRoom, vm: KinViewModel) {
    val card = people.impressions[one.ref.raw]
    val seesPeople = state.house.features[Feature.IMPRESSIONS] != false
    val refresh = state.almanac.impressionRefresh[one.ref.raw]
    val thinking = rememberThinking(refresh) { vm.refreshImpressions(one.ref.raw) }
    RoomBody(room, menu = { More(one.who) { someoneLines(one, seesPeople, room, vm) { if (refresh?.running != true) thinking.begin() } } }) {
        Top(one, if (seesPeople && !one.isGroup) thinking.says(one, card, refresh, now) else null)
        ReachPart(one, people.reach[one.ref.raw], people.deliveries, now, vm)
        if (!one.isGroup) {
            if (!seesPeople) NotSeen { vm.house.setFeature(Feature.IMPRESSIONS, true) }
            else if (card == null && people.impressions.isEmpty()) Unread(state.error, { vm.selectAlmanacTab(AlmanacTab.PEOPLE) }, Modifier.padding(vertical = 20.dp), 3)
            else Facts(one, card, now, room, vm)
        }
        LaunchedEffect(one.ref) { if (!room.changesOf(one).isEmpty) room.showsDetails = true }
        Fold("资料", Modifier.padding(top = 10.dp), isOpen = room.showsDetails, onOpen = { room.showsDetails = it }) { Details(one, people, room, vm) }
    }
}

@Composable
private fun NotSeen(onSee: () -> Unit) {
    Column(Modifier.padding(vertical = 20.dp), Arrangement.spacedBy(12.dp)) {
        Words("人物印象卡已关闭", style = type.voiceM, color = glassColors.ink2)
        LivingGlassButton("启用人物印象卡", onSee)
    }
}

@Composable
private fun Top(one: Someone, says: String?) {
    val colors = glassColors
    Row(Modifier.fillMaxWidth().padding(end = 6.dp, bottom = 16.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Bead(one, size = 58.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Words(if (one.isGroup) one.name else Words.beside("她眼里的", one.who), Modifier.semantics { heading() }, type.title2.copy(fontSize = 24.sp, lineHeight = 31.sp))
            aliasAndPlaces(one)?.let { Phrases(it, style = type.label, color = colors.ink2) }
            if (says != null) AnimatedContent(says, transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(120)) }, label = "says") {
                Words(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, type.small, colors.ink3)
            }
        }
    }
}

/** 也叫小玛，用 微信 和 飞书. */
private fun aliasAndPlaces(one: Someone): String? {
    val others = (one as? Someone.One)?.person?.nicknames.orEmpty().filter { it != one.name && it != Words.you }
    return listOfNotNull(
        Words.beside("别名", Words.inARow(others)).takeIf { others.isNotEmpty() },
        (if (one.isGroup) Words.beside("在", one.places, "上") else Words.beside("用", one.places)).takeIf { one.accounts.isNotEmpty() },
    ).joinToString("，").ifEmpty { null }
}

/** One press, and she goes through what was said of somebody, portion by portion, until nothing is left. */
private class Thinking(private val ask: () -> Unit) {
    var rounds by mutableIntStateOf(0)
    var isFresh by mutableStateOf(false)

    fun begin() {
        rounds = 1
        ask()
    }

    fun goOn() {
        rounds++
        ask()
    }

    fun says(one: Someone, card: ImpressionCard?, refresh: ImpressionRefreshUi?, now: Long): String? = when {
        refresh?.running == true -> if (rounds > 1) "正在整理更早的对话" else if (one.isYou) "正在整理你们的对话" else Words.beside("正在整理与", one.who, "相关的对话")
        isFresh && refresh != null -> Words.refreshSays(refresh, one.who)
        card?.tidiedAt != null -> "${Words.sayAgo(card.tidiedAt, now)}整理过" + if (card.waiting) "，有新内容" else ""
        else -> null
    }
}

@Composable
private fun rememberThinking(refresh: ImpressionRefreshUi?, ask: () -> Unit): Thinking {
    val thinking = remember { Thinking(ask) }
    LaunchedEffect(refresh) {
        if (refresh == null) return@LaunchedEffect
        if (refresh.running) {
            if (thinking.rounds == 0) thinking.rounds = 1
            thinking.isFresh = false
            return@LaunchedEffect
        }
        if (thinking.rounds == 0) return@LaunchedEffect
        if (refresh.hasMore && refresh.failedReason == null && thinking.rounds < MostRounds) return@LaunchedEffect thinking.goOn()
        thinking.rounds = 0
        thinking.isFresh = true
        delay(4_200)
        thinking.isFresh = false
    }
    return thinking
}

/** Whether she may speak first, in one sentence with its switch, and what to do when something did not arrive. */
@Composable
private fun ReachPart(one: Someone, reach: Reach?, deliveries: List<Delivery>, now: Long, vm: KinViewModel) {
    val colors = glassColors
    val may = when (one) { is Someone.One -> one.person.mayReachOut; is Someone.Several -> one.group.mayJoinIn }
    val waits = may && reach?.why == ReachReason.ASKED_TO_WAIT && (reach.waitsUntil ?: 0) > now
    val trouble = remember(deliveries, one.name) { deliveries.filter { it.to == one.name && it.acts.isNotEmpty() }.maxByOrNull { it.at ?: 0 } }
    Hair(Modifier.padding(end = 6.dp))
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 6.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Phrases(reachWords(one, may, reach, now))
            val small = if (one.isGroup) "开启群聊插话后，Kin 才能接收微信群聊消息。".takeIf { !may && one.accounts.any { account -> account.app == "微信" } }
                else reach?.last?.takeIf { may && !waits }?.let { "上次是${Words.sayAgo(it, now)}" }
            if (small != null) Words(small, Modifier.padding(top = 1.dp), type.small, colors.ink3)
            if (waits) LivingGlassButton("取消等待", { vm.people.clearWait(one.ref) }, Modifier.padding(top = 8.dp))
        }
        LivingGlassSwitch(may, { next ->
            when (one) {
                is Someone.One -> vm.people.mayReachOut(one.person, next)
                is Someone.Several -> vm.people.mayJoinIn(one.group, next)
            }
        }, contentDescription = if (one.isGroup) "允许群聊插话" else "允许主动联系")
    }
    if (trouble != null) Trouble(trouble, now) { vm.people.deliver(trouble, it) }
    Hair(Modifier.padding(end = 6.dp))
}

/** What the host said before the switch was turned does not count any more. */
private fun reachWords(one: Someone, may: Boolean, reach: Reach?, now: Long): String = when {
    one.isGroup -> if (may) "无需提及即可回复" else "仅在被提及时回复"
    !may -> if (one.isYou) "仅回复你的消息" else "仅回复对方的消息"
    reach == null -> "已允许主动联系"
    else -> Words.reachSays(if (reach.why == ReachReason.PROACTIVE_OFF) reach.copy(why = null) else reach, now)
}

/** What can still be done about it, the likeliest first. While it is going to be looked at once more it can be sent again, afterwards only answered. */
internal val Delivery.acts: List<DeliveryAct>
    get() = when {
        state == DeliveryState.WAITING -> listOf(DeliveryAct.CANCEL, DeliveryAct.RETRY)
        state != DeliveryState.UNSURE && state != DeliveryState.REVIEW -> emptyList()
        checkAt != null -> listOf(DeliveryAct.ARRIVED, DeliveryAct.NOT_ARRIVED, DeliveryAct.RETRY, DeliveryAct.CANCEL)
        else -> listOf(DeliveryAct.ARRIVED, DeliveryAct.NOT_ARRIVED, DeliveryAct.DISMISS)
    }

internal val DeliveryAct.word: String
    get() = when (this) {
        DeliveryAct.RETRY -> "重新发送"
        DeliveryAct.CANCEL -> "取消发送"
        DeliveryAct.ARRIVED -> "确认已送达"
        DeliveryAct.NOT_ARRIVED -> "标记未送达"
        DeliveryAct.DISMISS -> "忽略"
    }

/** 今天 09:10 捎的话，不确定送到没有. */
internal fun deliveryLine(delivery: Delivery, now: Long): String = listOfNotNull(
    listOfNotNull(delivery.at?.let { Words.sayWhen(it, now) }, delivery.kind?.word).joinToString(" ").ifEmpty { null }, Words.deliverySays(delivery, now),
).joinToString("，")

@Composable
private fun Trouble(delivery: Delivery, now: Long, onAct: (DeliveryAct) -> Unit) {
    val acts = delivery.acts
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Words(deliveryLine(delivery, now), style = type.small, color = if (delivery.state == DeliveryState.WAITING) glassColors.ink2 else glassColors.warn)
            delivery.text?.let { Words("「$it」", Modifier.padding(top = 1.dp), type.small, glassColors.ink2, 2) }
        }
        LivingGlassButton(acts.first().word, { onAct(acts.first()) })
        if (acts.size > 1) More("这句话") { acts.drop(1).map { MenuItem(it.word) { onAct(it) } } }
    }
}
