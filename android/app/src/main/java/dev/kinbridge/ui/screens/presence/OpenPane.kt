package dev.kinbridge.ui.screens.presence

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.screens.Sheet

/** The pane that is open, if one is. */
@Composable
internal fun OpenPane(page: Page, panes: Panes, held: Held, astronomy: AstronomySnapshot, deeds: PageDeeds, you: YouDeeds) {
    val shown = panes.opened ?: return
    val from = shown.from
    when (shown.pane) {
        Pane.NEXT -> {
            val next = page.ahead.next
            val more = { next?.let(deeds.ahead::menuOf).orEmpty() + MenuItem("查看天气", GlassIcons.Cloud, opensGroup = true) { panes.open(Pane.SKY, from) } }
            Sheet(next?.titleOn(page.today) ?: "接下来没有安排", panes::close, menu = more, from = from) { NextPane(page, deeds.ahead) }
        }
        Pane.MIND -> {
            LaunchedEffect(shown) { deeds.readHealth() }
            Sheet(Card.MIND.title, panes::close, from = from) { MindPane(page.her, page.health, page.since, page.now, { deeds.talk(page.asksForMore()) }, { deeds.openHouse(HousePage.HEALTH) }) }
        }
        Pane.MOOD -> {
            val isHerWords = from === panes.herWords
            Sheet(page.her.moodTitle(isHerWords), panes::close, from = from) {
                MoodPane(page.her, page.moods, page.days.stories[page.today], hourOf(page.now, page.zone), isHerWords)
            }
        }
        Pane.YOU -> Sheet(Card.YOU.title, panes::close, from = from) {
            YouPane(page.her.you, shown.isCorrecting, you, page.now,
                page.her.moodDetailsAt(page.days.stories[page.today], hourOf(page.now, page.zone)))
        }
        Pane.SKY -> Sheet(skyTitle(page.her.sky, page.now, page.zone), panes::close, from = from) {
            SkyPane(page.her.sky, held, LocalPlaceNow.current.scene, astronomy, page.now, page.zone, deeds.release)
        }
    }
}
