package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.FontPack
import dev.kinbridge.ui.theme.LivingGlassFonts
import dev.kinbridge.ui.theme.rememberLivingGlassTypography
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SurfaceMode

private val SurfaceMode.label: String
    get() = when (this) {
        SurfaceMode.CLEAR -> "透亮"
        SurfaceMode.FROSTED -> "磨砂"
        SurfaceMode.SOLID -> "纸面"
    }

/** Three kinds of glass, each lying on a picture of the place that is outside now. */
@Composable
internal fun GlassKinds(scene: SceneId, chosen: SurfaceMode, choose: (SurfaceMode) -> Unit) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    Words("玻璃材质", style = lineName)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(), Arrangement.spacedBy(12.dp)) {
        for (mode in SurfaceMode.entries) {
            val light = animateFloatAsState(if (mode == chosen) 1f else 0f, movesBy(LivingMotion.Lens), label = "chosen")
            Column(
                Modifier.weight(1f).selectable(
                    mode == chosen, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 18.dp) }, role = Role.RadioButton,
                ) {
                    if (mode != chosen) haptics.click()
                    choose(mode)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.36f).ringOfLight(18.dp) { light.value }.clip(RoundedCornerShape(18.dp)), Alignment.Center) {
                    PlacePicture(scene, Modifier.fillMaxSize())
                    Sample(scene, mode)
                }
                Words(mode.label, Modifier.padding(vertical = 8.dp), lineNote.copy(textAlign = TextAlign.Center), lines = 1)
            }
        }
    }
}

@Composable
private fun Sample(scene: SceneId, mode: SurfaceMode) {
    val colors = glassColors
    val body = when (mode) {
        SurfaceMode.CLEAR -> colors.plane.copy(alpha = 0.34f)
        SurfaceMode.FROSTED -> colors.plane.copy(alpha = 0.66f)
        SurfaceMode.SOLID -> colors.opaqueSheetColor()
    }
    Box(Modifier.fillMaxSize(0.62f).clip(RoundedCornerShape(10.dp)).livingGlassRim(colors, LocalRimAngle.current, 10.dp)) {
        if (mode != SurfaceMode.SOLID) PlacePicture(scene, Modifier.fillMaxSize().blur(if (mode == SurfaceMode.CLEAR) 5.dp else 12.dp), isSmall = true)
        Box(Modifier.fillMaxSize().drawBehind { drawRect(body) })
    }
}

/** The sign of the app as it lies among the others: one bead for each season. */
@Composable
internal fun IconOnTheScreen(chosen: Season, choose: (Season) -> Unit) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    Words("桌面图标", style = lineName)
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).selectableGroup(), Arrangement.SpaceBetween) {
        for (season in Season.entries) {
            val light = animateFloatAsState(if (season == chosen) 1f else 0f, movesBy(LivingMotion.Lens), label = "chosen")
            Column(
                Modifier.selectable(season == chosen, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 20.dp) }, role = Role.RadioButton) {
                    if (season != chosen) haptics.click()
                    choose(season)
                }.padding(horizontal = 4.dp, vertical = 6.dp),
                Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(68.dp).drawBehind {
                        val shown = light.value.coerceIn(0f, 1f)
                        if (shown > 0.01f) {
                            drawCircle(colors.lum, 33.dp.toPx(), alpha = 0.14f * shown, style = Stroke(6.dp.toPx()))
                            drawCircle(colors.lum, 31.dp.toPx(), alpha = shown, style = Stroke(2.dp.toPx()))
                        }
                    },
                    Alignment.Center,
                ) { IconBead(season, 56.dp) }
                Words(season.label, style = lineNote, color = if (season == chosen) colors.ink else colors.ink2, lines = 1)
            }
        }
    }
}

@Composable
internal fun FontKinds(chosen: FontPack, choose: (FontPack) -> Unit) {
    val context = LocalContext.current
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    Words("字体", style = lineName)
    if (!LivingGlassFonts.isLocallyAvailable(chosen, context)) Note("电脑字体暂未内置，当前以霞鹜文楷显示")
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
        for (pack in LivingGlassFonts.availablePacks(context)) {
            val preview = rememberLivingGlassTypography(pack)
            val selected = pack == chosen
            val light = animateFloatAsState(if (selected) 1f else 0f, movesBy(LivingMotion.Lens), label = "font")
            Column(
                Modifier.fillMaxWidth().ringOfLight(18.dp) { light.value }.glassWell(colors, 18.dp)
                    .selectable(selected, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 18.dp) },
                        role = Role.RadioButton) {
                        if (!selected) haptics.click()
                        choose(pack)
                    }.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Words(pack.label, style = lineName)
                Words(pack.note, style = lineNote, color = colors.ink2)
                Words("今天的光", Modifier.padding(top = 8.dp), preview.title3)
                Words("慢慢移过来了。", style = preview.voiceM)
            }
        }
    }
}
