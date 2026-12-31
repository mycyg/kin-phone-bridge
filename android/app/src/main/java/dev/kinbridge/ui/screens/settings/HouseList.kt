package dev.kinbridge.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.art.KinWordmark
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.ImmutableMap

/** What stands at the end of a line of the list, and the little picture beside it. */
internal class Standing(val words: String?, val picture: (@Composable () -> Unit)? = null)

/**
 * The first page of 设置: everything there is, group by group, and how each of it stands now.
 *
 * @param isCompanionOn whether the page of the companion devices is there at all.
 * @param isAwake false while a page lies over the list: nothing in it can have the focus then.
 */
@Composable
internal fun HouseList(
    standings: ImmutableMap<HousePage, Standing>, isCompanionOn: Boolean, isAwake: Boolean, setCompanion: (Boolean) -> Unit, open: (HousePage) -> Unit, find: (Find) -> Unit,
) {
    var asked by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    // What was looked for goes first, then the page.
    BackHandler(isAwake && asked.isNotEmpty()) {
        asked = ""
        focus.clearFocus()
    }
    PageBody(gap = 0.dp) {
        Column(Modifier.fillMaxWidth().focusProperties { canFocus = isAwake }) {
            Words("设置", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 12.dp).arrives(0).semantics { heading() }, type.title1.onLight(), lines = 1)
            SearchField(asked, "搜索设置", { asked = it }, Modifier.arrives(1))
            if (asked.isBlank()) {
                HouseGroup.entries.forEachIndexed { index, group ->
                    Group(group.label, Modifier.arrives(index + 2), isKin = group == HouseGroup.KIN) {
                        group.pages.forEachIndexed { at, page ->
                            if (at > 0) Hair(Modifier.padding(horizontal = 8.dp))
                            HouseDoor(page.label, standings[page]) { open(page) }
                        }
                    }
                }
                Group("其他", Modifier.arrives(6)) { Companion(standings[HousePage.COMPANION], isCompanionOn, setCompanion) { open(HousePage.COMPANION) } }
            } else {
                val asksForSwitch = asksForCompanion(asked)
                Finds(asked, isEmpty = !asksForSwitch) {
                    focus.clearFocus()
                    find(it)
                }
                if (asksForSwitch) Group("其他") { Companion(standings[HousePage.COMPANION], isCompanionOn, setCompanion) { open(HousePage.COMPANION) } }
            }
        }
    }
}

@Composable
private fun Group(name: String, modifier: Modifier = Modifier, isKin: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (isKin) {
            KinWordmark(
                modifier = Modifier.padding(start = 8.dp, top = 24.dp, bottom = 6.dp),
                height = 22.dp, ink = glassColors.ink, isHeading = true, contentDescription = name,
            )
        } else {
            GroupName(name, Modifier.padding(start = 8.dp, top = 24.dp, bottom = 4.dp))
        }
        content()
    }
}

@Composable
private fun HouseDoor(name: String, standing: Standing?, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glassClickable(18.dp, onClick = onOpen).heightIn(min = 53.dp).padding(horizontal = 8.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Words(name, style = type.body.copy(fontSize = 17.sp, lineHeight = 24.sp).onLight(), lines = 2)
        Box(Modifier.weight(1f), Alignment.CenterEnd) {
            standing?.words?.let { Words(it, style = lineNote.withNumerals().copy(textAlign = TextAlign.End).onLight(), color = glassColors.ink2, lines = 2) }
        }
        standing?.picture?.invoke()
        GlassIcon(GlassIcons.ChevronRight, glassColors.ink2, 16.dp)
    }
}

/** It asks for more than the rest does, so it is only there for those who want it. */
@Composable
private fun ColumnScope.Companion(standing: Standing?, isOn: Boolean, onChange: (Boolean) -> Unit, onOpen: () -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        isOn,
        enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
        exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
    ) {
        Column {
            HouseDoor(HousePage.COMPANION.label, standing, onOpen)
            Hair(Modifier.padding(horizontal = 8.dp))
        }
    }
    SwitchLine("陪伴设备", isOn, onChange, Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun Finds(asked: String, isEmpty: Boolean, open: (Find) -> Unit) {
    val found = remember(asked) { findsFor(asked) }
    if (found.isEmpty()) {
        if (isEmpty) Empty("未找到相关设置", Modifier.padding(top = 26.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        found.forEachIndexed { at, find ->
            if (at > 0) Hair(Modifier.padding(horizontal = 8.dp))
            HouseDoor(find.label, Standing(find.page.label)) { open(find) }
        }
    }
}
