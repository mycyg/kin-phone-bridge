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
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal fun timeLabel(hour: Float): String {
    val minutes = (hour * 60 + .0001f).toInt().mod(1440)
    return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
}
internal fun timeAt(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))

internal fun DayTimelineState.near(hour: Float) = events.mapNotNull { event ->
    DaylightBandMath.hourAt(event.at, date, ZoneId.systemDefault())?.let { it to event }
}.filter { it.first <= hour }.maxByOrNull { it.first }?.second

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun PresenceScreen(state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot,
    projection: SkyProjection, glass: GlassSceneState, clock: SceneFrameClock, chrome: State<Float>,
    looking: Boolean, outside: (Boolean) -> Unit, days: (AlmanacTab) -> Unit, companion: () -> Unit) {
    val p = state.presence
    val a = p.ambient
    val settings = state.settings
    val zone = ZoneId.systemDefault()
    val restOrbit = remember(astronomy, settings.manualHour) { buildSkyAndMoon(astronomy, zone, settings.manualHour).orbit }
    val snapshot = p.dayTimeline.scrubHour?.let { p.dayTimeline.near(it) }
    val fade = Modifier.graphicsLayer { alpha = chrome.value }
    var warning by remember { mutableStateOf(false) }
    val latestOutside by rememberUpdatedState(outside)
    DisposableEffect(Unit) { onDispose { latestOutside(false); vm.scrubOrbit(null) } }
    Column(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            try {
                val held = withTimeoutOrNull(340L) {
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed || change.isConsumed ||
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                    } while (true)
                }
                if (held == null) {
                    latestOutside(true)
                    waitForUpOrCancellation()
                }
            } finally { latestOutside(false) }
        }
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(fade.fillMaxWidth().heightIn(min = 40.dp)) {
            Strip {
                if (a.warnings.isNotEmpty()) LivingGlassButton("天气预警 · ${a.warnings.size}", { warning = true }, icon = GlassIcons.Warning)
                if (!settings.followWeather || settings.manualHour != null)
                    Chip("恢复跟随实时天气", true) { vm.releaseManualWeatherPin() }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight, 338.dp)
            GlassBeadCanvas(Modifier.size(side), rimAngleDeg = Rim.current, orbit = restOrbit, glass = glass,
                haptics = rememberLivingGlassHaptics(), onScrub = { vm.scrubOrbit(it); clock.hurry(250) },
                onScrubEnd = { vm.scrubOrbit(null) }) {
                Column(Modifier.size(side * .58f).clip(CircleShape).combinedClickable(
                    onClick = { vm.setDetent(DialogueDetent.HALF) }, onLongClick = { vm.setVoiceActive(true) },
                    onClickLabel = "和 Kin 聊聊", onLongClickLabel = "语音陪伴"),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Words(timeLabel(projection.localHour), style = type.numeralL.copy(fontSize = minOf(46f, side.value * .17f).sp),
                        color = glassColors.spec, lines = 1)
                    Words(if (p.dayTimeline.scrubHour == null) p.feeling.ifBlank { "Kin" } else snapshot?.value("feeling", "mood") ?: "—", style = type.voiceM, lines = 1)
                    if (p.dayTimeline.scrubHour != null) Hint(snapshot?.headline ?: "这个时刻没有记录", lines = 2)
                }
            }
        }
        val weather = if (!settings.followWeather) slugToWeather35(settings.manualWeatherSlug) else a.weather35
        val sky = if (projection.sky.altDeg < 0) astronomy.moonPhase.slug.labelZh
            else astronomy.sunriseMs?.let { "日出 " + timeAt(it) }
        val summary = listOfNotNull(a.city.ifBlank { a.district }.takeIf { it.isNotBlank() },
            weather.takeIf { it.isNotBlank() }?.plus(a.tempC?.let { " ${it.roundToInt()}°" }.orEmpty()),
            if (!settings.followLocation || a.lat == null || a.lon == null) astronomy.moonPhase.slug.labelZh else sky).joinToString(" · ")
        Words(summary, fade.panel(24.dp).padding(horizontal = 14.dp, vertical = 6.dp), type.label, lines = 1)
        Spacer(Modifier.height(14.dp))
        InstrumentPager(state, vm, if (looking) null else glass, fade, days, companion)
    }
    if (warning) Sheet("天气预警", { warning = false }) { a.warnings.forEach { Words(it) } }
}

private val titles = listOf("她在想什么", "她的此刻", "你的此刻", "接下来")
@Composable private fun InstrumentPager(state: KinUiState, vm: KinViewModel, glass: GlassSceneState?, fade: Modifier,
    days: (AlmanacTab) -> Unit, companion: () -> Unit) {
    val pager = rememberPagerState { titles.size }
    var detail by remember { mutableStateOf<Int?>(null) }
    val p = state.presence
    Column(fade, horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 14.dp), pageSpacing = 9.dp) { i ->
            Column(Modifier.fillMaxWidth().height(154.dp)
                .then(if (glass == null) Modifier else Modifier.glassPane(glass, LivingGlassDimens.RadiusCard))
                .panel().clickable { detail = i }.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Words(titles[i], Modifier.weight(1f), type.title3)
                    GlassIcon(GlassIcons.ChevronRight, glassColors.ink2)
                }
                when (i) {
                    0 -> {
                        Words(p.thought.ifBlank { "—" }, lines = 2)
                        Hint(listOfNotNull(p.activity.takeIf { it.isNotBlank() }, p.nextThinks.firstOrNull()?.let {
                            "${it.countdown} · ${it.label}" }).joinToString("  "), lines = 1)
                    }
                    1 -> {
                        Hint(listOf(p.feeling, p.undertone, p.lingering).filter { it.isNotBlank() }.joinToString(" · "), lines = 1)
                        Gauge("情绪值", (p.valence + 1) / 2, String.format(Locale.ROOT, "%.2f", p.valence))
                        Gauge("唤醒度", p.arousal, String.format(Locale.ROOT, "%.2f", p.arousal))
                    }
                    2 -> OwnerGauges(p.owner)
                    else -> {
                        val lines = p.nextUp.map { it.title } + state.studio.tasks.filter { it.group == StudioGroup.RUNNING }.map { it.safeTitle }
                        Words(lines.take(3).joinToString("\n").ifBlank { p.activeDesire ?: "暂时没有安排" }, lines = 3)
                    }
                }
            }
        }
        Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(6.dp)) {
            titles.indices.forEach { i -> Spacer(Modifier.height(5.dp).width(if (pager.currentPage == i) 18.dp else 5.dp)
                .background(if (pager.currentPage == i) glassColors.lum else glassColors.ink3, CircleShape)) }
        }
    }
    detail?.let { i ->
        Sheet(titles[i], { detail = null }) {
            when (i) {
                0 -> {
                    Words(p.thought.ifBlank { "—" }, style = type.voiceL)
                    Hint(p.activity)
                    Heading("多久后再想")
                    if (p.nextThinks.isEmpty()) Hint("还没有下一次心跳的时间")
                    p.nextThinks.forEach { Row { Words(it.label, Modifier.weight(1f)); Words(it.countdown, style = type.body.withNumerals()) } }
                }
                1 -> {
                    Words(p.feeling.ifBlank { "—" }, style = type.voiceL)
                    Hint(p.undertone); Hint(p.lingering)
                    Gauge("情绪值", (p.valence + 1) / 2, String.format(Locale.ROOT, "%.2f", p.valence))
                    Gauge("唤醒度", p.arousal, String.format(Locale.ROOT, "%.2f", p.arousal))
                    listOf("精力" to p.energy, "无聊" to p.boredom, "亲密欲" to p.intimacy).forEach { (name, v) ->
                        Gauge(name, v?.div(100f), v?.toString() ?: "—")
                    }
                }
                2 -> OwnerDetail(state, vm) { detail = null; companion() }
                else -> {
                    Strip {
                        Chip("手作集") { detail = null; days(AlmanacTab.PAGES) }
                        Chip("日历") { detail = null; days(AlmanacTab.DAYS) }
                        Chip("工作室") { detail = null; vm.selectTab(KinTab.STUDIO) }
                    }
                    p.activeDesire?.takeUnless { title -> p.nextUp.any { it.title == title } }?.let { Words(it) }
                    p.nextUp.forEach { next ->
                        Words(listOfNotNull(next.atMs?.let(::timeAt), next.title).joinToString(" · "))
                        if (next.kind == "desire") Chip("归档") { vm.archiveDesires(listOf(next.id)) }
                        if (next.kind == "approval") Chip("查看请求") { detail = null; vm.selectTask(next.id); vm.selectTab(KinTab.STUDIO) }
                    }
                    state.studio.tasks.filter { it.group in listOf(StudioGroup.WAITING, StudioGroup.RUNNING) }.forEach {
                        LivingGlassButton(it.safeTitle, { detail = null; vm.selectTask(it.id); vm.selectTab(KinTab.STUDIO) })
                    }
                }
            }
        }
    }
}

@Composable private fun Gauge(label: String, fraction: Float?, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Words(label, Modifier.width(48.dp), type.label)
        Box(Modifier.weight(1f).height(7.dp).glassWell(glassColors, 5.dp)) {
            if (fraction != null) Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(Brush.horizontalGradient(listOf(glassColors.depth, glassColors.lum)), CircleShape))
        }
        Words(value, style = type.label.withNumerals())
    }
}

@Composable private fun OwnerGauges(o: OwnerStateUi) {
    listOf("精力" to o.energy, "陪伴" to o.company, "负荷" to o.load).forEach { (name, axis) ->
        Gauge(name, axis?.value?.div(100f), axis?.band ?: axis?.value?.toString() ?: "—")
    }
}

@Composable private fun OwnerDetail(state: KinUiState, vm: KinViewModel, companion: () -> Unit) {
    val o = state.presence.owner
    val service by vm.companionState.collectAsStateWithLifecycle()
    OwnerGauges(o)
    Hint(o.reasoning)
    Toggle("今天别读我", o.doNotReadToday) { vm.optOutOwnerStateToday(it) }
    Heading("告诉 Kin 我的感受")
    Hint("修正会保留 6 小时")
    var axis by remember { mutableIntStateOf(0) }
    var band by remember { mutableIntStateOf(1) }
    var note by remember { mutableStateOf("") }
    LivingGlassSegmented(listOf("精力", "陪伴", "负荷"), axis, { axis = it })
    LivingGlassSegmented(listOf("低", "稳", "高"), band, { band = it })
    Field(note, "补充一句（可选）") { note = it }
    val key = listOf("energy", "company", "load")[axis]
    Strip {
        Chip("修正", true) { vm.correctOwnerState(key, listOf("low", "steady", "high")[band], note) }
        Chip("撤销这一项") { vm.clearOwnerCorrection(key) }
        Chip("清除全部修正") { vm.clearOwnerCorrection() }
    }
    if (state.settings.companionFeatureEnabled && (service.running || service.liveHrBpm != null))
        LivingGlassButton("蓝牙陪伴 · 手表心率", companion, icon = GlassIcons.Heart)
}
