package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Letter
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Where the year of light is reckoned for. */
@Composable
private fun latitude(vm: KinViewModel): Double = remember(vm) { vm.state.value.now.sky?.lat ?: 35.0 }

/** A letter one may not open yet, or one that lies open. In between, its wax breaks and the flap stands up. */
@Composable
internal fun LetterPage(letter: Letter, now: Long, vm: KinViewModel) {
    val isSealed = letter.sealedUntil != null
    var isShut by remember(letter.ref) { mutableStateOf(isSealed) }
    var isAsking by remember(letter.ref) { mutableStateOf(false) }
    var isLost by remember(letter.ref) { mutableStateOf(false) }
    val broken = remember(letter.ref) { Animatable(if (isSealed) 0f else 1f) }
    val isReduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(letter)
    fun read() {
        if (isAsking) return
        isAsking = true
        isLost = false
        scope.launch {
            vm.shelf.open(letter.ref).join()
            // What it says stands in the state a moment later.
            isLost = withTimeoutOrNull(600) { snapshotFlow { current.text }.first { it != null } } == null
            isAsking = false
        }
    }
    LaunchedEffect(letter.ref) { if (!isSealed && letter.text == null) read() }
    LaunchedEffect(letter.text) {
        if (letter.text == null || !isShut) return@LaunchedEffect
        if (!isReduced) broken.animateTo(1f, tween(620))
        isShut = false
    }
    val latitude = latitude(vm)
    // The page itself takes the new height; here one goes and the other comes.
    AnimatedContent(
        isShut, label = "letter",
        transitionSpec = { fadeIn(tween(260, 90)) togetherWith fadeOut(tween(130)) using SizeTransform(clip = false) { _, _ -> snap() } },
    ) { shut ->
        Column(Modifier.fillMaxWidth()) {
            if (shut) SealedLetter(letter, now, latitude, { broken.value }, isAsking, ::read) else OpenLetter(letter, now, isLost, ::read)
        }
    }
}

@Composable
private fun OpenLetter(letter: Letter, now: Long, isLost: Boolean, read: () -> Unit) {
    PageTitle(leafOf(letter).title(now))
    when {
        letter.text != null -> WrittenOnLines(letter.text, Modifier.padding(horizontal = PaneSide))
        isLost -> Again(read)
        else -> Waiting(Modifier.padding(horizontal = PaneSide), 4)
    }
}

private fun leafOf(letter: Letter) = Leaf.Posted(letter)

@Composable
private fun ColumnScope.SealedLetter(letter: Letter, now: Long, latitude: Double, broken: () -> Float, isAsking: Boolean, open: () -> Unit) {
    val until = letter.sealedUntil?.takeIf { it != Long.MAX_VALUE }
    val isDue = until != null && until <= now
    val today = dayOf(now)
    val title = leafOf(letter).title(now)
    val squeeze = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var tooSoon by remember(letter.ref) { mutableStateOf<String?>(null) }
    fun press() {
        if (isDue) return open()
        tooSoon = if (until == null) "还拆不开" else "要到${Words.sayDate(dayOf(until))}才拆得开"
        scope.launch { squeeze.animateTo(0.9f, tween(110)); squeeze.animateTo(1f, LivingMotion.Release) }
    }
    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).width(268.dp).height(176.dp).envelope(18.dp)) {
        Flap(Modifier.fillMaxWidth().height(98.dp), broken)
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = 66.dp)
                .graphicsLayer { scaleX = squeeze.value; scaleY = squeeze.value; translationY = 40.dp.toPx() * broken(); alpha = 1f - broken() }
                .glassClickable(32.dp, onClick = ::press).semantics { role = Role.Button; contentDescription = if (isDue) "拆开" else "火漆" },
        ) { Wax(sealOf(letter.isDiary), size = 64.dp) }
    }
    PageTitle(title, Modifier.fillMaxWidth().padding(top = 18.dp), TextAlign.Center)
    // The wax has just broken: nothing is left to wait for.
    if (letter.sealedUntil == null) return
    // That it is sealed one sees; only what somebody wrote on it is worth a line.
    val written = letter.hint?.takeUnless { "已封存" in it }
    val hint = tooSoon ?: written ?: "到那天才拆得开，谁都不能提前。"
    if (!isDue) Words(
        hint, Modifier.fillMaxWidth().padding(PaneSide, 0.dp).semantics { liveRegion = LiveRegionMode.Polite },
        type.body.withNumerals().copy(textAlign = TextAlign.Center), glassColors.ink2,
    )
    if (isDue) LivingGlassButton("拆开", open, Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp), GlassButtonStyle.SOLID, enabled = !isAsking)
    else if (until != null) YearOfLight(today, latitude, ChronoUnit.DAYS.between(today, dayOf(until)).toInt().coerceIn(1, YearAhead), Modifier.padding(PaneSide, 22.dp, PaneSide, 0.dp))
}

/** A letter that was begun and not sealed waits here, and nowhere else. */
internal object BegunLetter {
    var words by mutableStateOf("")
}

private enum class Sealing { WRITING, FOLDED }

/**
 * 写给以后. It is sealed by holding the wax until it is warm: that cannot be taken back, and so it
 * takes a moment. Then the sheet folds into its envelope.
 *
 * @param onSealed the letter lies in the state now, or it could not be found there.
 */
@Composable
internal fun WriteLetter(letters: List<Letter>, now: Long, vm: KinViewModel, from: Unfold?, onSealed: suspend (Letter?) -> Unit, close: () -> Unit) {
    val today = dayOf(now)
    val named = remember(today) { namedDays(today) }
    var ahead by remember { mutableIntStateOf(named.firstOrNull { it.ahead > 20 }?.ahead ?: 30) }
    var stage by remember { mutableStateOf(Sealing.WRITING) }
    var isTaken by remember { mutableStateOf(false) }
    // While the sheet folds, what was sealed still stands on it.
    var sent by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val notices = Notices.current
    val known by rememberUpdatedState(letters)
    val date = today.plusDays(ahead.toLong())
    fun leave() {
        if (stage == Sealing.WRITING && BegunLetter.words.isNotBlank()) notices.show("还没封上，先放在这儿，回来接着写")
        close()
    }
    fun seal() {
        isTaken = true
        val before = known.map { it.ref }.toSet()
        scope.launch {
            var isKept = false
            vm.shelf.seal(BegunLetter.words, date) { isKept = true }?.join()
            if (!isKept) { isTaken = false; return@launch }
            sent = BegunLetter.words
            BegunLetter.words = ""
            stage = Sealing.FOLDED
            delay(900)
            onSealed(withTimeoutOrNull(2_000) { snapshotFlow { known.firstOrNull { it.ref !in before } }.first { it != null } })
        }
    }
    GlassSheet("写给以后", ::leave, from = from) {
        val isReduced = LocalReducedMotion.current
        AnimatedContent(
            stage,
            transitionSpec = {
                (fadeIn(tween(if (isReduced) 120 else 260, 120)) togetherWith fadeOut(tween(180))) using
                    SizeTransform(clip = false) { _, _ -> if (isReduced) snap() else LivingMotion.sizes(170f, 24f) }
            },
            contentAlignment = Alignment.TopCenter, label = "letter",
        ) { at ->
            when (at) {
                Sealing.WRITING -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LetterPaper(sent ?: BegunLetter.words, { BegunLetter.words = it }, isTaken)
                    WhenToOpen(today, ahead, named.firstOrNull { it.ahead == ahead }?.name, latitude(vm), isTaken, { ahead = it }, ::seal, named)
                }
                Sealing.FOLDED -> FoldedLetter("${Words.sayDate(date)}拆")
            }
        }
    }
}

/** Ruled paper. It is as long as what one has written, and begins with room for a few lines. */
@Composable
private fun LetterPaper(words: String, write: (String) -> Unit, isDone: Boolean) {
    val colors = glassColors
    val style = type.voiceM.copy(fontSize = 18.sp, color = colors.ink).onLines(ReadingLine)
    BasicTextField(
        words, write,
        Modifier.fillMaxWidth().ruled(colors, style).heightIn(min = 224.dp).semantics { contentDescription = "信的内容" },
        enabled = !isDone, textStyle = style, cursorBrush = SolidColor(colors.lum), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        decorationBox = { input ->
            Box {
                if (words.isEmpty()) Words("写给那一天的她", style = style, color = colors.ink3, lines = 1)
                input()
            }
        },
    )
}

@Composable
private fun WhenToOpen(
    today: LocalDate, ahead: Int, name: String?, latitude: Double, isTaken: Boolean, choose: (Int) -> Unit, seal: () -> Unit, named: ImmutableList<NamedDay>,
) {
    val colors = glassColors
    val menus = LocalMenus.current
    val date = Words.sayDate(today.plusDays(ahead.toLong()))
    val far = listOfNotNull(name, if (ahead == 1) "明天" else "还有 $ahead 天").joinToString("，")
    var hint by remember { mutableStateOf("按住封上") }
    LaunchedEffect(isTaken) { hint = if (isTaken) "封上了" else "按住封上" }
    fun menu() = menus.open("哪天拆") {
        (listOf(7 to "一周后", 30 to "一个月后") + named.map { it.ahead to it.name }).sortedBy { it.first }.map { (days, label) ->
            MenuItem(label, detail = Words.sayDate(today.plusDays(days.toLong())), isChosen = days == ahead) { choose(days) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundKey(GlassIcons.Back, "早一天", { choose(ahead - 1) }, Modifier.offset(x = (-12).dp), isEnabled = !isTaken && ahead > 1)
                Words(
                    date, Modifier.weight(1f, fill = false).offset(x = (-12).dp).glassClickable(14.dp, !isTaken, ::menu).padding(horizontal = 4.dp, vertical = 10.dp),
                    type.title3.copy(fontSize = 22.sp).withNumerals(), lines = 1,
                )
                RoundKey(GlassIcons.ChevronRight, "晚一天", { choose(ahead + 1) }, Modifier.offset(x = (-12).dp), isEnabled = !isTaken && ahead < YearAhead)
            }
            Quiet(far, Modifier.padding(bottom = 8.dp), 1)
            YearOfLight(today, latitude, ahead, named = named, says = "$date，$far", onChange = if (isTaken) null else choose)
        }
        Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            WaxKey(sealOf(false), isTaken, { BegunLetter.words.isNotBlank().also { if (!it) hint = "先写点什么" } }, { hint = if (it) "别松手" else "按住封上" }, seal)
            Words(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, type.small.copy(textAlign = TextAlign.Center), colors.ink2, 1)
        }
    }
}

/** The flap comes down over the sheet, and the wax holds it. */
@Composable
private fun FoldedLetter(says: String) {
    val shut = remember { Animatable(0f) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(Unit) { if (isReduced) shut.snapTo(1f) else shut.animateTo(1f, LivingMotion.springOf(120f, 17f)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        Box(Modifier.width(268.dp).height(176.dp).envelope(18.dp)) {
            Flap(Modifier.fillMaxWidth().height(98.dp)) { 1f - shut.value }
            Wax(sealOf(false), Modifier.align(Alignment.TopCenter).offset(y = 66.dp).graphicsLayer { alpha = shut.value; scaleX = 1.3f - 0.3f * shut.value; scaleY = scaleX }, 64.dp)
        }
        Words(says, style = type.title3.withNumerals())
    }
}
