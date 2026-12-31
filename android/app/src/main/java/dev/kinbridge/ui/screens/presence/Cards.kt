package dev.kinbridge.ui.screens.presence

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Unfold

private val Card.pane: Pane get() = when (this) {
    Card.NEXT -> Pane.NEXT
    Card.MIND -> Pane.MIND
    Card.MOOD -> Pane.MOOD
    Card.YOU -> Pane.YOU
}

/** The four instruments. One that only looks in comes here first; one that lies here grows into its pane. */
@Composable
internal fun Cards(page: Page, height: Dp, panes: Panes, deeds: PageDeeds) {
    val row = rememberCardRow(Card.entries.size)
    CardRow(row, remember { Card.entries.map { it.title } }, height) {
        Card.entries.forEachIndexed { i, card ->
            Instrument(
                card, { row.seen(i) }, panes.placeOf(card.pane), onOpen = { if (row.seen(i) < 0.8f) row.go(i) else panes.open(card.pane) },
                menu = { card.menu(page, panes, deeds) },
            ) {
                when (card) {
                    Card.NEXT -> NextCard(page.ahead.next, page.areDaysRead, page.now, page.zone, height)
                    Card.MIND -> MindCard(page.her.thought?.text, page.since, page.isRead) { deeds.talk(page.asksForMore()) }
                    Card.MOOD -> MoodCard(page.her.moodSentence, page.strongest, page.isRead)
                    Card.YOU -> YouCard(page.her.you, height)
                }
            }
        }
    }
}

private fun Card.menu(page: Page, panes: Panes, deeds: PageDeeds): List<MenuItem> = when (this) {
    Card.NEXT -> listOfNotNull(
        MenuItem("查看更多", GlassIcons.Almanac) { panes.open(Pane.NEXT) },
        page.ahead.next?.let { MenuItem("和她聊聊", GlassIcons.Presence) { deeds.ahead.talkOf(it.title) } },
        page.ahead.next?.takeIf { it.canBeDone }?.let { MenuItem("标为已完成", GlassIcons.Check) { deeds.finish(it) } },
        MenuItem("查看天气", GlassIcons.Cloud, opensGroup = true) { panes.open(Pane.SKY, panes.placeOf(Pane.NEXT)) },
        MenuItem("打开日历册", GlassIcons.Almanac) { deeds.openDays(AlmanacTab.DAYS, null) },
    )
    Card.MIND -> listOf(MenuItem("阅读全文", GlassIcons.File) { panes.open(Pane.MIND) }, MenuItem("和她聊聊", GlassIcons.Presence) { deeds.talk(page.asksForMore()) })
    Card.MOOD -> moodMenu(panes, panes.placeOf(Pane.MOOD), deeds)
    Card.YOU -> {
        val you = page.her.you
        val isAway = you?.resting == true
        listOfNotNull(
            MenuItem("查看依据", GlassIcons.Heart) { panes.open(Pane.YOU) },
            if (you == null || isAway) null else MenuItem("修正", GlassIcons.Pencil) { panes.open(Pane.YOU, isCorrecting = true) },
            if (you == null) null else MenuItem(if (isAway) "恢复状态推测" else "今天暂停状态推测", GlassIcons.Mist, opensGroup = true) { deeds.notToday(!isAway) },
        )
    }
}

/** Her mood is told in two places, and both can be asked. */
internal fun moodMenu(panes: Panes, from: Unfold, deeds: PageDeeds): List<MenuItem> =
    listOf(MenuItem("查看依据", GlassIcons.Heart) { panes.open(Pane.MOOD, from) }, MenuItem("问问 Kin", GlassIcons.Presence) { deeds.talk("你今天心情怎么样，说给我听听。") })
