package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import androidx.compose.ui.viewinterop.AndroidView
import dev.kinbridge.R

@Composable internal fun ColourStudioSheet(s: SettingsState, vm: KinViewModel, close: () -> Unit) {
    val config = s.colourConfig
    val seasons = listOf("春", "夏", "秋", "冬")
    val labels = listOf("晨曦", "新草", "蒲公英", "叶光", "溪流", "绣球", "银杏", "柿子", "暮紫", "冰月", "霜花", "灯窗")
    Sheet(SettingPage.COLOUR.label, close, preview = true) {
        Heading("一年的颜色")
        Row(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp))) {
            Season.entries.forEach { season ->
                val palette = SeasonPalettes.of(season)
                Box(Modifier.weight(1f).fillMaxHeight().background(Brush.verticalGradient(listOf(
                    palette.lum.toComposeColor(), palette.depth.toComposeColor()))).clickable {
                    vm.saveSettings(s.copy(sceneId = SceneId.entries.first { it.season == season },
                        colourConfig = config.copy(way = ColourWay.AUTO)))
                }, contentAlignment = Alignment.Center) {
                    Words(seasons[season.ordinal], color = palette.ink.toComposeColor())
                }
            }
        }
        LivingGlassSegmented(listOf("跟随风景", "自己的颜色"), config.way.ordinal,
            { vm.saveSettings(s.copy(colourConfig = config.copy(way = ColourWay.entries[it]))) })
        OklchColorMath.SWATCHES.chunked(3).forEachIndexed { row, swatches ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                swatches.forEachIndexed { index, swatch ->
                    Row(Modifier.weight(1f).glassKey(glassColors, 14.dp).clickable {
                        vm.saveSettings(s.copy(colourConfig = swatch.toConfig(config)))
                    }.padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        Spacer(Modifier.size(24.dp).background(Brush.linearGradient(listOf(swatch.a.toComposeColor(),
                            swatch.b.toComposeColor())), CircleShape))
                        Words(labels[row * 3 + index], style = type.small)
                    }
                }
            }
        }
        listOf("色相" to config.hue, "鲜艳度" to config.vivid, "强度" to config.strength).forEachIndexed { i, (name, value) ->
            val range = when (i) {
                0 -> 0f..360f
                1 -> 0f..100f
                else -> 30f..140f
            }
            val initial = value.toFloat().coerceIn(range)
            Hint("$name   ${initial.toInt()}")
            LivingGlassSlider(initial, { v ->
                vm.previewColour(when (i) {
                    0 -> config.copy(way = ColourWay.OWN, hue = v.toDouble())
                    1 -> config.copy(way = ColourWay.OWN, vivid = v.toDouble())
                    else -> config.copy(strength = v.toDouble())
                })
            }, valueRange = range, onValueChangeFinished = vm::commitPreview)
        }
        Heading("材质")
        LivingGlassSegmented(listOf("清透", "磨砂", "实色"), s.surfaceMode.ordinal,
            { vm.saveSettings(s.copy(surfaceMode = SurfaceMode.entries[it])) })
        Toggle("减少动态效果", s.reducedMotion) { vm.saveSettings(s.copy(reducedMotion = it)) }
        Heading("桌面图标")
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Season.entries.forEach { season ->
                val icon = when (season) {
                    Season.SPRING -> R.mipmap.ic_launcher_spring
                    Season.SUMMER -> R.mipmap.ic_launcher
                    Season.AUTUMN -> R.mipmap.ic_launcher_autumn
                    Season.WINTER -> R.mipmap.ic_launcher_winter
                }
                Column(Modifier.clickable { vm.saveSettings(s.copy(launcherSeason = season)) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    AndroidView({ android.widget.ImageView(it) }, Modifier.size(52.dp), update = { it.setImageResource(icon) })
                    Words(seasons[season.ordinal] + if (season == s.launcherSeason) " ✓" else "", style = type.label)
                }
            }
        }
        Hint(LauncherIconCatalog.displayName(s.launcherSeason))
    }
}
