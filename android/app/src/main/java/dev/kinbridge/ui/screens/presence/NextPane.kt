package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.DayKind
import dev.kinbridge.ui.Plan
import dev.kinbridge.ui.Wish
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.Worry
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.screens.Hint

import java.time.ZoneId

/** What can be done with something that is ahead. */
@Stable
internal class AheadDeeds(
    val talk: (String) -> Unit, val finish: (DayItem) -> Unit, val letGo: (Wish) -> Unit, val openDay: (DayItem?) -> Unit, val openTask: (WorkTask) -> Unit,
)

internal fun AheadDeeds.talkOf(what: String) = talk("想和你聊聊「$what」。")

/** More than this is a calendar, and that has its own page. */
private const val Many = 6

internal val DayItem.canBeDone get() = kind == DayKind.DAILY && handles.daily != null
private val DayItem.key get() = "${ref.raw}@$start"

internal fun AheadDeeds.menuOf(item: DayItem): List<MenuItem> = listOfNotNull(
    if (item.canBeDone) MenuItem("标为已完成", GlassIcons.Check) { finish(item) } else null,
    MenuItem("和她聊聊", GlassIcons.Presence) { talkOf(item.title) },
    MenuItem("查看当天日程", GlassIcons.Almanac, opensGroup = true) { openDay(item) },
)

/** Everything ahead, from the next hour to what she only wishes for, on one line of time. The next thing itself is the title of the pane. */
@Composable
internal fun NextPane(page: Page, deeds: AheadDeeds) {
    val now = page.now
    val zone = page.zone
    val today = page.today
    val ahead = page.ahead
    val days = page.days
    val next = ahead.next
    if (next != null) {
        Hint(next.wholeStory(now, zone))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LivingGlassButton("和她聊聊这个", { deeds.talkOf(next.title) }, style = GlassButtonStyle.SOLID)
            if (next.canBeDone) LivingGlassButton("标为已完成", { deeds.finish(next) }, icon = GlassIcons.Check)
        }
    }
    val row: @Composable (DayItem, Boolean) -> Unit = { item, isLast ->
        val start = item.start
        val isToday = start != null && dayOf(start, zone) <= today
        val clock = start?.takeUnless { item.allDay }?.let { Words.sayTime(it, zone) }
        val day = start?.let { Words.sayDay(maxOf(dayOf(it, zone), today), today) }
        TimeRow(
            RowWords(item.titleOn(today), Words.itemSays(item, now, zone), if (isToday) clock ?: day else day, clock.takeUnless { isToday }),
            isLast, menu = { deeds.menuOf(item) }, onTick = if (item.canBeDone) ({ deeds.finish(item) }) else null,
        )
    }
    val isTodayLeft = next?.start?.let { dayOf(it, zone) == today } == true
    Part(if (isTodayLeft) "今天还有" else "今天", ahead.today, { it.key }, row)
    Part("之后", ahead.later.take(Many), { it.key }, row)
    Part("心愿", days.wishes, { it.ref }) { wish, isLast -> WishRow(wish, isLast, deeds) }
    Part("挂心的事", days.worries, { it.ref }) { worry, isLast -> WorryRow(worry, isLast, deeds) }
    Part("她的打算", days.plans.filterNot { it.resting }, { it.ref }) { plan, isLast -> PlanRow(plan, isLast, now, zone) }
    Part("工作室", page.tasks, { it.ref }) { task, isLast ->
        TimeRow(RowWords(task.title, task.line, waits = task.needsYou), isLast, onOpen = { deeds.openTask(task) })
    }
    LivingGlassButton("打开日历册", { deeds.openDay(null) }, Modifier.padding(top = 4.dp), GlassButtonStyle.BARE)
}

@Composable
private fun WishRow(wish: Wish, isLast: Boolean, deeds: AheadDeeds) = TimeRow(
    RowWords(wish.title, Words.wishSays(wish)), isLast,
    menu = {
        listOf(MenuItem("和她聊聊", GlassIcons.Presence) { deeds.talkOf(wish.title) }, MenuItem("先放下", GlassIcons.Away, opensGroup = true) { deeds.letGo(wish) })
    },
)

@Composable
private fun WorryRow(worry: Worry, isLast: Boolean, deeds: AheadDeeds) =
    TimeRow(RowWords(worry.text ?: worry.title), isLast, menu = { listOf(MenuItem("和她聊聊", GlassIcons.Presence) { deeds.talkOf(worry.title) }) })

@Composable
private fun PlanRow(plan: Plan, isLast: Boolean, now: Long, zone: ZoneId) = TimeRow(RowWords(plan.title, Words.planSays(plan, now, zone)), isLast)
