package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.ContactRules
import dev.kinbridge.ui.Delivery
import dev.kinbridge.ui.DeliveryKind
import dev.kinbridge.ui.DeliveryState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.DeliveryAct
import dev.kinbridge.ui.actions.RulesChange
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassStepper
import dev.kinbridge.ui.glass.LivingGlassSwitch
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.Choice
import dev.kinbridge.ui.screens.almanac.days.LivingRows
import dev.kinbridge.ui.screens.almanac.days.Phrases
import dev.kinbridge.ui.screens.almanac.days.PickHour
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.delay

private val cities = linkedMapOf(
    "America/Vancouver" to "温哥华", "Asia/Shanghai" to "上海", "Asia/Singapore" to "新加坡", "Asia/Hong_Kong" to "香港", "Asia/Taipei" to "台北", "Asia/Tokyo" to "东京",
    "Europe/London" to "伦敦", "Europe/Berlin" to "柏林", "America/New_York" to "纽约", "America/Los_Angeles" to "洛杉矶", "Australia/Sydney" to "悉尼",
)

/** 温哥华, or 北美山区时间 for a place nobody gave a name to. */
private fun cityOf(zone: ZoneId): String = cities[zone.id] ?: zone.getDisplayName(TextStyle.FULL, Locale.CHINA).takeIf { it != zone.id } ?: "别处"

/** 她怎么找人: when she may speak first and how often, for everybody; and what she sent lately. */
@Composable
internal fun Manners(rules: ContactRules?, deliveries: List<Delivery>, now: Long, vm: KinViewModel, error: String?) {
    Words("主动联系设置", Modifier.padding(bottom = 8.dp).semantics { heading() }, type.title2.copy(fontSize = 24.sp, lineHeight = 31.sp))
    if (rules == null) return Unread(error, { vm.selectAlmanacTab(AlmanacTab.PEOPLE) }, Modifier.padding(vertical = 14.dp))
    Rules(rules) { vm.people.setRules(it) }
    Sent(deliveries, now) { delivery, act -> vm.people.deliver(delivery, act) }
}

private enum class Side { FROM, TO }

@Composable
private fun Rules(rules: ContactRules, onChange: (RulesChange) -> Unit) {
    val menus = LocalMenus.current
    var asks by remember { mutableStateOf<Side?>(null) }
    val from = rules.quietFrom ?: 23f
    val to = rules.quietTo ?: 8f
    RuleLine("允许主动联系") { LivingGlassSwitch(rules.on, { onChange(RulesChange(on = it)) }, contentDescription = "允许主动联系") }
    Hair()
    RuleLine("免打扰时段", if (from == to) "全天可联系" else "免打扰期间延后提醒") {
        Choice(Words.sayHour(from), "开始时间") { asks = Side.FROM }
        Words("到", color = glassColors.ink2)
        Choice(Words.sayHour(to), "结束时间") { asks = Side.TO }
    }
    Hair()
    RuleLine("每人每日上限") { Turning(rules.perDay ?: 0, 0..24, 1, { "$it 次" }) { onChange(RulesChange(perDay = it)) } }
    Hair()
    RuleLine("最小间隔") { Turning(rules.gapMinutes ?: 0, 0..1440, 15, ::gapWords) { onChange(RulesChange(gapMinutes = it)) } }
    Hair()
    RuleLine("收到回复后再联系") { LivingGlassSwitch(rules.waitsForReply, { onChange(RulesChange(waitsForReply = it)) }, contentDescription = "收到回复后再联系") }
    val clock = rules.clock
    if (clock != null) {
        Hair()
        RuleLine("时区") {
            Choice(cityOf(clock), "时区") {
                val zones = (listOf(clock, ZoneId.systemDefault()) + cities.keys.map(ZoneId::of)).distinct()
                menus.open("时区", zones.map { zone -> MenuItem(cityOf(zone), isChosen = zone == clock) { onChange(RulesChange(clock = zone)) } })
            }
        }
    }
    asks?.let { side ->
        val now = LocalTime.of((if (side == Side.FROM) from else to).toInt() % 24, 0)
        PickHour(if (side == Side.FROM) "开始时间" else "结束时间", now, { asks = null }, wholeHours = true) { at ->
            val hour = (at ?: return@PickHour).hour.toFloat()
            onChange(if (side == Side.FROM) RulesChange(quietFrom = hour) else RulesChange(quietTo = hour))
        }
    }
}

private fun gapWords(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return if (minutes == 0) "无间隔" else listOfNotNull("$hours 小时".takeIf { hours > 0 }, "$rest 分钟".takeIf { rest > 0 }).joinToString(" ")
}

@Composable
private fun RuleLine(name: String, hint: String? = null, answer: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Words(name)
            if (hint != null) Words(hint, Modifier.padding(top = 1.dp), type.small, glassColors.ink3)
        }
        Row(verticalAlignment = Alignment.CenterVertically) { answer() }
    }
}

/** A number that is turned several times in a row is only told once the finger rests. */
@Composable
private fun Turning(value: Int, range: IntRange, step: Int, label: (Int) -> String, onRest: (Int) -> Unit) {
    var turned by remember { mutableStateOf<Int?>(null) }
    val tell by rememberUpdatedState(onRest)
    LaunchedEffect(turned) {
        val to = turned ?: return@LaunchedEffect
        delay(700)
        tell(to)
        turned = null
    }
    DisposableEffect(Unit) { onDispose { turned?.let { tell(it) } } }
    LivingGlassStepper(turned ?: value, { turned = it }, range = range, step = step, label = label)
}

/** What went out, the newest first. Her answers are many and mostly arrive; they stay out until one wants to see them. */
@Composable
private fun Sent(deliveries: List<Delivery>, now: Long, onAct: (Delivery, DeliveryAct) -> Unit) {
    if (deliveries.isEmpty()) return
    var seesAnswers by remember { mutableStateOf(false) }
    val shown = remember(deliveries, seesAnswers) { deliveries.filter { seesAnswers || it.kind != DeliveryKind.REPLY }.sortedByDescending { it.at ?: 0 } }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Words("最近发送", Modifier.weight(1f).semantics { heading() }, type.label.copy(fontWeight = FontWeight.SemiBold), glassColors.ink2)
        if (deliveries.any { it.kind == DeliveryKind.REPLY }) {
            Words("包含回复", style = type.small, color = glassColors.ink2, lines = 1)
            LivingGlassSwitch(seesAnswers, { seesAnswers = it }, contentDescription = "包含回复")
        }
    }
    Hair(Modifier.padding(top = 4.dp))
    LivingRows(shown, { it.ref }) { delivery -> SentLine(delivery, now) { onAct(delivery, it) } }
}

@Composable
private fun SentLine(delivery: Delivery, now: Long, onAct: (DeliveryAct) -> Unit) {
    val lines = { delivery.acts.map { MenuItem(it.word) { onAct(it) } } }
    val isOpen = delivery.acts.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().then(if (isOpen) Modifier.holdsMenu("这句话", lines) else Modifier).heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            delivery.text?.let { Words(it, style = type.voiceM.copy(lineHeight = 23.sp)) }
            Phrases(
                Words.beside("给", delivery.to, "，") + deliveryLine(delivery, now), Modifier.padding(top = 1.dp), type.small,
                if (delivery.state == DeliveryState.UNSURE || delivery.state == DeliveryState.REVIEW || delivery.state == DeliveryState.FAILED) glassColors.warn else glassColors.ink3,
            )
        }
        if (isOpen) More("这句话", items = lines)
    }
}
