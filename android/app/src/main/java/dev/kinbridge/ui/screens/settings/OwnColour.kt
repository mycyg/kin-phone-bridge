package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SecondColour
import dev.kinbridge.ui.theme.SwatchSpec
import dev.kinbridge.ui.theme.labelZh
import dev.kinbridge.ui.theme.toComposeColor

/** One colour of one's own: twelve drops to begin with, and three ribbons to make it exactly so. */
@Composable
internal fun OwnColour(colour: ColourConfig, s: SettingsState, onDrop: (ColourConfig) -> Unit, onTry: (ColourConfig) -> Unit, onKeep: (ColourConfig) -> Unit) {
    val chosen = swatchOf(colour)
    Moment(
        "十二颗玻璃珠，每处景三颗", colourName(colour),
        chosen?.let { "${YearSeason.entries.first { year -> year.season == it.season }.scene.labelZh}里来的" } ?: "自己调的",
    )
    Twelve(chosen, colour, Modifier.padding(top = 14.dp), onDrop, onKeep)
    Column(Modifier.padding(top = 16.dp).foundAs(Find.TINT), Arrangement.spacedBy(8.dp)) {
        val hues = rememberRibbon(colour.vivid, s.sceneId.season, stops = 37) { lightAndShade(colour.copy(hue = it * 360.0), s).first }
        ColourStrip(
            "颜色", colour.hue.toFloat(), 0f..360f, hueName(colour.hue), hues,
            onLive = { onTry(colour.copy(hue = it.toInt() % 360.0)) }, onDone = { onKeep(colour.copy(hue = it.toInt() % 360.0)) },
        )
        val vivid = rememberRibbon(colour.hue, s.sceneId.season, stops = 13) { lightAndShade(colour.copy(vivid = it * 100.0), s).first }
        ColourStrip(
            "鲜艳", colour.vivid.toFloat(), 0f..100f, vividWord(colour.vivid), vivid,
            onLive = { onTry(colour.copy(vivid = it.toInt().toDouble())) }, onDone = { onKeep(colour.copy(vivid = it.toInt().toDouble())) },
        )
        val shades = rememberRibbon(colour.vivid, s.sceneId.season, stops = 37) { lightAndShade(colour.copy(second = SecondColour.OWN, hue2 = it * 360.0), s).second }
        val followsSky = colour.second == SecondColour.SKY
        ColourStrip(
            "影子里", OklchColorMath.shadeOf(colour).toFloat(), 0f..360f, if (followsSky) "跟着天色" else hueName(colour.hue2), shades,
            onLive = { onTry(colour.copy(second = SecondColour.OWN, hue2 = it.toInt() % 360.0)) },
            onDone = { onKeep(colour.copy(second = SecondColour.OWN, hue2 = it.toInt() % 360.0)) },
            after = { Arrives(!followsSky) { LivingGlassButton("跟着天色", { onKeep(colour.copy(second = SecondColour.SKY)) }, style = GlassButtonStyle.BARE) } },
        )
    }
    Hair(Modifier.padding(top = 14.dp))
    SwitchLine("夜里暗一点", colour.light, { onKeep(colour.copy(light = it)) })
    Hair()
    Note("明暗由她照看，字一直看得清。", Modifier.padding(top = 14.dp))
}

@Composable
private fun Twelve(chosen: SwatchSpec?, colour: ColourConfig, modifier: Modifier, onDrop: (ColourConfig) -> Unit, onKeep: (ColourConfig) -> Unit) {
    Row(modifier.fillMaxWidth().selectableGroup()) {
        Season.entries.forEach { season ->
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                GroupName(season.label.take(1))
                for (swatch in OklchColorMath.SWATCHES) if (swatch.season == season) GlassDrop(
                    swatch, swatch == chosen, onChoose = { onDrop(swatch.toConfig(colour)) },
                    onShade = { onKeep(colour.copy(second = SecondColour.OWN, hue2 = swatch.toConfig(colour).hue)) },
                )
            }
        }
    }
}

/** One of the twelve. Held, it can also give only its shade. */
@Composable
private fun GlassDrop(swatch: SwatchSpec, isChosen: Boolean, onChoose: () -> Unit, onShade: () -> Unit) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    val light = animateFloatAsState(if (isChosen) 1f else 0f, movesBy(LivingMotion.Lens), label = "chosen")
    val own = remember(swatch) { swatch.a.toComposeColor() }
    val glow = remember(own) { Glow(own) }
    Box(
        Modifier
            .size(66.dp, 64.dp)
            .holdsMenu(swatch.label) { listOf(MenuItem("用这个颜色", act = onChoose), MenuItem("只用在影子里", act = onShade)) }
            .selectable(isChosen, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 32.dp) }, role = Role.RadioButton) {
                haptics.tick()
                onChoose()
            }
            .semantics { contentDescription = swatch.label }
            .drawBehind {
                val shown = light.value.coerceIn(0f, 1.2f)
                val radius = 26.dp.toPx()
                drawGlow(glow, center.x, center.y + 20.dp.toPx(), 26.dp.toPx(), 0.22f)
                if (shown <= 0.01f) return@drawBehind
                drawGlow(glow, center.x, center.y, 44.dp.toPx(), 0.55f * shown)
                drawCircle(own, radius + (2f + 2f * shown).dp.toPx(), alpha = shown.coerceAtMost(1f), style = Stroke(2.dp.toPx()))
            },
        Alignment.Center,
    ) {
        Drop(own, remember(swatch) { swatch.b.toComposeColor() }, 50.dp, Modifier.graphicsLayer {
            val scale = 1f + 0.04f * light.value
            scaleX = scale
            scaleY = scale
        })
    }
}
