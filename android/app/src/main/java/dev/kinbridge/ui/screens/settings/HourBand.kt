package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.WeatherVector
import dev.kinbridge.ui.theme.withNumerals
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val BandHeight = 104.dp
private val BandRound = 24.dp
private const val LensWidth = 34f

/** What one would call this hour, looking out: the sun decides, not the clock. */
internal fun airOf(hour: Float, sun: Float): String = when {
    sun > 5f -> when {
        hour < 8f -> "清晨"
        hour < 11.5f -> "上午"
        hour < 13.5f -> "正午"
        hour < 17.5f -> "下午"
        else -> "傍晚"
    }
    sun > -1f -> if (hour < 12f) "日出" else "日落"
    sun > -9f -> if (hour < 12f) "天快亮了" else "天色暗下来"
    hour < 4.5f -> "深夜"
    hour < 12f -> "天亮之前"
    hour < 22.5f -> "晚上"
    else -> "夜里"
}

/** The hour as it is kept: whole quarters are easier to find again. */
internal fun quarterOf(hour: Float): Float = ((hour * 4f).roundToInt() / 4f).coerceIn(0f, 23.75f)

/** The day of [astronomy] as light, worked out away from the frame; the last one stays until the next is there. */
@Composable
internal fun rememberDayLight(astronomy: AstronomySnapshot, scene: SceneId, weather: WeatherVector?, zone: ZoneId): TubeDay? {
    return rememberWorkedOut<TubeDay?>(null, astronomy.date, astronomy.latitude, astronomy.longitude, scene, weather, zone) { tubeDayOf(astronomy, scene, weather, zone) }
}

/** Where the lens stands: under the finger exactly, and on its way there or home as a drop slides. */
@Stable
private class HourHand(hour: Float, private val scope: CoroutineScope) {
    private var goal by mutableFloatStateOf(hour)
    private var feishu by mutableFloatStateOf(0f)
    private var slide: Job? = null
    var isStill = false
    var isHeld by mutableStateOf(false)
    val hour: Float get() = (goal + feishu).coerceIn(0f, 24f)

    fun follow(to: Float) {
        goal = to
    }

    fun glide(to: Float) {
        slide?.cancel()
        feishu = if (isStill) 0f else hour - to
        goal = to
        if (feishu != 0f) slide = scope.launch { animate(feishu, 0f, animationSpec = LivingMotion.Glide) { value, _ -> feishu = value } }
    }
}

/**
 * The light of a day from midnight to midnight, with the sun and the moon on their ways. The lens on it is
 * the hour outside: take it, and the whole place goes there.
 *
 * @param onLive under the finger, ten minutes at a time.
 * @param onDone let go: this hour is to stay.
 */
@Composable
internal fun HourBand(day: TubeDay?, hour: Float, isHeld: Boolean, onLive: (Float) -> Unit, onDone: (Float) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val hand = remember { HourHand(hour, scope) }
    hand.isStill = LocalReducedMotion.current
    val live by rememberUpdatedState(onLive)
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(hour) { if (!hand.isHeld) hand.glide(hour) }

    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val plan = remember(maxWidth) { TubePlan(maxWidth.value, BandHeight.value) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(BandHeight)
                    .semantics {
                        contentDescription = "时间模拟"
                        stateDescription = Words.sayHour(hour) + "，" + airOf(hour, day?.sunHeightAt(hour * 60f) ?: 0f) + if (isHeld) "，已固定" else ""
                        progressBarRangeInfo = ProgressBarRangeInfo(hour, 0f..23.75f)
                        setProgress {
                            done(quarterOf(it))
                            true
                        }
                    }
                    .pointerInput(plan) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val lens = plan.x(hand.hour * 60f)
                            val at = down.position.x / density
                            // Taken by its middle or by its edge, the lens stays where the finger has it.
                            val grip = if (abs(at - lens) < LensWidth) lens - at else 0f
                            val before = hand.hour
                            var told = -1
                            hand.isHeld = true
                            val stays = readAlong(down) { x ->
                                val next = (plan.minuteAt(x / density + grip) / 60f).coerceIn(0f, 23.98f)
                                if (abs(next - hand.hour) > 0.6f && told < 0) hand.glide(next) else hand.follow(next)
                                val step = (next * 6f).toInt()
                                if (step != told) {
                                    if (told >= 0 && step / 6 != told / 6) haptics.lowTick()
                                    told = step
                                    live(step / 6f)
                                }
                            }
                            hand.isHeld = false
                            if (stays) {
                                haptics.tick()
                                quarterOf(hand.hour).let {
                                    hand.glide(it)
                                    done(it)
                                }
                            } else {
                                hand.glide(before)
                                live(-1f)
                            }
                        }
                    },
            ) {
                Sky(day, plan)
                Lens(day, plan, hand, isHeld)
            }
        }
        if (day != null) Marks(day)
    }
}

@Composable
private fun BoxScope.Sky(day: TubeDay?, plan: TubePlan) {
    val colors = glassColors
    val rim = LocalRimAngle.current
    val light = animateFloatAsState(if (day == null) 0f else 1f, movesBy(LivingMotion.Sheet), label = "light")
    Spacer(
        Modifier.matchParentSize().livingGlassRim(colors, rim, BandRound, 1.5.dp).clip(RoundedCornerShape(BandRound)).drawWithCache {
            val sky = day?.let { TubeSky(it, plan) }
            val ways = day?.let { SkyWays(it, plan, colors) }
            val gloss = Brush.verticalGradient(
                0f to colors.spec.copy(alpha = 0.20f), 0.07f to colors.spec.copy(alpha = 0.07f), 0.24f to colors.spec.copy(alpha = 0f),
                0.78f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0.24f),
            )
            onDrawBehind {
                drawRect(colors.void, alpha = 0.24f)
                inDp { _, _ ->
                    sky?.paint(this, light.value.coerceIn(0f, 1f))
                    ways?.paint(this)
                }
                drawRect(gloss)
            }
        },
    )
}

/** Where sun and moon go on this day, and the ground they rise from. In dp. */
private class SkyWays(day: TubeDay, private val plan: TubePlan, private val colors: LivingGlassColors) {
    private val sun = wayOf(day.sunHeights)
    private val moon = wayOf(day.moonHeights)
    private val line = Stroke(1.5f)
    private val shade = Stroke(3.4f)
    private val dots = Stroke(1.4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.5f, 5f)))

    private fun wayOf(heights: FloatArray) = Path().apply {
        heights.forEachIndexed { i, degrees ->
            val x = plan.x(i * 1440f / (heights.size - 1))
            if (i == 0) moveTo(x, plan.y(degrees)) else lineTo(x, plan.y(degrees))
        }
    }

    fun paint(scope: DrawScope) = with(scope) {
        drawLine(colors.spec, Offset(0f, plan.ground), Offset(plan.width, plan.ground), 1f, alpha = 0.34f)
        clipRect(0f, 0f, plan.width, plan.ground) {
            drawPath(moon, colors.spec, alpha = 0.56f, style = dots)
            drawPath(sun, colors.void, alpha = 0.20f, style = shade)
            drawPath(sun, colors.spec, alpha = 0.86f, style = line)
        }
    }
}

/** A capsule of clear glass over one hour, and in it the sun or the moon at its height. */
@Composable
private fun BoxScope.Lens(day: TubeDay?, plan: TubePlan, hand: HourHand, isHeld: Boolean) {
    val colors = glassColors
    val grown = animateFloatAsState(if (hand.isHeld) 1f else 0f, movesBy(LivingMotion.Lens), label = "grip")
    val lit = animateFloatAsState(if (isHeld) 1f else 0f, movesBy(LivingMotion.Lens), label = "held")
    Spacer(
        Modifier.matchParentSize().drawWithCache {
            val glow = Glow(colors.lum)
            val sun = Glow(colors.spec)
            val thin = Stroke(1.6f)
            val body = Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.26f), colors.spec.copy(alpha = 0.06f), colors.lum.copy(alpha = 0.20f)), endY = plan.height)
            onDrawBehind {
                inDp { _, height ->
                    val hour = hand.hour
                    val x = plan.x(hour * 60f)
                    val half = LensWidth / 2f + grown.value * 2f
                    val over = 5f + grown.value * 2f
                    val corner = CornerRadius(half)
                    val at = Offset(x - half, -over)
                    val size = Size(half * 2f, height + over * 2f)
                    drawGlow(glow, x, height / 2f, 52f, 0.20f + 0.26f * lit.value + 0.14f * grown.value)
                    drawRoundRect(colors.void, at - Offset(1f, 1f), Size(size.width + 2f, size.height + 2f), CornerRadius(half + 1f), alpha = 0.26f, style = thin)
                    drawRoundRect(body, at, size, corner)
                    drawRoundRect(colors.spec, at, size, corner, style = thin)
                    val degrees = day?.sunHeightAt(hour * 60f) ?: 0f
                    if (degrees > -1f) {
                        val y = plan.y(degrees)
                        drawGlow(glow, x, y, 17f, 0.8f)
                        drawCircle(colors.spec, 4.5f, Offset(x, y))
                    } else {
                        val y = day?.moonAt(hour)?.takeIf { it > 0f }?.let(plan::y) ?: return@inDp
                        drawGlow(sun, x, y, 12f, 0.5f)
                        drawCircle(colors.spec, 3.5f, Offset(x, y), alpha = 0.9f)
                    }
                }
            }
        },
    )
}

private fun TubeDay.moonAt(hour: Float): Float {
    val i = (hour * 3f).coerceIn(0f, HeightSamples - 1.001f)
    val k = i.toInt()
    return moonHeights[k] + (moonHeights[k + 1] - moonHeights[k]) * (i - k)
}

/** Sunrise and sunset under the light, each where it happens. */
@Composable
private fun Marks(day: TubeDay) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val plan = remember(maxWidth) { TubePlan(maxWidth.value, BandHeight.value) }
        for ((name, hour) in listOf("日出" to day.sunrise, "日落" to day.sunset)) if (hour != null) Column(
            Modifier.offset(x = plan.x(hour * 60f).dp).layout { mark, room ->
                val placed = mark.measure(room.copy(minWidth = 0))
                layout(0, placed.height) { placed.place(-placed.width / 2, 0) }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Words(Words.sayHour(hour), style = type.small.withNumerals().copy(textAlign = TextAlign.Center), lines = 1)
            Words(name, style = type.small.copy(textAlign = TextAlign.Center), color = glassColors.ink2, lines = 1)
        }
    }
}

/** 下弦月，23:12 升起, with the moon as it stands that day. */
@Composable
internal fun MoonLine(astronomy: AstronomySnapshot, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        MoonSign(astronomy.moonPhase.phase.toFloat(), size = 15.dp)
        Words(Words.sayMoon(astronomy), style = lineNote.withNumerals(), color = glassColors.ink2)
    }
}
