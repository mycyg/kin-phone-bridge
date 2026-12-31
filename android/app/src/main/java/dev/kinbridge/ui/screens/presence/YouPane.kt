package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.OwnerAxisName
import dev.kinbridge.ui.OwnerBand
import dev.kinbridge.ui.OwnerReading
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.WaveMeter
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingGlassSegmented
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Toggle
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.word

/** What you can tell her about yourself. */
@Stable
internal class YouDeeds(
    val correct: (OwnerAxisName, OwnerBand, String?) -> Unit, val takeBack: (OwnerAxisName?) -> Unit, val notToday: (Boolean) -> Unit, val openWatch: (() -> Unit)?,
)

/** The same three waves, why they stand where they do, and a place to say that they do not. */
@Composable
internal fun YouPane(you: OwnerReading?, isCorrecting: Boolean, deeds: YouDeeds, now: Long, mood: List<String>) {
    MoodDetails(mood)
    you?.let(Words::ownerLine)?.let { Hint(it) }
    val waves = wavesOf(you)
    waves.forEachIndexed { i, wave ->
        key(wave.name) {
            Column(Modifier.fillMaxWidth()) {
                WaveMeter(wave.name.word, wave.axis?.value, usual = wave.axis?.usual, phase = i, height = 44.dp)
                wave.axis?.let(Words::whySays)?.let { why -> Why(why, if (wave.axis.yourWord) ({ deeds.takeBack(wave.name) }) else null) }
            }
        }
    }
    if (you == null) return
    if (you.axes.count { it.yourWord } > 1) LivingGlassButton("全部撤回", { deeds.takeBack(null) }, style = GlassButtonStyle.BARE)
    var isOpen by rememberSaveable { mutableStateOf(isCorrecting) }
    if (!you.resting) Fold("不太对？", isOpen = isOpen, onOpen = { isOpen = it }) {
        Words.ownerBasis(you, now)?.let { Hint(it, Modifier.padding(bottom = 4.dp)) }
        waves.forEach { wave -> key(wave.name) { Correction(wave, deeds) } }
    }
    Hair()
    Toggle("今天暂停状态推测", you.resting, deeds.notToday)
    deeds.openWatch?.let { LivingGlassButton("陪伴设备", it, icon = GlassIcons.Heart) }
}

@Composable
internal fun MoodDetails(lines: List<String>) {
    if (lines.isNotEmpty()) Fold("她的心情细节") { lines.forEach { Hint(it) } }
}

@Composable
private fun Why(text: String, onTakeBack: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (onTakeBack == null) 30.dp else 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Hint(text, Modifier.weight(1f).padding(top = 6.dp, bottom = 4.dp))
        if (onTakeBack != null) LivingGlassButton("撤回", onTakeBack, style = GlassButtonStyle.BARE)
    }
}

/** Three words for one of the waves. The word counts at once; what one wants to add to it can follow. */
@Composable
private fun Correction(wave: Wave, deeds: YouDeeds) {
    var note by rememberSaveable { mutableStateOf("") }
    val said = wave.axis?.takeIf { it.yourWord }?.band
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Words(wave.name.word, Modifier.widthIn(min = 32.dp), type.label, lines = 1)
            Bands(said, { deeds.correct(wave.name, it, note.trim().ifEmpty { null }) }, Modifier.weight(1f))
        }
        AnimatedVisibility(said != null) {
            Row(Modifier.fillMaxWidth().padding(start = 44.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Field(note, "补充说明（可选）", Modifier.weight(1f)) { note = it.take(300) }
                if (note.isNotBlank() && said != null) LivingGlassButton("保存", {
                    deeds.correct(wave.name, said, note.trim())
                    note = ""
                })
            }
        }
    }
}

/** 低, 平稳, 高 in one hollow. None of them is lit until it has been said. */
@Composable
private fun Bands(said: OwnerBand?, onSay: (OwnerBand) -> Unit, modifier: Modifier) {
    if (said != null) return LivingGlassSegmented(OwnerBand.entries.map { it.word }, said.ordinal, { onSay(OwnerBand.entries[it]) }, modifier)
    val haptics = rememberLivingGlassHaptics()
    Row(modifier.height(LivingGlassDimens.MinTouchTarget).glassWell(glassColors, LivingGlassDimens.RadiusPill)) {
        OwnerBand.entries.forEach { band ->
            val press = Modifier.weight(1f).fillMaxHeight().glassClickable(LivingGlassDimens.RadiusPill) {
                haptics.tick()
                onSay(band)
            }
            Box(press, Alignment.Center) { Words(band.word, style = type.label, color = glassColors.ink2, lines = 1) }
        }
    }
}
