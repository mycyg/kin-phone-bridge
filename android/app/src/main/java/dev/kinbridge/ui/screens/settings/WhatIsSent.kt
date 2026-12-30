package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.LocationStateDto
import dev.kinbridge.network.PhoneTelemetryDto
import dev.kinbridge.network.UsageSummaryDto
import dev.kinbridge.telemetry.TelemetryWorker
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val asWritten = Json {
    prettyPrint = true
    encodeDefaults = true
}

/** One part of what is sent, the way one would tell it. */
internal class Told(val about: String, val lines: List<String>)

private fun minutes(count: Int): String = Words.saySpan(count * 60_000L) ?: "一会儿"

private fun millis(at: String): Long? = runCatching { OffsetDateTime.parse(at).toInstant().toEpochMilli() }.getOrNull()

/** Everything that is in [sent], in words. What is not in it is not mentioned, except where one would expect it. */
internal fun tellsOf(sent: PhoneTelemetryDto, now: Long): List<Told> = listOf(
    Told("在哪里", sent.location?.let { whereSays(it, now) } ?: listOf("这次没带上。")),
    Told("用了哪些应用", sent.usage?.let(::usageSays) ?: listOf("这次没带上。")),
    Told("电量和屏幕", deviceSays(sent.device)),
)

private fun whereSays(at: LocationStateDto, now: Long): List<String> {
    val names = listOfNotNull(at.city, at.district, at.street, at.poi).distinct().joinToString("，")
    val near = when {
        at.precisionMode != "fine" -> "只说到一公里左右。"
        at.accuracyM != null && at.accuracyM < 1000 -> "准到 ${at.accuracyM} 米左右。"
        else -> "说的是准确的位置。"
    }
    return listOfNotNull(names.ifEmpty { "地图上的一个点" } + "。", near, millis(at.updatedAt)?.let { "${Words.sayWhen(it, now)}的位置。" })
}

/** 微信 52 分钟, Kindle 2 小时, 微信一会儿: the figure keeps its distance from any name. */
private fun forHowLong(name: String, count: Int): String = minutes(count).let { if (it.first().isDigit()) "$name $it" else Words.beside(name, it) }

private fun usageSays(usage: UsageSummaryDto): List<String> {
    if (!usage.usagePermissionGranted) return listOf("手机没让看，所以什么都没写。")
    return buildList {
        add(if (usage.totalScreenTimeMin > 0) "${Words.beside("今天看了", minutes(usage.totalScreenTimeMin), "屏幕")}，解锁 ${usage.unlockCountToday} 次。" else "今天还没怎么看屏幕。")
        usage.currentForegroundApp?.let { add("${Words.beside("现在开着", it.label)}。") }
        if (usage.recent2h.isNotEmpty()) add("最近两小时：${usage.recent2h.joinToString("，") { forHowLong(it.label, it.minutes) }}。")
        if (usage.topAppsToday.isNotEmpty()) add("今天：${usage.topAppsToday.joinToString("，") { forHowLong(it.label, it.minutes) }}。")
        if (usage.lateNightMinutes > 0) add("${Words.beside("夜里看了", minutes(usage.lateNightMinutes))}。")
    }
}

private fun deviceSays(device: DeviceStateDto): List<String> = listOfNotNull(
    "电量 ${device.batteryPct}%" + if (device.charging) "，正在充电。" else "。",
    (if (device.screenOn) "屏幕亮着" else "屏幕黑着") + if (device.locked) "，锁着。" else "，没锁。",
    when (device.ringerMode) { "silent" -> "静音"; "vibrate" -> "只震动"; else -> "会响铃" } + if (device.dndActive) "，开着勿扰。" else "。",
    when (device.networkType) { "wifi" -> "连着无线网。"; "cellular" -> "用着流量。"; "offline" -> "没有网。"; else -> null },
    if (!device.btAudioConnected) null else device.btAudioName?.let { "${Words.beside("耳机连着", it)}。" } ?: "连着耳机。",
    device.deviceModel?.takeIf(String::isNotBlank)?.let { "${Words.beside("手机是", it)}。" },
)

/** What the phone would tell her at this moment: nothing leaves it by looking. */
@Composable
internal fun WhatIsSent(prefs: AppPrefs, close: () -> Unit) {
    val context = LocalContext.current
    val now = LocalMinute.current
    var asked by remember { mutableIntStateOf(0) }
    var sent by remember { mutableStateOf<PhoneTelemetryDto?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(asked) {
        failed = false
        try {
            sent = withContext(Dispatchers.IO) { TelemetryWorker.buildSnapshot(context, prefs) }
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: Exception) {
            failed = true
        }
    }
    Sheet("到底发了什么", close, menu = { listOf(MenuItem("再看一次现在的", GlassIcons.Refresh) { asked++ }) }) {
        val told = sent
        when {
            failed -> Again({ asked++ })
            told == null -> Waiting(lines = 6)
            else -> Sent(told, now)
        }
    }
}

@Composable
private fun Sent(sent: PhoneTelemetryDto, now: Long) {
    Note("她收到的就是这些，一样不多。")
    tellsOf(sent, now).forEach { part ->
        Hair()
        Column(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(5.dp)) {
            GroupName(part.about)
            part.lines.forEach { Words(it, style = type.body) }
        }
    }
    Hair()
    // For whoever wants it to the letter.
    Fold("看原文") {
        val raw = remember(sent) { asWritten.encodeToString(sent) }
        SelectionContainer { BasicText(raw, style = type.small.copy(color = glassColors.ink2, fontFamily = FontFamily.Monospace)) }
    }
}
