package dev.kinbridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.screens.*
import dev.kinbridge.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.delay

/** The whole app: the place, the page over it, and the shell that is always there. */
@Composable
internal fun KinRoot(vm: KinViewModel, permissions: PermissionActions) {
    // Observe the onStop wipe even after the activity has left STARTED.
    val state by vm.state.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val settings = state.settings
    val now = minuteOfTheClock()
    val zone = remember(now) { ZoneId.systemDefault() }
    val told = state.presence.ambient.takeIf { settings.followLocation }
    val where = remember(told?.lat, told?.lon, zone) { Where.of(told?.lat, told?.lon, zone, now) }
    val astronomy = rememberAstronomy(state, where, zone, now)
    val scene = settings.sceneId
    val hour = state.presence.dayTimeline.scrubHour ?: settings.manualHour
    val seasonLight = remember(scene, zone, astronomy.date, astronomy.latitude, astronomy.longitude) { SeasonLight.of(scene.season, astronomy, zone) }
    val projection = remember(astronomy, hour, seasonLight) { buildSkyAndMoon(astronomy, zone, hour).litBy(seasonLight) }
    val slug = if (settings.followWeather) state.presence.ambient.weatherSlug else settings.manualWeatherSlug
    val weather = remember(slug) { WeatherCatalog.weatherOf(slug) }
    val look = remember(scene, projection, weather) { scene.lookAt(projection.sky, projection.localHour.toDouble(), weather) }
    val colors = remember(look, settings.colourConfig, projection, weather) {
        val palette = OklchColorMath.resolvePalette(PaletteParts(look.ui ?: SeasonPalettes.of(scene.season)), settings.colourConfig)
        ContrastFloors.apply(palette, projection.sky.altDeg.toFloat(), weather).toLivingGlassColors()
    }
    val isPresence = state.selectedTab == KinTab.PRESENCE
    val clock = rememberSceneFrameClock(
        when {
            settings.reducedMotion -> SceneCadence.STILL
            isPresence -> SceneCadence.PRESENCE
            else -> SceneCadence.READING
        },
    )
    val glass = rememberGlassSceneState()
    SideEffect { glass.isBehindAPage = !isPresence }

    LivingGlassTheme(colors, typography = rememberLivingGlassTypography(settings.fontPack), surfaceMode = settings.surfaceMode) {
        CompositionLocalProvider(
            Permissions provides permissions, Notices provides remember { ToastHostState() }, LocalMenus provides remember { MenuState() },
            LocalSheets provides remember { SheetStack() }, LocalShellState provides remember { ShellState() }, LocalGlassScene provides glass,
            LocalPlaceNow provides PlaceNow(scene, weather, daylightAt(projection.sky.altDeg), where.isKnown), LocalShellSpace provides rememberShellSpace(),
            LocalRimAngle provides computeRimAngleDeg(look.sunPos.x.toFloat(), look.sunPos.y.toFloat()),
            LocalReducedMotion provides (settings.reducedMotion || clock.isReducedMotion),
        ) {
            LivingSceneBackdrop(
                scene = scene, look = look, plates = vm.scenePlateManager, clock = clock, moon = projection.moon, glass = glass, colors = colors,
                modifier = Modifier.fillMaxSize(),
                canFetchPlates = state.connectivity.linkState == LinkState.ONLINE &&
                    (!state.connectivity.isMetered || !settings.meterSaveMode) && settings.baseUrl.isNotBlank(),
            ) { Shell(state, vm, astronomy, projection, glass, clock) }
        }
    }
}

/** The page, the conversation, the dock, and what comes over them. */
@Composable
private fun BoxScope.Shell(
    state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot, projection: SkyProjection, glass: GlassSceneState, clock: SceneFrameClock,
) {
    val menus = LocalMenus.current
    val sheets = LocalSheets.current
    val shell = LocalShellState.current
    val space = LocalShellSpace.current
    val isPresence = state.selectedTab == KinTab.PRESENCE
    var isOutside by remember(state.selectedTab) { mutableStateOf(false) }
    var staysOutside by remember(state.selectedTab) { mutableStateOf(false) }
    val chrome = animateFloatAsState(if (isOutside || staysOutside) 0f else 1f, movesBy(tween(260)), label = "outside")
    LaunchedEffect(isOutside, staysOutside) { clock.hurry(400) }
    var menuDepth by remember { mutableFloatStateOf(0f) }
    // A menu is lighter than a sheet, and what lies behind it steps back less.
    val above = remember(sheets) { { max(sheets.depth, menuDepth * 0.7f) } }
    val depth = remember(above, shell) { { max(above(), shell.talk) } }
    val ways = remember(vm, shell, menus) { Ways(vm, shell, menus) { staysOutside = true } }
    val trip = rememberBeadTrip(isAway = !isPresence, glass, clock)
    Tells(state, vm)

    val isCovered = sheets.isOpen || menus.menu != null
    BackHandler(!isPresence) { vm.selectTab(KinTab.PRESENCE) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(shellSides()).then(if (isCovered) Modifier.clearAndSetSemantics { } else Modifier)) {
        Column(Modifier.fillMaxSize().padding(top = space.head + 6.dp)) {
            // The conversation says itself what keeps her from being heard.
            Fades({ chrome.value * (1f - shell.talk) }, Modifier.align(Alignment.CenterHorizontally)) { Trouble(state, vm, isPresence) }
            Page(state.selectedTab, depth, Modifier.weight(1f)) { tab ->
                when (tab) {
                    KinTab.PRESENCE -> PresenceScreen(
                        state, vm, astronomy, glass, clock, chrome, { isOutside = it }, ways::almanac, { vm.openHouse(HousePage.COMPANION) },
                    )
                    KinTab.ALMANAC -> AlmanacScreen(state, vm, astronomy, projection, clock)
                    KinTab.STUDIO -> StudioScreen(state.studio, state.work, state.connectivity.linkState, vm)
                    KinTab.SETTINGS -> SettingsScreen(state, vm)
                }
            }
        }
        // The dock and the field would show through the glass that comes to lie over them.
        val covered = { 1f - max(sheets.depth, menuDepth) }
        Fades({ chrome.value * (1f - shell.talk) * covered() }, Modifier.align(Alignment.BottomCenter)) {
            Foot(state, trip, { ways.select(it, isHere = it == state.selectedTab) }, { ways.openMenu(it, state) }, ways::write, ways::speak)
        }
        BeadFlight(trip, glass)
        Fades({ max(shell.talk, covered()) }, Modifier.stepsBack(above)) { DialogueSheet(state, vm, chrome, onFind = { ways.find(state) }) }
        if (staysOutside) Spacer(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { staysOutside = false } })
    }
    SheetHost(sheets, coveredBy = { menuDepth })
    MenuHost(menus) { menuDepth = it }
    val hasHead = !isCovered && (!isPresence || state.dialogue.detent == DialogueDetent.FULL)
    // It never comes to lie over the title of a page or of a pane, nor over the keys beside it.
    LivingGlassToastHost(
        Notices.current,
        Modifier.align(Alignment.TopCenter).windowInsetsPadding(shellSides()).offset {
            val high = (space.head + if (hasHead) 64.dp else 14.dp).roundToPx()
            val pane = sheets.top
            IntOffset(0, if (pane < high + 56.dp.toPx()) max(high, (pane + 72.dp.toPx()).roundToInt()) else high)
        },
    )
}

/** One page at a time. The old one goes before the new one has quite come, and each keeps the place it was scrolled to. */
@Composable
private fun Page(tab: KinTab, depth: () -> Float, modifier: Modifier, content: @Composable (KinTab) -> Unit) {
    val kept = rememberSaveableStateHolder()
    val isReduced = LocalReducedMotion.current
    val dockTop = LocalShellSpace.current.dockTop
    val shell = LocalShellState.current
    val before = remember { intArrayOf(tab.ordinal) }
    AnimatedContent(
        tab, modifier.fillMaxSize(), label = "page",
        transitionSpec = {
            // She needs a moment to get home; then there is something to say around her.
            val wait = if (targetState == KinTab.PRESENCE) 180 else 60
            val arrives = if (isReduced) fadeIn(LivingMotion.hush()) else fadeIn(tween(280, wait))
            arrives togetherWith fadeOut(tween(if (isReduced) LivingMotion.HushMs else LivingMotion.LeaveMs))
        },
    ) { page ->
        val isPresence = page == KinTab.PRESENCE
        val there = transition.animateFloat({ tween(260) }, label = "glass") { if (it == EnterExitState.Visible) 1f else 0f }
        val drift = transition.animateFloat({ LivingMotion.Sheet }, label = "drift") { if (it == EnterExitState.Visible) 1f else 0f }
        // The pages lie side by side in the order of the dock. Presence is the window behind them.
        val side = remember { if (isPresence) 0 else (page.ordinal - before[0]).sign }
        CompositionLocalProvider(LocalGlassShare provides remember(depth) { { there.value * (1f - depth()) } }, LocalPageArrival provides remember { PageArrival(side) }) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { if (!isReduced) translationX = side * (1f - drift.value) * 18.dp.toPx() }
                    .stepsBack(depth, shrinks = !isPresence && !isReduced)
                    .then(if (isPresence) Modifier else Modifier.dissolvesUnder(dockTop) { shell.pane }.padding(horizontal = 14.dp)),
            ) { kept.SaveableStateProvider(page) { content(page) } }
        }
    }
    SideEffect { before[0] = tab.ordinal }
}

/** What keeps her from being heard, in one quiet line, and only when it lasts. */
@Composable
private fun Trouble(state: KinUiState, vm: KinViewModel, isPresence: Boolean) {
    val link = state.connectivity.linkState
    val knowsTheWay = state.settings.baseUrl.isNotBlank()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Where the way is not known yet, the first page says so itself.
        ConnectionSign(if (link == LinkState.ONLINE || !knowsTheWay && isPresence) null else if (knowsTheWay) link.label else Words.wayUnknown, {
            if (knowsTheWay) vm.refresh() else vm.openHouse(HousePage.RELAY)
        })
        val unsent = state.dialogue.outboxFailures.firstOrNull()
        AnimatedVisibility(unsent != null) { Again({ unsent?.let { vm.retryOutbox(it.clientRequestId) } }, words = unsent?.lastError ?: "刚才那句没送到，再试一次") }
    }
}

/** The dock, and beside it her small bead on every page she is not herself on. */
@Composable
private fun Foot(
    state: KinUiState, trip: BeadTrip, onSelect: (KinTab) -> Unit, onHold: (KinTab) -> Unit, onTalk: () -> Unit, onSpeak: () -> Unit,
) {
    val space = LocalShellSpace.current
    val isBeside by remember { derivedStateOf { trip.share > 0.02f } }
    val unread by dev.kinbridge.service.AlertNotifications.unread.collectAsStateWithLifecycle()
    val signs = KinTab.entries.map { DockItem(it.title, signOf(it), when (it) {
        KinTab.STUDIO -> max(state.work.waiting, unread.count { key -> key != "dialogue" && key != "presence" })
        KinTab.PRESENCE -> if ("dialogue" in unread || "presence" in unread) 1 else 0
        else -> 0
    }) }
    Box(Modifier.padding(start = space.edge, end = space.edge, bottom = space.dockFoot).widthIn(max = ShellSpace.WidestDock).fillMaxWidth()) {
        LivingGlassDock(
            signs, state.selectedTab.ordinal, { onSelect(KinTab.entries[it]) }, { onHold(KinTab.entries[it]) },
            Modifier.layout { dock, room ->
                val width = room.maxWidth - (70.dp.toPx() * trip.share).roundToInt()
                val placed = dock.measure(room.copy(minWidth = width, maxWidth = width))
                layout(room.maxWidth, placed.height) { placed.place(0, 0) }
            },
            overPage = { trip.share },
        )
        if (isBeside) Fades({ smooth(trip.share) }, Modifier.align(Alignment.CenterEnd)) { SmallBead(onTalk, onSpeak, isHere = { trip.isBesideTheDock }) }
    }
}

/** What the app has to say about what was just done. */
@Composable
private fun Tells(state: KinUiState, vm: KinViewModel) {
    val notices = Notices.current
    val offered = remember { mutableMapOf<Long, Long>() }
    LaunchedEffect(vm) { vm.feedback.collect { notices.show(it) } }
    // The deed keeps the time; the message only stands as long as there is a way back.
    LaunchedEffect(state.offers) {
        val open = state.offers.filterNot { it.isOnTheSpot }
        val over = offered.keys - open.map { it.id }.toSet()
        over.forEach { id -> offered.remove(id)?.let(notices::dismiss) }
        open.filter { it.id !in offered }.forEach { offer -> offered[offer.id] = notices.offer(offer.text) { vm.takeBack(offer) } }
    }
    LaunchedEffect(state.error) {
        state.error?.let { trouble ->
            // The sign at the head of the page says it in its own time, and once is enough.
            if ((state.settings.baseUrl.isNotBlank() || state.housePage == HousePage.RELAY) &&
                LinkState.entries.none { it.label == trouble }) notices.show(trouble, ToastTone.WARN)
            vm.clearError()
        }
    }
}

@Composable
private fun minuteOfTheClock(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** The sky over the day one looks at: today, or the day that is open in the calendar. */
@Composable
private fun rememberAstronomy(state: KinUiState, where: Where, zone: ZoneId, now: Long): AstronomySnapshot {
    val isCalendar = state.selectedTab == KinTab.ALMANAC && state.almanac.subTab == AlmanacTab.DAYS
    val date = if (isCalendar) state.almanac.selectedDate else Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return remember(where, zone, date, now) {
        val moment = date.atTime(Instant.ofEpochMilli(now).atZone(zone).toLocalTime()).atZone(zone).toInstant().toEpochMilli()
        OfflineAstronomy.computeAstronomy(where.lat, where.lon, zone, moment)
    }
}
