package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.AppLink
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.HouseState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Voice
import dev.kinbridge.ui.VoiceTone
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.word
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val Line = "在听吗？今天也一起去走走吧。"
private const val FetchMs = 9_000L
private const val SentenceMs = 15_000L

/**
 * 聊天软件和声音: where else one can talk to her, and what she sounds like.
 *
 * @param isSpeaking she can be heard just now. The pane of the conversation plays what she says, on every page.
 */
@Composable
internal fun ChatsPage(house: HouseState, isSpeaking: Boolean, link: LinkState, isSetUp: Boolean, vm: KinViewModel, setUp: () -> Unit, back: () -> Unit) {
    HousePane(HousePage.CHATS.label, back) {
        FromHome(house.takeIf { it.voice != null || it.wechat != null || it.feishu != null }, link, isSetUp, setUp, vm.house::readHouse) { known ->
            Column {
                Column(Modifier.foundAs(Find.LINKS)) {
                    listOf("微信" to known.wechat, "飞书" to known.feishu).forEachIndexed { at, (name, app) ->
                        if (at > 0) Hair()
                        ChatLine(name, app ?: AppLink.OFF)
                    }
                }
                known.voice?.let { voice -> Part(Modifier.foundAs(Find.VOICE)) { Voices(voice, isSpeaking, vm) } }
            }
        }
    }
}

@Composable
private fun ChatLine(name: String, link: AppLink) {
    val colors = glassColors
    Line(name, note = when (link) {
        AppLink.NEEDS_LOGIN -> "到电脑上重新扫一次码"
        AppLink.FAILED -> "到电脑上看看怎么了"
        AppLink.OFF -> "想接上，要到电脑上弄"
        else -> null
    }) {
        StateWord(
            link.word,
            when (link) {
                AppLink.CONNECTED, AppLink.REACHABLE -> colors.ok
                AppLink.CONNECTING -> colors.info
                AppLink.NEEDS_LOGIN -> colors.warn
                AppLink.OFF -> colors.ink3
                AppLink.FAILED -> colors.danger
            },
        )
    }
}

/** What a voice looks like: how many swings it has, how strong it is, and the breath in it. */
private class Sound(val how: String, val swings: Float, val strength: Float, val grain: Float)

private val VoiceTone.sound: Sound
    get() = when (this) {
        VoiceTone.STELLA -> Sound("亮一点的女声", 3.1f, 0.66f, 0.18f)
        VoiceTone.TIDE -> Sound("低一点的男声", 1.6f, 0.92f, 0.07f)
    }

@Composable
private fun Voices(voice: Voice, isSpeaking: Boolean, vm: KinViewModel) {
    val haptics = rememberLivingGlassHaptics()
    var asked by remember { mutableStateOf<VoiceTone?>(null) }
    val isHeard by rememberUpdatedState(isSpeaking)
    LaunchedEffect(asked) {
        if (asked == null) return@LaunchedEffect
        // Her words are fetched first, and nobody says so when they do not come.
        withTimeoutOrNull(FetchMs) { snapshotFlow { isHeard }.first { it } }
        withTimeoutOrNull(SentenceMs) { snapshotFlow { isHeard }.first { !it } }
        asked = null
    }
    LineWords("她的声音", if (asked != null && !isSpeaking) "马上说给你听。" else if (voice.speaks) "按一下，听她说一句。" else "现在先不出声。")
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
        for (tone in VoiceTone.entries) VoiceCard(tone, voice.speaks && voice.tone == tone, isSpeaking && asked == tone, Modifier.weight(1f)) {
            haptics.tick()
            asked = tone
            vm.clearSpeech()
            vm.house.setVoice(tone)
            vm.speak(Line, tone)
        }
    }
    SwitchLine("让她出声", voice.speaks, { vm.house.setVoice(if (it) voice.tone ?: VoiceTone.STELLA else null) }, Modifier.padding(top = 8.dp))
}

@Composable
private fun VoiceCard(tone: VoiceTone, isChosen: Boolean, isSpeaking: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val colors = glassColors
    Column(
        modifier
            .then(if (isChosen) Modifier.glassLens(colors, 22.dp) else Modifier.glassKey(colors, 22.dp))
            .selectable(isChosen, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 22.dp) }, role = Role.RadioButton, onClick = onChoose)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        SoundThreads(tone.sound, isSpeaking, Modifier.fillMaxWidth().height(46.dp))
        Words(tone.word, Modifier.padding(top = 8.dp), lineName, lines = 1)
        Words(tone.sound.how, style = lineNote, color = colors.ink2, lines = 2)
    }
}

private const val Points = 64

/** Three threads of light that swing the way the voice sounds. They move while it speaks. */
@Composable
private fun SoundThreads(sound: Sound, isSpeaking: Boolean, modifier: Modifier = Modifier) {
    val colors = glassColors
    val time = rememberArtTime(30, if (isSpeaking) 1f else 0f)
    val energy = animateFloatAsState(if (isSpeaking) 1f else 0f, movesBy(LivingMotion.Sheet), label = "voice")
    val path = remember { Path() }
    Spacer(
        modifier.keepsTime(time).drawWithCache {
            val light = Brush.horizontalGradient(0f to colors.depth.copy(alpha = 0.1f), 0.3f to colors.depth, 0.68f to colors.lum, 1f to colors.spec.copy(alpha = 0.2f))
            val first = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round)
            val others = Stroke(1.dp.toPx(), cap = StrokeCap.Round)
            onDrawBehind {
                val at = 1.3f + time.seconds
                val loud = 0.8f + energy.value * (0.6f * abs(sin(time.seconds * 8.6f)) - 0.2f)
                for (thread in 0..2) {
                    path.rewind()
                    for (i in 0..Points) {
                        val across = i / Points.toFloat()
                        val swell = sin(PI.toFloat() * across).coerceAtLeast(0f).pow(0.9f) * loud * (1f - thread * 0.24f)
                        val swing = sin(across * sound.swings * 2f * PI.toFloat() + at * 5f + thread * 0.55f) * sound.strength +
                            sin(across * sound.swings * 17f - at * 7.3f + thread) * sound.grain
                        val x = across * size.width
                        val y = size.height / 2f + swing * swell * size.height * 0.44f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, light, 1f - thread * 0.3f, if (thread == 0) first else others)
                }
            }
        },
    )
}
