package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.SkyNow
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.ZoneId

/** 5–6 级 stays on one line. */
private val Span = Regex("\\d+[–~-]\\d+")

/** The title of the sky: what warns, or else how it is and what comes. */
internal fun skyTitle(sky: SkyNow?, now: Long, zone: ZoneId): String {
    sky?.warnings?.firstOrNull()?.let { return it.text.replace(Span) { span -> span.value.toList().joinToString("\u2060") } }
    return listOfNotNull(sky?.let { Words.saySky(it.weatherName, it.temp) }, sky?.let { Words.sayNextRain(it.hours, now, zone) }).joinToString("，").ifEmpty { "天色" }
}

/** 太阳 16:20 落下。盈凸月，14:18 升起。 */
internal fun lightsSay(astronomy: AstronomySnapshot, now: Long, zone: ZoneId, isKnown: Boolean): String {
    if (!isKnown) return Words.sayMoon(astronomy.moonPhase.slug, null, null) + "。"
    val rise = astronomy.sunriseMs
    val set = astronomy.sunsetMs
    val sun = when {
        rise != null && now < rise -> "太阳 ${Words.sayTime(rise, zone)} 升起"
        set != null && now < set -> "太阳 ${Words.sayTime(set, zone)} 落下"
        rise != null -> "太阳明天 ${Words.sayTime(rise, zone)} 前后升起"
        else -> null
    }
    return listOfNotNull(sun, Words.sayMoon(astronomy, zone)).joinToString("。") + "。"
}

/** The sky from now on, what warns of it, and what is held fast. */
@Composable
internal fun SkyPane(sky: SkyNow?, held: Held, scene: SceneId, astronomy: AstronomySnapshot, now: Long, zone: ZoneId, onRelease: (HeldThing) -> Unit) {
    val first = sky?.warnings?.firstOrNull()
    if (first != null) {
        val present = Words.saySky(sky.weatherName, sky.temp)?.let { "现在$it" }
        Hint(listOfNotNull(Words.warningUntil(first, now, zone), present).joinToString("，"))
    }
    sky?.warnings?.drop(1)?.forEach { warning ->
        val light = warning.light(glassColors)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp).drawBehind { drawCircle(light) })
            Words(warning.text, Modifier.weight(1f))
        }
    }
    if (sky != null && sky.hours.size > 1) Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
        Words("未来 24 小时", Modifier.semantics { heading() }, type.label, glassColors.ink2)
        SkyAhead(sky.hours, astronomy, scene, now, zone)
    }
    Hint(lightsSay(astronomy, now, zone, LocalPlaceNow.current.isKnown))
    if (held.lines.isNotEmpty()) Column(Modifier.padding(top = 6.dp)) {
        Words("已固定", Modifier.semantics { heading() }, type.label, glassColors.ink2)
        held.lines.forEach { (thing, says) ->
            key(thing) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(says, Modifier.weight(1f))
                    LivingGlassButton("恢复实时", { onRelease(thing) })
                }
            }
        }
    }
}
