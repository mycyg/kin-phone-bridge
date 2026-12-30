package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.AnswerWay
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.HouseState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Pace
import dev.kinbridge.ui.Rhythm
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.SkyNow
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.WeatherCatalog
import dev.kinbridge.ui.word
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

private const val Minute = 60_000.0

/** When it is quiet, as long as nobody has said otherwise. */
private const val NightFrom = 23f
private const val NightUntil = 8f
private const val LastBeat = 23.6f

/** 白天大约 1 小时一次，夜里 3 小时一次: what a pace comes to, and never a number nobody needs. */
internal fun sayPace(rhythm: Rhythm): String {
    val usual = (rhythm.idleFrom + rhythm.idleTo) / 2
    val round = max(5.0, if (usual < 50) (usual / 5).roundToInt() * 5.0 else (usual / 30).roundToInt() * 30.0)
    fun every(minutes: Double) = Words.saySpan((minutes * Minute).toLong()).orEmpty()
    return "白天大约 ${every(round)}一次，夜里 ${every(rhythm.quietAfter)}一次"
}

/** When it may be, as hours of the day. Not a plan: she comes a little sooner or later each time, within what is set. */
internal fun beatsOf(rhythm: Rhythm): List<Float> = buildList {
    var hour = 0.6f
    var turn = 0
    while (hour < LastBeat && size < 72) {
        add(hour)
        // An even walk through the eighths, always the same.
        turn = (turn * 5 + 3) % 8
        val isNight = hour >= NightFrom || hour < NightUntil
        val by = if (isNight) rhythm.quietAfter else rhythm.idleFrom + (rhythm.idleTo - rhythm.idleFrom) * (0.3 + turn * 0.055)
        hour += (max(8.0, by) / 60.0).toFloat()
    }
}

/** 作息: how often she thinks of you, when she answers, and what tires her. */
@Composable
internal fun RhythmPage(house: HouseState, s: SettingsState, sky: SkyNow?, link: LinkState, isSetUp: Boolean, vm: KinViewModel, setUp: () -> Unit, back: () -> Unit) {
    HousePane(HousePage.RHYTHM.label, back) {
        FromHome(house.pace, link, isSetUp, setUp, vm.house::readHouse, lines = 6) { pace ->
            Column {
                val paces = listOf(Pace.LIVELY, Pace.EVEN, Pace.SPARING)
                val rhythm = house.rhythms[pace]
                Column(Modifier.fillMaxWidth().padding(top = 6.dp).foundAs(Find.PACE)) {
                    LineWords("多久想起你一次", if (pace == Pace.OWN) "现在是在电脑上自己定的" else rhythm?.let(::sayPace))
                    LivingGlassSegmented(paces.map { it.word }, paces.indexOf(pace), { vm.house.setPace(paces[it]) }, Modifier.padding(top = 12.dp))
                    if (rhythm != null) {
                        Beats(beatsOf(rhythm), s, sky, Modifier.padding(top = 14.dp))
                        Hours(Modifier.padding(top = 7.dp))
                    }
                }
                Column(Modifier.padding(top = 20.dp)) {
                    house.answers?.let { way ->
                        Hair()
                        SwitchLine(
                            "可以晚点再回你", way == AnswerWay.AS_SHE_LIKES, { vm.house.setAnswers(if (it) AnswerWay.AS_SHE_LIKES else AnswerWay.ALWAYS) },
                            Modifier.foundAs(Find.ANSWERS), note = "闲聊时，她会等一等再回",
                        )
                    }
                    house.tires?.let { tires ->
                        Hair()
                        SwitchLine("让她会累", tires, vm.house::setTires, Modifier.foundAs(Find.TIRES), note = "忙久了，话会少一点")
                    }
                    Hair()
                }
            }
        }
    }
}

private val BeatsHeight = 72.dp

/** However many there are, each stays a drop of its own. In dp. */
private fun radiusIn(beats: List<Float>, plan: TubePlan): Float {
    val room = beats.zipWithNext { one, next -> plan.x(next * 60f) - plan.x(one * 60f) }.minOrNull() ?: return 5.4f
    return (room * 0.42f).coerceIn(2.2f, 5.4f)
}

/** A day of hers, midnight to midnight: a drop of light for every time she thinks of you. For another pace the drops find other places. */
@Composable
private fun Beats(beats: List<Float>, s: SettingsState, sky: SkyNow?, modifier: Modifier = Modifier) {
    val colors = glassColors
    val now = LocalMinute.current
    val zone = remember(now) { ZoneId.systemDefault() }
    val slug = if (s.followWeather) sky?.weather else s.manualWeatherSlug
    val weather = remember(slug) { slug?.let(WeatherCatalog::weatherOf) }
    val day = rememberDayLight(rememberHere(sky.takeIf { s.followLocation }, now), s.sceneId, weather, zone)
    val share = remember { Animatable(1f) }
    var from by remember { mutableStateOf(beats) }
    var to by remember { mutableStateOf(beats) }
    val spring = movesBy(LivingMotion.Sheet)
    LaunchedEffect(beats) {
        if (beats == to) return@LaunchedEffect
        from = to
        to = beats
        share.snapTo(0f)
        share.animateTo(1f, spring)
    }
    val light = remember { Animatable(0f) }
    LaunchedEffect(day != null) { if (day != null) light.animateTo(1f, tween(320)) }
    Spacer(
        modifier.fillMaxWidth().height(BeatsHeight).livingGlassRim(colors, LocalRimAngle.current, 22.dp).clip(RoundedCornerShape(22.dp)).drawWithCache {
            val plan = TubePlan(size.width / density, size.height / density)
            val paint = day?.let { TubeSky(it, plan) }
            val glow = Glow(colors.lum)
            val glint = Glow(colors.spec)
            val body = MovableLight.round(0f to colors.spec, 0.62f to mix(colors.lum, colors.spec, 0.35f), 1f to colors.lum)
            val shade = Brush.verticalGradient(listOf(colors.void.copy(alpha = 0.18f), colors.void.copy(alpha = 0f), colors.void.copy(alpha = 0.12f)))
            val rim = Stroke(0.8f)
            val before = radiusIn(from, plan)
            val after = radiusIn(to, plan)
            onDrawBehind {
                drawRect(colors.void, alpha = 0.24f)
                inDp { _, height ->
                    paint?.paint(this, light.value)
                    drawRect(shade)
                    val moved = share.value
                    val y = height / 2f
                    val radius = before + (after - before) * moved
                    for (i in 0 until max(from.size, to.size)) {
                        // One that is no longer wanted goes out on its way to midnight; a new one lights up as it comes from there.
                        val start = from.getOrNull(i) ?: 24f
                        val end = to.getOrNull(i) ?: 24f
                        val shown = (if (i >= to.size) 1f - moved else if (i >= from.size) moved else 1f).coerceIn(0f, 1f)
                        if (shown < 0.02f) continue
                        val x = plan.x((start + (end - start) * moved) * 60f)
                        drawGlow(glow, x, y, radius * 2.4f, 0.55f * shown)
                        drawCircle(body.around(x, y - radius * 0.37f, radius * 1.2f), radius, Offset(x, y), alpha = shown)
                        drawGlow(glint, x - radius * 0.3f, y - radius * 0.37f, radius * 0.5f, 0.9f * shown)
                        drawCircle(colors.spec, radius, Offset(x, y), alpha = 0.7f * shown, style = rim)
                    }
                }
            }
        },
    )
}
