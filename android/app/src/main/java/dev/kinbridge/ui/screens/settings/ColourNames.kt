package dev.kinbridge.ui.screens.settings

import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.ColourWay
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.SecondColour
import dev.kinbridge.ui.theme.SwatchSpec

/* Colours by name: the one they have in their place, or how they look. Never by number. */

private val swatchNames = mapOf(
    "dawn" to "晨曦", "grass" to "新草", "dandelion" to "蒲公英", "leaf" to "叶光", "stream" to "清溪", "hydrangea" to "绣球",
    "ginkgo" to "银杏", "persimmon" to "柿子", "violet" to "暮紫", "ice" to "月下冰", "frost" to "霜花", "lamp" to "窗灯",
)
internal val SwatchSpec.label: String get() = swatchNames[id].orEmpty()

/** Each up to this hue. */
private val hueNames = listOf(
    22 to "玫瑰", 41 to "珊瑚", 56 to "柿子", 73 to "杏子", 96 to "金黄", 113 to "麦秆", 133 to "青草", 155 to "叶绿",
    181 to "薄荷", 215 to "溪水蓝", 240 to "天蓝", 264 to "冰蓝", 289 to "绣球紫", 315 to "紫罗兰", 340 to "兰花", 361 to "牡丹",
)
internal fun hueName(hue: Double): String = hueNames.first { (until, _) -> hue.mod(360.0) < until }.second

/** The drop this colour was taken from, if it still is that one. */
internal fun swatchOf(colour: ColourConfig): SwatchSpec? = OklchColorMath.SWATCHES.find {
    it.hue == colour.hue && it.vivid == colour.vivid && (colour.second == SecondColour.SKY || it.hue2 == colour.hue2)
}

/** 柿子, 淡淡的薄荷, 鲜亮的天蓝 */
internal fun colourName(colour: ColourConfig): String = swatchOf(colour)?.label ?: when {
    colour.vivid < 20 -> "淡淡的"
    colour.vivid < 40 -> "柔和的"
    colour.vivid > 84 -> "鲜亮的"
    else -> ""
}.plus(hueName(colour.hue))

/** What stands beside 颜色和玻璃 in the list. */
internal fun saysColour(colour: ColourConfig): String = if (colour.way == ColourWay.AUTO) "跟随场景" else colourName(colour)

internal fun autoWords(colour: ColourConfig): String =
    if (colour.hour && colour.weather) "跟随时间和天气" else if (colour.hour) "仅跟随时间" else if (colour.weather) "仅跟随天气" else "仅跟随季节"

internal fun strengthWord(strength: Double): String =
    if (strength < 50) "很淡" else if (strength < 85) "淡一点" else if (strength <= 112) "刚好" else if (strength < 128) "浓一点" else "很浓"

internal fun vividWord(vivid: Double): String =
    if (vivid < 20) "很淡" else if (vivid < 40) "柔和" else if (vivid < 65) "适中" else if (vivid <= 84) "鲜明" else "很鲜亮"
