package dev.kinbridge.ui.screens.settings

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RowHeight = 52.dp
private val RowGap = 4.dp
private val FieldHeight = RowHeight * 4 + RowGap * 3

/** So far above a thumb that one sees what is under it. */
private val Lift = 44.dp
private const val TakesMs = 190L
private const val OfferedMs = 5200L

/** The ring on the year: at rest where the app is now, under a finger, or let go and still there to be kept. */
@Stable
private class YearHand(private val scope: CoroutineScope, val pass: (YearMoment?) -> Unit) {
    enum class How { NOW, PASSING, OFFERED }

    var how by mutableStateOf(How.NOW)
    var moment by mutableStateOf<YearMoment?>(null)
        private set
    private var leaving: Job? = null

    fun show(next: YearMoment) {
        leaving?.cancel()
        how = How.PASSING
        if (next == moment) return
        moment = next
        pass(next)
    }

    fun offer() {
        how = How.OFFERED
        leaving = scope.launch {
            delay(OfferedMs)
            home()
        }
    }

    fun home() {
        leaving?.cancel()
        if (how == How.NOW) return
        rest()
        pass(null)
    }

    /** The colour has been taken: the ring goes home, and nothing is given back. */
    fun rest() {
        leaving?.cancel()
        how = How.NOW
        moment = null
    }
}

/**
 * A year of light to take a colour from: under the finger the whole app wears the colour of that moment,
 * and a key keeps it.
 *
 * @param onPass the colour to try, null when it is over.
 */
@Composable
internal fun YearField(
    place: YearPlace, now: YearMoment, kept: ColourConfig, onPass: (ColourConfig?) -> Unit, onKeep: (ColourConfig) -> Unit, modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val pass by rememberUpdatedState(onPass)
    val latest by rememberUpdatedState(kept)
    val hand = remember(place) { YearHand(scope) { moment -> pass(moment?.let { wornAt(it, place, latest) }) } }
    DisposableEffect(hand) { onDispose { hand.home() } }
    val shown = hand.moment ?: now
    Column(modifier.fillMaxWidth()) {
        Moment(
            "一年的颜色", "${shown.season.season.label}，${Words.sayHour(shown.hour)}",
            when (hand.how) {
                YearHand.How.NOW -> "现在"
                YearHand.How.PASSING -> "松手就能留下"
                YearHand.How.OFFERED -> ""
            },
            key = {
                Arrives(hand.how == YearHand.How.OFFERED) {
                    LivingGlassButton("留下这个颜色", {
                        val taken = hand.moment ?: return@LivingGlassButton
                        hand.rest()
                        onKeep(wornAt(taken, place, latest))
                    })
                }
            },
        )
        Field(place, now, hand, kept, Modifier.padding(top = 12.dp))
        Hours(Modifier.padding(top = 7.dp))
    }
}

@Composable
private fun Field(place: YearPlace, now: YearMoment, hand: YearHand, kept: ColourConfig, modifier: Modifier = Modifier) {
    val haptics = rememberLivingGlassHaptics()
    val pictures = rememberYearPictures(place, kept.hour, kept.strength)
    val lift = with(LocalDensity.current) { Lift.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .height(FieldHeight)
            .semantics {
                contentDescription = "一年的颜色，按住它，走过钟点和季节"
                stateDescription = (hand.moment ?: now).let { "${it.season.season.label}，${Words.sayHour(it.hour)}" }
            }
            .pointerInput(hand) {
                val row = (RowHeight + RowGap).toPx()
                fun read(at: Offset): YearMoment {
                    val y = at.y.coerceIn(0f, size.height - 1f)
                    val season = YearSeason.entries[(y / row).toInt().coerceIn(0, 3)]
                    val share = ((y - season.ordinal * row) / RowHeight.toPx()).coerceIn(0f, 1f)
                    val hour = (at.x / size.width).coerceIn(0f, 1f) * 24f
                    // A quarter of an hour and a tenth of a season: finer than one sees.
                    return YearMoment(season, (share * 10f).toInt() / 10f * season.days, ((hour * 4f).toInt() / 4f).coerceAtMost(23.75f))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!isTaken(down)) return@awaitEachGesture
                    var last = down.position
                    if (currentEvent.changes.any { it.id == down.id && it.pressed }) {
                        haptics.lowTick()
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            last = change.position - Offset(0f, lift)
                            val before = hand.moment
                            hand.show(read(last))
                            if (before != null && before.season != hand.moment?.season) haptics.tick()
                        }
                    }
                    if (hand.moment == null || hand.how != YearHand.How.PASSING) hand.show(read(last))
                    haptics.tick()
                    hand.offer()
                }
            },
    ) {
        Panes(pictures)
        SeasonNames()
        Ring(hand, now)
    }
}

/** The finger wants the field: it moved sideways, or it rests, or it was a touch. False when it wants the page. */
private suspend fun AwaitPointerEventScope.isTaken(down: PointerInputChange): Boolean {
    var taken: Boolean? = null
    withTimeoutOrNull(TakesMs) {
        while (taken == null) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
            val way = if (change == null) Offset.Zero else change.position - down.position
            when {
                change == null || change.isConsumed -> taken = false
                !change.pressed -> taken = true
                abs(way.y) > viewConfiguration.touchSlop && abs(way.y) > abs(way.x) -> taken = false
                abs(way.x) > viewConfiguration.touchSlop / 2f -> taken = true
            }
            if (taken == true) change?.consume()
        }
    }
    return taken ?: true
}

/** First a quick sketch, then the true colours, each worked out away from the frame. */
@Composable
private fun rememberYearPictures(place: YearPlace, hours: Boolean, strength: Double): List<Bitmap>? {
    var year by remember(place) { mutableStateOf<YearColours?>(null) }
    var pictures by remember(place) { mutableStateOf<List<Bitmap>?>(null) }
    LaunchedEffect(place) {
        year = withContext(Dispatchers.Default) { YearColours.of(place, fine = false) }
        // The page has the first word.
        delay(420)
        year = withContext(Dispatchers.Default) { YearColours.of(place, fine = true) }
    }
    LaunchedEffect(year, hours, strength) { year?.let { pictures = withContext(Dispatchers.Default) { it.pictures(hours, strength) } } }
    return pictures
}

/** A small picture stretched over a field, from the middle of its first pixel to the middle of its last. */
private class Stretched(picture: Bitmap, size: Size, top: Float) : ShaderBrush() {
    private val shader = ImageShader(picture.asImageBitmap()).apply {
        setLocalMatrix(
            Matrix().apply {
                setTranslate(-0.5f, 0f)
                postScale(size.width / (picture.width - 1).coerceAtLeast(1), size.height / picture.height)
                postTranslate(0f, top)
            },
        )
    }

    override fun createShader(size: Size): Shader = shader
}

@Composable
private fun Panes(pictures: List<Bitmap>?) {
    val colors = glassColors
    val fresh = remember { Animatable(0f) }
    var under by remember { mutableStateOf<List<Bitmap>?>(null) }
    var over by remember { mutableStateOf<List<Bitmap>?>(null) }
    LaunchedEffect(pictures) {
        if (pictures == null) return@LaunchedEffect
        under = over
        over = pictures
        fresh.snapTo(0f)
        fresh.animateTo(1f, tween(360))
    }
    Spacer(
        Modifier.fillMaxWidth().height(FieldHeight).drawWithCache {
            val one = Size(size.width, RowHeight.toPx())
            val step = (RowHeight + RowGap).toPx()
            val round = CornerRadius(10.dp.toPx())
            fun brushes(from: List<Bitmap>?) = from?.mapIndexed { row, picture -> Stretched(picture, one, row * step) }
            val below = brushes(under)
            val above = brushes(over)
            val gloss = List(4) { row ->
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.26f), 0.14f to Color.White.copy(alpha = 0.10f), 0.5f to Color.White.copy(alpha = 0f), 1f to Color(0x330A0814),
                    startY = row * step, endY = row * step + one.height,
                )
            }
            onDrawBehind {
                for (row in 0..3) {
                    val at = Offset(0f, row * step)
                    drawRoundRect(colors.void, at, one, round, alpha = 0.22f)
                    below?.let { drawRoundRect(it[row], at, one, round) }
                    above?.let { drawRoundRect(it[row], at, one, round, fresh.value) }
                    drawRoundRect(gloss[row], at, one, round)
                }
            }
        },
    )
}

@Composable
private fun SeasonNames() {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(RowGap)) {
        YearSeason.entries.forEach { season ->
            Box(Modifier.height(RowHeight).padding(start = 11.dp), Alignment.CenterStart) {
                Words(season.season.label, style = lineNote.onLight(), color = Color.White, lines = 1)
            }
        }
    }
}

/** A drop of glass on the field, with the colour of its moment in it. Above a thumb it is larger. */
@Composable
private fun Ring(hand: YearHand, now: YearMoment) {
    val colors = glassColors
    val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxWidth().height(FieldHeight)) {
        val width = maxWidth.value
        fun xOf(moment: YearMoment) = moment.hour / 24f * width
        fun yOf(moment: YearMoment) = moment.season.ordinal * (RowHeight + RowGap).value + (moment.day / moment.season.days).coerceIn(0.06f, 0.94f) * RowHeight.value
        val moment = hand.moment ?: now
        val spring = movesBy(if (hand.how == YearHand.How.PASSING) LivingMotion.Glide else LivingMotion.Release)
        val x = animateFloatAsState(xOf(moment), spring, label = "hour")
        val y = animateFloatAsState(yOf(moment), spring, label = "day")
        val grown = animateFloatAsState(if (hand.how == YearHand.How.PASSING) 1.5f else if (hand.how == YearHand.How.OFFERED) 1.25f else 1f, movesBy(LivingMotion.Lens), label = "size")
        Spacer(
            Modifier
                .graphicsLayer {
                    translationX = (x.value - 15f) * density
                    translationY = (y.value - 15f) * density
                    scaleX = grown.value
                    scaleY = grown.value
                }
                .size(30.dp)
                .drawWithCache {
                    val glint = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0f)), Offset(size.width * 0.36f, size.height * 0.3f), size.width * 0.2f)
                    val body = Brush.radialGradient(listOf(colors.lum, mix(colors.lum, colors.depth, 0.55f)), Offset(size.width * 0.5f, size.height * 0.72f), size.width * 0.62f)
                    val rim = Stroke(2.dp.toPx())
                    val halo = Stroke(5.dp.toPx())
                    onDrawBehind {
                        val radius = size.minDimension / 2f - 2.dp.toPx()
                        drawCircle(Color.White, radius + 2.5.dp.toPx(), alpha = 0.22f, style = halo)
                        drawCircle(body, radius)
                        drawCircle(glint, radius)
                        drawCircle(Color.White, radius, style = rim)
                    }
                },
        )
    }
}

/** 0 点, 6 点, 12 点 under whatever lasts from midnight to midnight. */
@Composable
internal fun Hours(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for (hour in listOf(0, 6, 12, 18, 24)) Words("$hour 点", style = type.small.withNumerals(), color = glassColors.ink2, lines = 1)
    }
}
