package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Calling
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PeopleState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.GroupChange
import dev.kinbridge.ui.actions.PersonChange
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.days.OneLine
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.delay

private const val MostNames = 8
private const val LongestName = 16
private const val NameField = "name"
private const val NamesField = "names"
private const val RemarkField = "remark"

/** What was typed and not yet written down, by field. A field that says again what is known is forgotten. */
@Stable
internal class Changes {
    private val typed = mutableStateMapOf<String, String>()
    /** The field one wrote in last. */
    var latest by mutableStateOf<String?>(null)
        private set
    /** In front of whom a name is being thought of, though there is none yet. */
    val before = mutableStateListOf<Ref>()
    val isEmpty get() = typed.isEmpty()
    /** Something the host has to be told. */
    val goesOut get() = typed.keys.any { it != RemarkField }

    operator fun get(field: String): String? = typed[field]
    fun set(field: String, value: String, known: String) {
        latest = field
        if (value == known) typed.remove(field) else typed[field] = value
    }
    fun forget(field: String) { typed.remove(field) }
    fun forget() {
        typed.clear()
        before.clear()
        latest = null
    }
}

internal fun PeopleRoom.changesOf(one: Someone): Changes = begun("details ${one.ref.raw}") { Changes() }

private fun namesFrom(text: String) = text.split(Regex("[、,，\\s]+")).filter(String::isNotEmpty).distinct()

/** 资料: what somebody is called and where they are. Nothing is written down before one says so. */
@Composable
internal fun Details(one: Someone, people: PeopleState, room: PeopleRoom, vm: KinViewModel) {
    val changes = room.changesOf(one)
    val remark = rememberRemark(one.ref)
    val person = (one as? Someone.One)?.person
    val names = person?.nicknames.orEmpty().joinToString("、")
    val calls = person?.calls.orEmpty()
    val manyNames = namesFrom(changes[NamesField] ?: names)
    val areNamesFine = manyNames.size <= MostNames && manyNames.none { it.codePointCount(0, it.length) > LongestName }
    val isNamed = (changes[NameField] ?: one.name).isNotBlank()

    fun keep() {
        if (!isNamed || !areNamesFine) return
        changes[RemarkField]?.let(remark::keep)
        changes.forget(RemarkField)
        if (!changes.goesOut) return changes.forget()
        val name = changes[NameField]?.trim()
        val accounts = Apps.mapNotNull { (key, _) -> changes[key]?.let { key to it } }.toMap().ifEmpty { null }
        val forget = { changes.forget() }
        if (person == null) vm.people.changeGroup((one as Someone.Several).group, GroupChange(name, chats = accounts), forget)
        else vm.people.changePerson(person, PersonChange(name, changes[NamesField]?.let(::namesFrom), callsWith(calls, changes, people), accounts = accounts), forget)
    }

    val isReady = isNamed && areNamesFine
    Column(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(12.dp)) {
        val called = if (one.isGroup) "群聊名称" else "名称"
        Detail(NameField, called, one.name, called, changes, isReady, ::keep)
        if (person != null) Detail(NamesField, "别名", names, "用顿号隔开", changes, isReady, ::keep, trouble = if (areNamesFine) null else "最多八个，每个十六个字")
        for ((key, app) in Apps) {
            Detail(key, app, one.accounts.find { it.app == app }?.ref?.raw.orEmpty(), if (one.isGroup) "群聊编号" else "账号", changes, isReady, ::keep)
        }
        if (person != null) Before(one, people, calls, changes, isReady, ::keep)
        Detail(RemarkField, "备注", remark.text, "只在这台手机上", changes, isReady, ::keep, lines = 4)
    }
}

/** All that she calls them, with what was changed. Null when nothing was. */
private fun callsWith(known: List<Calling>, changes: Changes, people: PeopleState): List<Calling>? {
    val everybody = people.people.map { it.ref } + people.groups.map { it.ref }
    if (everybody.none { changes[it.raw] != null }) return null
    return (known.map { it.who } + everybody).distinct().mapNotNull { who ->
        (changes[who.raw] ?: known.find { it.who == who }?.name)?.trim()?.takeIf { it.isNotEmpty() }?.let { Calling(who, it) }
    }
}

/** What she calls them in front of somebody else. Only those for whom it is another name stand here. */
@Composable
private fun Before(one: Someone, people: PeopleState, calls: List<Calling>, changes: Changes, isReady: Boolean, onKeep: () -> Unit) {
    val menus = LocalMenus.current
    val others = remember(people.people, people.groups, one.ref) {
        (people.people.map { Someone.One(it) } + people.groups.map { Someone.Several(it) }).filter { it.ref != one.ref }
    }
    val (shown, rest) = others.partition { other -> calls.any { it.who == other.ref } || other.ref in changes.before }
    for (other in shown) key(other.ref) {
        Detail(other.ref.raw, Words.beside("在", other.who, "面前叫"), calls.find { it.who == other.ref }?.name.orEmpty(), one.name, changes, isReady, onKeep)
    }
    if (rest.isEmpty()) return
    val lines = { rest.map { other -> MenuItem(other.who) { changes.before.add(other.ref) } } }
    LivingGlassButton("在别人面前换个叫法", { menus.open("在谁面前", lines()) }, style = GlassButtonStyle.BARE, icon = GlassIcons.Plus)
}

/** One thing that can be written anew, and right under it what becomes of that. */
@Composable
private fun Detail(
    field: String, name: String, known: String, hint: String, changes: Changes, isReady: Boolean, onKeep: () -> Unit, trouble: String? = null, lines: Int = 1,
) {
    Column {
        Words(name, Modifier.padding(bottom = 6.dp), type.label, glassColors.ink2)
        OneLine(changes[field] ?: known, hint, { changes.set(field, it, known) }, onKeep, most = if (lines > 1) 600 else 120, lines = lines, about = name)
        if (trouble != null) Words(trouble, Modifier.padding(top = 6.dp), type.small, glassColors.warn)
        KeepBar(isThere = !changes.isEmpty && changes.latest == field, isReady, changes::forget, onKeep)
    }
}

/** Something was changed and is not written down yet. It comes into sight above the keyboard. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeepBar(isThere: Boolean, isReady: Boolean, onNever: () -> Unit, onKeep: () -> Unit) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(isThere) {
        if (!isThere) return@LaunchedEffect
        delay(280)
        view.bringIntoView()
    }
    AnimatedVisibility(
        isThere, Modifier.bringIntoViewRequester(view), enter = expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(200, 60)),
        exit = fadeOut(tween(LivingMotion.LeaveMs)) + shrinkVertically(tween(210)),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(6.dp, Alignment.End), Alignment.CenterVertically) {
            Words("尚未记录", Modifier.weight(1f), type.small, glassColors.ink3)
            LivingGlassButton("取消", onNever, style = GlassButtonStyle.BARE)
            LivingGlassButton("保存", onKeep, enabled = isReady)
        }
    }
}
