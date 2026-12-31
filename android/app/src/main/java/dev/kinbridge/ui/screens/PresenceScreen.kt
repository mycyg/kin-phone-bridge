package dev.kinbridge.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinTab
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.HourMark
import dev.kinbridge.ui.glass.Fades
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.GlassSceneState
import dev.kinbridge.ui.scene.SceneFrameClock
import dev.kinbridge.ui.screens.presence.*
import dev.kinbridge.ui.theme.buildSkyAndMoon
import java.time.ZoneId
import kotlinx.coroutines.delay

/** Nothing has come so long: then it is said that nothing could be read. */
private const val PatienceMs = 9_000L

/** 此刻: how things are right now. The bead with the time, what she says of herself, what is being done, and four instruments in a row. */
@Composable
internal fun PresenceScreen(
    state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot, glass: GlassSceneState, clock: SceneFrameClock, chrome: State<Float>,
    outside: (Boolean) -> Unit, days: (AlmanacTab) -> Unit, companion: () -> Unit,
) {
    val now = astronomy.nowMs
    val zone = remember(now) { ZoneId.systemDefault() }
    val orbit = remember(astronomy, zone) { buildSkyAndMoon(astronomy, zone).orbit }
    val drives = Drives(state.presence.intimacy, state.presence.energy, state.presence.boredom)
    // The state changes in every frame while the ring is turned; what is said here does not.
    val page = remember(state.now, state.days, state.work, state.house.health, drives, now, zone) {
        Page(state.now, state.days, state.work, state.house.health, drives, now, zone)
    }
    val held = remember(state.settings.manualHour, state.settings.followWeather, state.settings.manualWeatherSlug) { state.settings.held() }
    val marks = remember(state.days, now, zone) { state.days.marks(now, zone) }
    // Never read before, and nothing to be had now: then the place outside is enough.
    val link = state.connectivity.linkState
    val knowsTheWay = state.settings.baseUrl.isNotBlank()
    val isBare = !page.areDaysRead && page.tasks.isEmpty() && (!knowsTheWay || link == LinkState.PHONE_OFFLINE || link == LinkState.MAC_OFFLINE)
    val ring = remember(marks) { marks.map { HourMark(it.hour, it.id, it.title) } }

    val panes = remember { Panes() }
    val deeds = rememberDeeds(vm, panes, state.settings, days)
    val you = rememberYourDeeds(vm, panes, state.settings.companionFeatureEnabled, companion)
    val scope = rememberCoroutineScope()
    val turned = remember { TurnedHour(scope) { vm.scrubOrbit(it) } }
    turned.held = state.settings.manualHour
    DisposableEffect(turned) { onDispose { turned.drop() } }
    var story by remember { mutableStateOf<DayMark?>(null) }
    var chosenTask by rememberSaveable { mutableStateOf<String?>(null) }

    val space = LocalShellSpace.current
    val larger = (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxSize().looksOutside(outside)) {
        val room = maxHeight - space.fieldTop
        val cardHeight = cardHeight(room, larger)
        val fits = Fits(room, cardHeight)
        val bead: @Composable (Dp) -> Unit = { side ->
            val hour = turned.hour
            val line = if (hour != null) Words.sayShift(((hour - orbit.liveHour) * HourMs).toLong()) else page.her.sky?.let(Words::sayPlace)
            Bead(
                side, BeadWords(Words.sayDateLine(now, zone), hour ?: orbit.liveHour, line), orbit, ring, glass, { chrome.value },
                onTurn = {
                    turned.turn(it)
                    clock.hurry(250)
                },
                onHome = turned::home, onMark = { mark -> story = marks.find { it.id == mark?.id } }, onTalk = { deeds.talk(null) }, onSpeak = { vm.setVoiceActive(true) },
                onSky = if (hour == null && line != null) ({ panes.open(Pane.SKY) }) else null,
            )
        }
        val below: @Composable () -> Unit = {
            if (fits.words) {
                Arrives(0, chrome) {
                    HerWordsPane(
                        remember(page.her.feeling, page.her.undertone) { herWords(page.her.feeling, page.her.undertone) }, story, turned.isTurned, isLate(page.isRead),
                        panes.herWords, menu = { moodMenu(panes, panes.herWords, deeds) }, onWhy = { panes.open(Pane.MOOD, panes.herWords) },
                        onStory = { told -> told.door?.tab?.let { deeds.openDays(it, null) } ?: deeds.openTask(state.work.tasks.find { it.ref == told.source }) }, onAgain = vm::refresh,
                        nothing = if (isBare) Words.nothingYet(link) else null,
                        onWay = if (isBare && !knowsTheWay) ({ vm.openHouse(HousePage.RELAY) }) else null,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (fits.bar) {
                Arrives(1, chrome) {
                    val task = page.tasks.find { it.ref.raw == chosenTask } ?: page.tasks.firstOrNull()
                    WorkBar(task, page.tasks, now, deeds.openTask, { chosenTask = it.ref.raw })
                }
                Spacer(Modifier.height(10.dp))
            }
            if (isBare) Spacer(Modifier.height(cardHeight + 25.dp)) else Arrives(2, chrome) { Cards(page, cardHeight, panes, deeds) }
        }
        val whole = Modifier.fillMaxSize().padding(bottom = space.fieldTop)
        if (!fits.bead && maxWidth > 560.dp) Row(whole, verticalAlignment = Alignment.CenterVertically) {
            BeadRoom(Modifier.weight(0.4f).fillMaxHeight(), bead)
            Column(Modifier.weight(0.6f).fadesAtItsSides()) { below() }
        } else Column(whole) {
            if (fits.bead) BeadRoom(Modifier.weight(1f), bead) else Spacer(Modifier.weight(1f))
            below()
        }
        Arrives(3, chrome, Modifier.padding(start = 9.dp)) {
            SkySign(page.her.sky?.warnings?.firstOrNull(), held.line, panes.placeOf(Pane.SKY), { panes.open(Pane.SKY) })
        }
    }
    OpenPane(page, panes, held, astronomy, deeds, you)
}

/** Whatever leads away from the page closes its pane first. */
@Composable
private fun rememberDeeds(vm: KinViewModel, panes: Panes, settings: SettingsState, days: (AlmanacTab) -> Unit): PageDeeds {
    val current by rememberUpdatedState(settings)
    val turnTo by rememberUpdatedState(days)
    val notices = Notices.current
    return remember(vm, panes, notices) {
        PageDeeds(
            talk = {
                panes.close()
                vm.talk(it)
            },
            openTask = { task ->
                panes.close()
                vm.selectTask(task?.ref?.raw)
                vm.selectTab(KinTab.STUDIO)
            },
            openDays = { tab, on ->
                panes.close()
                turnTo(tab)
                on?.start?.let { vm.selectDate(dayOf(it, ZoneId.systemDefault())) }
            },
            openHouse = {
                panes.close()
                vm.openHouse(it)
            },
            finish = { item ->
                vm.days.finish(item, true)
                notices.offer("已完成") { vm.days.finish(item, false) }
            },
            letGo = { vm.days.letGo(it.ref) },
            release = { thing ->
                val before = current
                panes.close()
                vm.saveSettings(before.without(setOf(thing)))
                notices.offer("跟着外面走了") { vm.saveSettings(before) }
            },
            notToday = { vm.now.notToday(it) }, readHealth = { vm.now.readHealth() },
        )
    }
}

@Composable
private fun rememberYourDeeds(vm: KinViewModel, panes: Panes, isWatchWanted: Boolean, companion: () -> Unit): YouDeeds {
    val watch by vm.companionState.collectAsStateWithLifecycle()
    val hasWatch = isWatchWanted && (watch.running || watch.liveHrBpm != null)
    val goThere by rememberUpdatedState(companion)
    return remember(vm, panes, hasWatch) {
        val openWatch = {
            panes.close()
            goThere()
        }
        YouDeeds(
            correct = { axis, band, note -> vm.now.correct(axis, band, note) }, takeBack = { vm.now.takeBack(it) }, notToday = { vm.now.notToday(it) },
            openWatch = if (hasWatch) openWatch else null,
        )
    }
}

/** A part of the page: it comes in its turn, and goes with everything else when a pane or the conversation needs the room. */
@Composable
private fun Arrives(order: Int, chrome: State<Float>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val coming = comesIn(order)
    Fades({ chrome.value * coming() }, modifier) { content() }
}

@Composable
private fun isLate(isRead: Boolean): Boolean {
    var late by remember { mutableStateOf(false) }
    val known by rememberUpdatedState(isRead)
    LaunchedEffect(isRead) {
        late = false
        delay(PatienceMs)
        late = !known
    }
    return late && !isRead
}

/** Beside the bead there is no edge of the screen for the row of cards to go behind. */
private fun Modifier.fadesAtItsSides(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val edge = 14.dp.toPx() / size.width
    val soft = Brush.horizontalGradient(0f to Color.Transparent, edge to Color.Black, 1f - edge to Color.Black, 1f to Color.Transparent)
    onDrawWithContent {
        drawContent()
        drawRect(soft, blendMode = BlendMode.DstIn)
    }
}

/** What there is room for on a low screen, by its weight: the instruments, then the work, then her words, and the bead above them all. */
private class Fits(room: Dp, cards: Dp) {
    private val left = room - cards - 25.dp
    val bar = left >= 66.dp
    val words = left >= 154.dp
    val bead = left >= 280.dp
}

/** The instruments take a little less where there is little height, and grow with the words in them. */
private fun cardHeight(room: Dp, larger: Float): Dp = (if (room < 620.dp) 154.dp else 164.dp) * (1f + larger * 0.5f)

/** The bead is as large as the room between the head of the page and her words allows; ring and marks need nine tenths of its square. */
@Composable
private fun BeadRoom(modifier: Modifier, bead: @Composable (side: Dp) -> Unit) {
    // Snow lies on the pane below: it needs a little air.
    BoxWithConstraints(modifier.fillMaxWidth().padding(bottom = 8.dp), Alignment.Center) { bead(minOf(maxWidth * 1.1f, maxHeight * 1.1f, 600.dp)) }
}
