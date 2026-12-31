package dev.kinbridge.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Busy
import dev.kinbridge.ui.FileKind
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.art.KinWordmark
import dev.kinbridge.ui.screens.ToolDetail
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.art.TraceLine
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.kinHelper
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.keepLastLine
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** Where the words of a line begin, clear of the face before it. */
private val PastTheFace = 34.dp

/** Between two sentences of the same voice; the list keeps more between two people. */
private val Closer = (-12).dp

/** Somebody said something: Kin in her own letters, the others in plain ones. The words stand on the glass of the room. */
@Composable
internal fun SpokenLine(
    part: Part.Said, left: Float?, onOpen: (WorkFile) -> Unit, menu: () -> List<MenuItem>, modifier: Modifier = Modifier, onHeard: (String) -> Unit = {},
) {
    val event = part.event
    val by = event.by ?: return
    val colors = glassColors
    Row(modifier.fillMaxWidth().then(if (part.goesOn) Modifier.comesCloser(Closer) else Modifier), Arrangement.spacedBy(10.dp)) {
        if (part.goesOn) Spacer(Modifier.width(24.dp)) else FaceOf(by, left = left)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            if (!part.goesOn) Row(Modifier.heightIn(min = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (by.isKin) KinWordmark(height = 18.dp, ink = colors.ink, contentDescription = by.name)
                else Words(by.name, style = type.label, lines = 1)
                event.to?.let { Words(Words.beside("给", it.name), style = type.small, color = colors.ink3, lines = 1) }
                event.at?.let { Words(Words.sayTime(it), style = type.small.withNumerals(), color = colors.ink3, lines = 1) }
            }
            part.to?.let { HeardLine(it) { onHeard(it.part) } }
            event.text?.let { Prose(it, if (by.isKin) type.voiceM else type.body, Modifier.clip(RoundedCornerShape(10.dp)).holdsMenu(Words.beside(by.name, "的这句话"), menu)) }
            part.files.forEach { file -> FileTile(file, { onOpen(file) }, Modifier.padding(top = 7.dp)) }
            if (event.agrees.isNotEmpty()) Nods(event.agrees)
        }
    }
}

/** What it answers, in one line; a touch goes there. */
@Composable
private fun HeardLine(heard: Heard, onPress: () -> Unit) {
    val colors = glassColors
    val line = heard.helper?.let { signOf(it).line } ?: colors.lum
    Row(
        Modifier.glassClickable(8.dp, onClick = onPress).semantics(mergeDescendants = true) { contentDescription = "回复${heard.by}：${heard.text}" }.drawBehind {
            drawRoundRect(line, Offset(0f, 5.dp.toPx()), Size(2.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(1.dp.toPx()))
        }.heightIn(min = 30.dp).padding(start = 12.dp, end = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Words(heard.by, style = type.label, color = colors.ink2, lines = 1)
        Words(heard.text.lineSequence().first(), Modifier.weight(1f, fill = false), type.label.copy(fontWeight = FontWeight.Normal), colors.ink3, 1)
    }
}

/** Whoever thinks so too puts their small face under it. */
@Composable
private fun Nods(who: List<Helper>) {
    Row(
        Modifier.padding(top = 4.dp).semantics(mergeDescendants = true) { contentDescription = Words.beside(Words.inARow(who.map { it.name }), "也这么想") },
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
    ) {
        who.forEach { FaceOf(it, size = 20.dp) }
        Words("也这么想", style = type.small, color = glassColors.ink3, lines = 1)
    }
}

/** Takes [by] away from what the list keeps above it. */
private fun Modifier.comesCloser(by: Dp): Modifier = layout { measurable, constraints ->
    val line = measurable.measure(constraints)
    val shift = by.roundToPx()
    layout(line.width, (line.height + shift).coerceAtLeast(0)) { line.place(0, shift) }
}

/** What you said, at the right. [note] says what became of it while it is on its way. */
@Composable
internal fun OwnLine(text: String, to: Helper?, at: Long?, modifier: Modifier = Modifier, note: String? = null, menu: () -> List<MenuItem> = { emptyList() }) {
    val colors = glassColors
    val shape = RoundedCornerShape(20.dp, 20.dp, 7.dp, 20.dp)
    val glass = remember(colors) { Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.15f), colors.spec.copy(alpha = 0.08f))) }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.End) {
        Column(
            Modifier.fillMaxWidth(0.88f).wrapContentWidth(Alignment.End).clip(shape).background(glass).border(1.dp, colors.spec.copy(alpha = 0.18f), shape)
                .holdsMenu("你的这句话", menu).padding(start = 17.dp, top = 9.dp, end = 17.dp, bottom = 10.dp),
        ) {
            if (to != null && !to.isKin) Words(Words.beside("给", to.name), style = type.small, color = colors.ink2, lines = 1)
            Prose(text, type.voiceM)
        }
        val below = note ?: at?.let { Words.sayTime(it) }
        if (below != null) Words(below, Modifier.padding(end = 6.dp), type.small.withNumerals(), colors.ink3)
    }
}

/** What somebody did on the way: one step is a line, several are folded into one. */
@Composable
internal fun StepsLine(steps: List<RoomEvent>, modifier: Modifier = Modifier) {
    val colors = glassColors
    val only = steps.singleOrNull()
    Box(modifier.fillMaxWidth().padding(start = if (only == null) 8.dp else PastTheFace)) {
        if (only != null) Step(only)
        else {
            val who = steps.mapNotNull { it.by?.name }.distinct().singleOrNull()
            Fold(Words.beside(who ?: "一路", "做了", Words.howMany(steps.size, "步"))) {
                steps.forEach { step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        step.at?.let { Words(Words.sayTime(it), style = type.small.withNumerals(), color = colors.ink3, lines = 1) }
                        Step(step, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(step: RoomEvent, modifier: Modifier = Modifier) {
    val label = (step.stepStatus?.let { Words.toolStepGlyph(it) + "  " } ?: "") + step.text.orEmpty()
    val detail = step.rawDetail
    if (detail == null) Words(label, modifier, type.label, glassColors.ink2)
    else Fold(label, modifier) { ToolDetail(detail) }
}

/** What was decided: one line, never a box. */
@Composable
internal fun DecisionLine(ok: Boolean?, says: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val colors = glassColors
    Row(modifier.fillMaxWidth().heightIn(min = 34.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).glassKey(colors, 12.dp), Alignment.Center) {
            GlassIcon(if (ok == true) GlassIcons.Check else if (ok == false) GlassIcons.Close else GlassIcons.Pause, if (ok == false) colors.danger else colors.ink, 13.dp)
        }
        Words(says, Modifier.weight(1f), type.label, colors.ink2)
        if (action != null) LivingGlassButton(action, onAction, style = GlassButtonStyle.BARE)
    }
}

/** Who is at it right now: one line that changes in place. */
@Composable
internal fun WorkingLine(busy: Busy, left: Float?, menu: () -> List<MenuItem>, modifier: Modifier = Modifier) {
    val colors = glassColors
    val name = busy.helper.name
    val says = remember(busy.says) {
        val told = keepLastLine(busy.says)
        buildAnnotatedString {
            if (told.startsWith(name)) {
                withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.Medium)) { append(name) }
                append(told.substring(name.length))
            } else append(told)
        }
    }
    Row(modifier.fillMaxWidth().holdsMenu(Words.beside(name, "当前任务"), menu), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        FaceOf(busy.helper, left = left, isBusy = true)
        Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(says, Modifier.weight(1f, fill = false), colors.ink2, style = type.body)
            Hops(if (busy.helper.isKin) colors.lum else signOf(busy.helper).light)
        }
        if (busy.run != null) More(Words.beside(name, "当前任务"), items = menu)
    }
}

/** Three drops that hop one after the other: somebody is at it. */
@Composable
private fun Hops(colour: Color) {
    val time = rememberArtTime(framesPerSecond = 30, pace = if (LocalReducedMotion.current) 0f else 1f)
    Spacer(
        Modifier.size(22.dp, 14.dp).keepsTime(time).drawBehind {
            inDp { _, height ->
                repeat(3) { drop ->
                    // Each rises in the first part of the round and then waits for the others.
                    val at = ((time.seconds - drop * 0.15f) / 1.25f).let { it - floor(it) }
                    val up = if (at < 0.5f) sin(at * 2f * PI.toFloat()) else 0f
                    drawCircle(colour, 2f, Offset(3f + drop * 8f, height / 2f + 1.5f - 4f * up), 0.5f + 0.5f * up)
                }
            }
        },
    )
}

/** What came of it, once it is over. */
@Composable
internal fun OutcomeLine(text: String?, files: List<WorkFile>, onOpen: (WorkFile) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        FaceOf(kinHelper)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Box(Modifier.heightIn(min = 24.dp), Alignment.CenterStart) {
                KinWordmark(height = 18.dp, ink = glassColors.ink, contentDescription = kinHelper.name)
            }
            if (text != null) Prose(text, type.voiceM)
            files.forEach { file -> FileTile(file, { onOpen(file) }, Modifier.padding(top = 7.dp)) }
        }
    }
}

/** 已整理 1,210 张，共 3,310 张: the count is large within its sentence. */
@Composable
internal fun CountedLine(count: Count, share: Float?, modifier: Modifier = Modifier) {
    val rest = Words.beside("${count.unit}，共 ${count.all}", count.unit)
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${count.did} ${count.done} $rest" }, Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (count.did.isNotEmpty()) Words(count.did, Modifier.alignByBaseline(), type.body, glassColors.ink2, 1)
            Words(count.done, Modifier.alignByBaseline(), type.numeralL.copy(fontSize = 40.sp, lineHeight = 44.sp), lines = 1)
            Words(rest, Modifier.alignByBaseline(), type.body, glassColors.ink2)
        }
        if (share != null) TraceLine(share)
    }
}

@Composable
internal fun DayLine(says: String, modifier: Modifier = Modifier) =
    Words(says, modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).semantics { heading() }, type.small, glassColors.ink3, 1)

/** A file as a piece of glass: what kind of thing it is, in words, and its name in small. */
@Composable
internal fun FileTile(file: WorkFile, onOpen: () -> Unit, modifier: Modifier = Modifier, menu: (() -> List<MenuItem>)? = null) {
    val colors = glassColors
    Row(
        modifier.fillMaxWidth().glassKey(colors, 18.dp).then(if (menu == null) Modifier else Modifier.holdsMenu(file.kind.word, menu)).glassClickable(18.dp, onClick = onOpen)
            .heightIn(min = 62.dp).padding(start = 10.dp, top = 9.dp, end = 14.dp, bottom = 9.dp),
        Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
    ) { FileWords(file) }
}

/** The same without glass of its own, for a list on a pane. */
@Composable
internal fun FileRow(file: WorkFile, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().glassClickable(16.dp, onClick = onOpen).heightIn(min = 62.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
    ) { FileWords(file) }
}

@Composable
private fun RowScope.FileWords(file: WorkFile) {
    val colors = glassColors
    Box(Modifier.size(42.dp).glassWell(colors, 12.dp), Alignment.Center) { GlassIcon(file.kind.sign, colors.ink2, 18.dp) }
    Column(Modifier.weight(1f)) {
        Words(file.kind.word, style = type.title3.copy(fontSize = 17.5.sp, lineHeight = 23.sp), lines = 1)
        Words(file.name, style = type.small, color = colors.ink3, lines = 1)
    }
    GlassIcon(GlassIcons.ChevronRight, colors.ink3, 15.dp)
}

internal val FileKind.sign: ImageVector
    get() = when (this) {
        FileKind.PATCH, FileKind.CODE -> GlassIcons.Branch
        FileKind.DOCUMENT -> GlassIcons.Diary
        FileKind.SHEET, FileKind.DATA -> GlassIcons.Menu
        FileKind.PICTURE -> GlassIcons.Photo
        FileKind.PAGE -> GlassIcons.Outside
        FileKind.SLIDES -> GlassIcons.Apart
        FileKind.SOUND -> GlassIcons.Phones
        FileKind.VIDEO -> GlassIcons.Play
        FileKind.ARCHIVE -> GlassIcons.Away
        FileKind.LOG -> GlassIcons.Earlier
        FileKind.OTHER -> GlassIcons.File
    }
