package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.ElsewhereTurn
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Paper
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.papers
import dev.kinbridge.ui.word

/** A menu of more than this is no longer read, only searched. */
private const val Most = 7
private const val Line = 26

/** What stands on a page, in so many words that one knows it again. */
private val Paper.name get() = (title ?: text)?.let { clip(it, Line) }

private val PageKind.isRead get() = this != PageKind.STICKER && this != PageKind.TRAIT

/** 带上点什么: a page, a task, a sentence said somewhere else. What there is nothing of is not offered. */
internal fun linesToBring(state: KinUiState, bring: (Along) -> Unit, onFind: (() -> Unit)?): List<MenuItem> {
    val pages = state.shelf.papers().filter { it.kind.isRead && it.name != null }.take(Most)
    val tasks = state.work.tasks.filterNot { it.away || it.confidential || it.takenBack }.sortedBy { it.group.ordinal }.take(Most)
    val said = state.memory.elsewhere.filter { it.arrived }.take(Most)
    return listOfNotNull(
        MenuItem("日历册里的一页", GlassIcons.Almanac, within = pages.map { page ->
            val name = page.name.orEmpty()
            MenuItem(name, detail = page.kind.word) { bring(aPage(name)) }
        }).takeIf { pages.isNotEmpty() },
        MenuItem("工作室里的一件事", GlassIcons.Studio, within = tasks.map { task ->
            MenuItem(task.title) { bring(aTask(task.title)) }
        }).takeIf { tasks.isNotEmpty() },
        MenuItem("别处说过的一句", GlassIcons.Chats, within = linesFromElsewhere(said, bring)).takeIf { said.isNotEmpty() },
        onFind?.let { find -> MenuItem("找任何东西", GlassIcons.Search, opensGroup = true, keepsOpen = true, act = find) },
    )
}

/** What was said in other places; one of them can be brought in here. */
internal fun linesFromElsewhere(said: List<ElsewhereTurn>, bring: (Along) -> Unit): List<MenuItem> = said.filter { it.arrived }.take(Most).map { turn ->
    MenuItem(clip(turn.text, Line), detail = listOfNotNull(turn.app, Words.speaker(turn)).joinToString("，")) { bring(aSentence(turn)) }
}

/** 这段对话: what can be done with all of it. */
internal fun linesOfTheTalk(state: KinUiState, whisper: () -> Unit, bring: (Along) -> Unit, resize: (DialogueDetent) -> Unit): List<MenuItem> {
    val talk = state.dialogue
    val said = state.memory.elsewhere.filter { it.arrived }
    val isWhole = talk.detent == DialogueDetent.FULL
    return listOfNotNull(
        MenuItem("悄悄话", GlassIcons.Mist, detail = "说完就散", act = whisper).takeIf { !talk.shutterActive },
        MenuItem("别处说过的", GlassIcons.Chats, within = linesFromElsewhere(said, bring)).takeIf { said.isNotEmpty() && !talk.shutterActive },
        if (isWhole) MenuItem("缩小", GlassIcons.ChevronDown) { resize(DialogueDetent.HALF) }
        else MenuItem("放大", GlassIcons.ChevronUp) { resize(DialogueDetent.FULL) },
    )
}
