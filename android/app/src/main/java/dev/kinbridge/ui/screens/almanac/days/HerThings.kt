package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.DayItem
import dev.kinbridge.ui.OutingNow
import dev.kinbridge.ui.Plan
import dev.kinbridge.ui.PlanStep
import dev.kinbridge.ui.Wish
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import java.time.LocalDate
import java.time.ZoneId

/** Something she has in hand: a plan of hers, or something agreed that has no day yet. */
private data class Hand(val key: String, val name: String, val says: String?, val steps: List<PlanStep>, val next: LocalDate?)

/** 她当前任务: quieter than the day itself, and only there when there is something. */
@Composable
internal fun HerHands(
    plans: List<Plan>, someday: List<DayItem>, outings: List<OutingNow>, now: Long, zone: ZoneId, onTalk: (String) -> Unit, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier,
) {
    val hands = remember(plans, someday, now) {
        plans.map { plan ->
            val next = plan.steps.find { !it.done && it.notBefore != null }?.notBefore
            Hand(plan.ref.raw, plan.title, Words.planSays(plan, now, zone), plan.steps, next?.let { dayOf(it, zone) })
        } + someday.map { Hand(it.ref.raw, it.titleOn(dayOf(now, zone)), Words.itemSays(it, now, zone) ?: it.kind?.word, emptyList(), null) }
    }
    if (hands.isEmpty() && outings.isEmpty()) return
    Column(modifier.fillMaxWidth().panel().padding(start = 18.dp, top = 16.dp, end = 8.dp, bottom = 10.dp)) {
        CardName("她的计划", Modifier.padding(bottom = 4.dp))
        for (outing in outings) Words(Words.outingSays(outing), Modifier.padding(end = 12.dp, top = 4.dp, bottom = 6.dp), type.label, glassColors.ink2)
        LivingRows(hands, { it.key }) { hand ->
            HandLine(hand, Modifier.hairAbove(hands.indexOf(hand) > 0)) {
                listOfNotNull(
                    hand.next?.let { MenuItem("查看当天日程", GlassIcons.Almanac) { onDay(it) } },
                    MenuItem("问问 Kin", GlassIcons.Presence) { onTalk(hand.name) },
                )
            }
        }
    }
}

@Composable
private fun HandLine(hand: Hand, modifier: Modifier, lines: () -> List<MenuItem>) {
    val colors = glassColors
    val isReduced = LocalReducedMotion.current
    val folds = hand.steps.size > 1
    var isOpen by remember(hand.key) { mutableStateOf(false) }
    val turn = animateFloatAsState(if (isOpen) 90f else 0f, movesBy(LivingMotion.Lens), label = "fold")
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .holdsMenu(hand.name, lines)
                .then(if (folds) Modifier.glassClickable(14.dp) { isOpen = !isOpen }.semantics { stateDescription = if (isOpen) "已展开" else "已收起" } else Modifier)
                .heightIn(min = 60.dp)
                .padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (folds) GlassIcon(GlassIcons.ChevronRight, colors.ink3, Modifier.padding(end = 8.dp).size(16.dp).graphicsLayer { rotationZ = turn.value })
            Column(Modifier.weight(1f)) {
                Words(hand.name)
                hand.says?.let { Words(it, Modifier.padding(top = 1.dp), type.small, colors.ink3) }
            }
            More(hand.name, items = lines)
        }
        AnimatedVisibility(
            isOpen, enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
            exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
        ) {
            Column(Modifier.padding(start = 24.dp, end = 14.dp, bottom = 10.dp), Arrangement.spacedBy(9.dp)) { hand.steps.forEach { Step(it) } }
        }
    }
}

@Composable
private fun Step(step: PlanStep) {
    val colors = glassColors
    Row(Modifier.semantics(mergeDescendants = true) { stateDescription = if (step.done) "已完成" else "" }, Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(8.dp, 20.dp), Alignment.Center) {
            Spacer(
                Modifier.size(8.dp).drawBehind {
                    if (step.done) drawCircle(colors.lum, 3.2.dp.toPx()) else drawCircle(colors.lum, 3.2.dp.toPx(), alpha = 0.8f, style = Stroke(1.3.dp.toPx()))
                },
            )
        }
        Words(step.text, style = type.label, color = if (step.done) colors.ink3 else colors.ink2)
    }
}

/** 心愿: what she would like, and one can let go of. */
@Composable
internal fun Wishes(wishes: List<Wish>, onTalk: (String) -> Unit, onLetGo: (Wish) -> Unit, modifier: Modifier = Modifier) {
    if (wishes.isEmpty()) return
    val colors = glassColors
    Column(modifier.fillMaxWidth().panel().padding(start = 18.dp, top = 16.dp, end = 8.dp, bottom = 10.dp)) {
        CardName("心愿", Modifier.padding(bottom = 4.dp))
        LivingRows(wishes, { it.ref }) { wish ->
            val lines = {
                listOf(
                    MenuItem("问问 Kin", GlassIcons.Presence) { onTalk(wish.title) },
                    MenuItem("放下心愿", GlassIcons.Wish, isDanger = true) { onLetGo(wish) },
                )
            }
            Row(
                Modifier.hairAbove(wishes.indexOf(wish) > 0).fillMaxWidth().holdsMenu(wish.title, lines).heightIn(min = 60.dp).padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Words(wish.title)
                    Words.wishSays(wish)?.let { Words(it, Modifier.padding(top = 1.dp), type.small, colors.ink3) }
                }
                More(wish.title, items = lines)
            }
        }
    }
}
