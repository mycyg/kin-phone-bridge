package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.SkyNow
import dev.kinbridge.ui.Where
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.ColourWay
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.SeasonPalettes
import dev.kinbridge.ui.theme.toComposeColor
import java.time.Instant
import java.time.ZoneId

/** 颜色和玻璃: where the colour of the app comes from, what its glass is made of, and its sign on the screen of the phone. */
@Composable
internal fun ColourPage(s: SettingsState, sky: SkyNow?, vm: KinViewModel, back: () -> Unit) {
    val notices = Notices.current
    // While a finger is on the year the app wears that colour, and the page still shows what is kept.
    var beforePassing by remember { mutableStateOf<ColourConfig?>(null) }
    val colour = beforePassing ?: s.colourConfig
    // How often a colour has been taken from the year: the drop it goes into welcomes it.
    var taken by remember { mutableIntStateOf(0) }
    fun keep(next: ColourConfig) {
        beforePassing = null
        vm.saveSettings(vm.state.value.settings.copy(colourConfig = next))
    }
    /** What was mixed by hand is gone once another colour stands in its place, so there is a way back. */
    fun replace(next: ColourConfig, said: String) {
        val before = colour
        keep(next)
        notices.offer(said) { keep(before) }
    }
    /** For what has nothing to do with the colour: a colour that is only tried must not be kept along with it. */
    fun keep(change: SettingsState.() -> SettingsState) = vm.saveSettings(vm.state.value.settings.copy(colourConfig = colour).change())

    HousePane(HousePage.COLOUR.label, back) {
        TwoWays(colour, s, taken, Modifier.foundAs(Find.WAY).padding(top = 6.dp)) { keep(colour.copy(way = it)) }
        val isReduced = LocalReducedMotion.current
        AnimatedContent(
            colour.way, label = "way",
            transitionSpec = {
                val side = if (targetState == ColourWay.OWN) 1 else -1
                val comes = if (isReduced) fadeIn(LivingMotion.hush()) else fadeIn(tween(240, 70)) + slideInHorizontally(tween(320, 40)) { side * it / 7 }
                val goes = if (isReduced) fadeOut(LivingMotion.hush()) else fadeOut(tween(LivingMotion.LeaveMs)) + slideOutHorizontally(tween(LivingMotion.LeaveMs)) { -side * it / 9 }
                (comes togetherWith goes).using(SizeTransform(clip = false) { _, _ -> LivingMotion.sizes(273f, 30f) })
            },
        ) { way ->
            Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 14.dp)) {
                if (way == ColourWay.AUTO) FromOutside(
                    colour, s, sky,
                    onPass = { tried ->
                        if (tried == null) {
                            beforePassing?.let(vm::previewColour)
                            beforePassing = null
                        } else {
                            if (beforePassing == null) beforePassing = s.colourConfig
                            vm.previewColour(tried)
                        }
                    },
                    onTake = {
                        replace(it, "已保存")
                        taken++
                    }, onTry = vm::previewColour, onKeep = ::keep,
                ) else OwnColour(colour, s, onDrop = { if (swatchOf(colour) == null) replace(it, "已更新") else keep(it) }, onTry = vm::previewColour, onKeep = ::keep)
            }
        }
        BelowTheFold {
            Part(Modifier.foundAs(Find.GLASS)) { GlassKinds(s.sceneId, s.surfaceMode) { mode -> keep { copy(surfaceMode = mode) } } }
            Part(Modifier.foundAs(Find.FONT)) {
                FontKinds(s.fontPack) { pack ->
                    val before = s.fontPack
                    vm.chooseFontPack(pack)
                    if (before != pack) notices.offer("已切换字体") { keep { copy(fontPack = before) } }
                }
                LivingGlassButton("同步到电脑", { vm.syncFontToComputer() }, style = GlassButtonStyle.BARE)
                LivingGlassButton("使用电脑上的字体", {
                    vm.pullFontFromComputer { previous, _, missingLocal ->
                        notices.offer(if (missingLocal) "已使用电脑上的字体（本机以霞鹜文楷显示）" else "已使用电脑上的字体") {
                            keep { copy(fontPack = previous) }
                        }
                    }
                }, style = GlassButtonStyle.BARE)
            }
            Hair()
            SwitchLine(
                "减少动态效果", s.reducedMotion, { on -> keep { copy(reducedMotion = on) } }, Modifier.foundAs(Find.STILL).padding(vertical = 6.dp),
            )
            Part(Modifier.foundAs(Find.ICON)) { IconOnTheScreen(s.launcherSeason) { season -> keep { copy(launcherSeason = season) } } }
        }
    }
}

/** The light an own colour gives by day, and its shade. */
internal fun lightAndShade(colour: ColourConfig, s: SettingsState) =
    OklchColorMath.makePalette(SeasonPalettes.of(s.sceneId.season), colour.copy(way = ColourWay.OWN)).let { it.lum.toComposeColor() to it.depth.toComposeColor() }

@Composable
private fun TwoWays(colour: ColourConfig, s: SettingsState, taken: Int, modifier: Modifier = Modifier, choose: (ColourWay) -> Unit) {
    val colors = glassColors
    val place = animateFloatAsState(colour.way.ordinal.toFloat(), movesBy(LivingMotion.Lens), label = "way")
    val haptics = rememberLivingGlassHaptics()
    val own = remember(colour, s.sceneId) { lightAndShade(colour, s) }
    val welcome = remember { Animatable(1f) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(taken) {
        if (taken == 0 || isReduced) return@LaunchedEffect
        welcome.animateTo(1.16f, tween(150))
        welcome.animateTo(1f, LivingMotion.Lens)
    }
    Box(modifier.fillMaxWidth().height(IntrinsicSize.Max)) {
        // One lens for both: it slides to what is chosen.
        Box(
            Modifier.fillMaxWidth(0.5f).fillMaxHeight().padding(horizontal = 4.dp).graphicsLayer { translationX = place.value * (size.width + 8.dp.toPx()) }
                .glassLens(colors, 24.dp),
        )
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (way in ColourWay.entries) Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .drawBehind {
                        val line = 1.dp.toPx()
                        if (colour.way != way) drawRoundRect(colors.hair, Offset(line / 2f, line / 2f), Size(size.width - line, size.height - line), CornerRadius(24.dp.toPx()), Stroke(line))
                    }
                    .selectable(colour.way == way, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 24.dp) }, role = Role.RadioButton) {
                        if (colour.way != way) haptics.click()
                        choose(way)
                    }
                    .padding(horizontal = 8.dp, vertical = 16.dp),
                Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
            ) {
                if (way == ColourWay.AUTO) PlaceBead(s.sceneId, 72.dp) else Drop(own.first, own.second, 72.dp, Modifier.graphicsLayer {
                    scaleX = welcome.value
                    scaleY = welcome.value
                })
                Words(if (way == ColourWay.AUTO) "跟随场景" else "自定义颜色", Modifier.padding(top = 10.dp), lineName, lines = 1)
                Words(if (way == ColourWay.AUTO) autoWords(colour) else colourName(colour), style = lineNote.copy(textAlign = TextAlign.Center), color = colors.ink2, lines = 2)
            }
        }
    }
}

/** The place gives the colour: a whole year of it to look at, and how far the hour and the weather may change it. */
@Composable
private fun FromOutside(
    colour: ColourConfig, s: SettingsState, sky: SkyNow?,
    onPass: (ColourConfig?) -> Unit, onTake: (ColourConfig) -> Unit, onTry: (ColourConfig) -> Unit, onKeep: (ColourConfig) -> Unit,
) {
    val now = LocalMinute.current
    val zone = remember(now) { ZoneId.systemDefault() }
    val today = remember(now, zone) { Instant.ofEpochMilli(now).atZone(zone) }
    val here = sky.takeIf { s.followLocation }
    val place = remember(here?.lat, here?.lon, zone, today.year) {
        Where.of(here, zone, now).let { YearPlace(it.lat, it.lon, zone, today.year) }
    }
    val hour = s.manualHour ?: (today.toLocalTime().toSecondOfDay() / 3600f)
    val moment = remember(today.toLocalDate(), hour, s.sceneId) { YearMoment.of(today.toLocalDate(), hour, s.sceneId.season) }
    YearField(place, moment, colour, onPass, onTake)
    Column(Modifier.padding(top = 12.dp)) {
        SwitchLine("跟随时间变化", colour.hour, { onKeep(colour.copy(hour = it)) })
        Hair()
        SwitchLine("跟随天气变化", colour.weather, { onKeep(colour.copy(weather = it)) })
        Hair()
        val base = SeasonPalettes.of(s.sceneId.season)
        val ribbon = rememberRibbon(s.sceneId.season) { share ->
            OklchColorMath.makePalette(base, ColourConfig(strength = 30.0 + 110.0 * share)).lum.toComposeColor()
        }
        ColourStrip(
            "色彩浓淡", colour.strength.toFloat(), 30f..140f, strengthWord(colour.strength), ribbon,
            onLive = { onTry(colour.copy(strength = it.toInt().toDouble())) },
            onDone = { onKeep(colour.copy(strength = if (it in 96f..104f) 100.0 else it.toInt().toDouble())) },
            modifier = Modifier.padding(top = 12.dp).foundAs(Find.TINT),
        )
    }
}
