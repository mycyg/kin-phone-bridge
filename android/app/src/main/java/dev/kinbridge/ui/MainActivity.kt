package dev.kinbridge.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.LinkState
import dev.kinbridge.service.CompanionForegroundService
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.screens.*
import dev.kinbridge.ui.theme.*
import java.time.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val kin by viewModels<KinViewModel>()
    private var startCompanionAfterGrant = false
    private val runtime = registerForActivityResult(RequestMultiplePermissions()) {
        kin.refreshPermissions()
        if (startCompanionAfterGrant && kin.state.value.settings.companionFeatureEnabled &&
            HyperOsPermissions.check(this).bluetooth) {
            CompanionForegroundService.start(this)
        }
        startCompanionAfterGrant = false
    }
    private fun askRuntime(startCompanion: Boolean) {
        startCompanionAfterGrant = startCompanion
        val list = if (Build.VERSION.SDK_INT < 31) HyperOsPermissions.foregroundLocationPermissions(LocationMode.FINE)
            else HyperOsPermissions.requiredRuntimePermissions()
        runtime.launch(list)
    }
    private val location = registerForActivityResult(RequestMultiplePermissions()) { kin.refreshPermissions() }
    private val background = registerForActivityResult(RequestPermission()) { kin.refreshPermissions() }
    private val mic = registerForActivityResult(RequestPermission()) {
        if (it && kin.state.value.dialogue.voiceActive) kin.recordVoice(true)
        else if (!it) kin.microphoneDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) kin.handleIntent(intent)
        val permissions = PermissionActions(
            runtime = { askRuntime(false) },
            connect = { askRuntime(true) },
            location = { if (it != LocationMode.OFF) location.launch(HyperOsPermissions.foregroundLocationPermissions(it)) },
            background = {
                if (HyperOsPermissions.canRequestBackgroundLocation(this)) {
                    if (Build.VERSION.SDK_INT >= 30) OemIntents.openAppDetails(this)
                    else background.launch(HyperOsPermissions.backgroundLocationPermission())
                }
            },
            microphone = { mic.launch(Manifest.permission.RECORD_AUDIO) },
        )
        setContent { KinBridgeRoot(kin, permissions) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        kin.handleIntent(intent)
    }
    override fun onStart() { super.onStart(); kin.onForeground() }
    override fun onResume() { super.onResume(); kin.refreshPermissions() }
    override fun onStop() { kin.onBackground(); super.onStop() }
}

@Composable
private fun KinBridgeRoot(vm: KinViewModel, permissions: PermissionActions) {
    // Observe the onStop wipe even after the activity has left STARTED.
    val state by vm.state.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val settings = state.settings
    val a = state.presence.ambient
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60000 - System.currentTimeMillis() % 60000)
            value = System.currentTimeMillis()
        }
    }
    val zone = remember(now) { ZoneId.systemDefault() }
    val calendar = state.selectedTab == KinTab.ALMANAC && state.almanac.subTab == AlmanacTab.DAYS
    val date = if (calendar) state.almanac.selectedDate else Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val place = a.takeIf { settings.followLocation }
    val astronomy = remember(place?.lat, place?.lon, zone, date, now) {
        val local = Instant.ofEpochMilli(now).atZone(zone)
        val ms = date.atTime(local.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
        val meridian = local.offset.totalSeconds / 240.0
        OfflineAstronomy.computeAstronomy(place?.lat ?: 0.0, place?.lon ?: (if (meridian > 180) meridian - 360 else meridian), zone, ms)
    }
    val hour = state.presence.dayTimeline.scrubHour ?: settings.manualHour
    val projection = remember(astronomy, hour) { buildSkyAndMoon(astronomy, zone, hour) }
    val slug = if (settings.followWeather) a.weatherSlug else settings.manualWeatherSlug
    val weather = remember(slug) { WeatherCatalog.weatherOf(slug) }
    val scene = settings.sceneId
    val look = remember(scene, projection, weather) { scene.lookAt(projection.sky, projection.localHour.toDouble(), weather) }
    val colors = remember(look, settings.colourConfig, projection, weather) {
        ContrastFloors.apply(OklchColorMath.resolvePalette(PaletteParts(look.ui ?: SeasonPalettes.of(scene.season)),
            settings.colourConfig), projection.sky.altDeg.toFloat(), weather).toLivingGlassColors()
    }
    val rim = computeRimAngleDeg(look.sunPos.x.toFloat(), look.sunPos.y.toFloat())
    val presence = state.selectedTab == KinTab.PRESENCE
    val clock = rememberSceneFrameClock(when {
        settings.reducedMotion -> SceneCadence.STILL
        presence -> SceneCadence.PRESENCE
        else -> SceneCadence.READING
    })
    val glass = rememberGlassSceneState()
    val notices = remember { ToastHostState() }
    val haptics = rememberLivingGlassHaptics()
    var outside by remember(state.selectedTab) { mutableStateOf(false) }
    val chrome = animateFloatAsState(if (outside) 0f else 1f, label = "看看外面")
    var menu by remember { mutableStateOf<Int?>(null) }
    var setting by remember { mutableStateOf<SettingPage?>(null) }
    val tabs = listOf(DockItem("此刻", GlassIcons.Presence), DockItem("日历册", GlassIcons.Almanac),
        DockItem("工作室", GlassIcons.Studio, state.studio.pendingApprovals.isNotEmpty() ||
            state.studio.tasks.any { it.approvals.isNotEmpty() }), DockItem("设置", GlassIcons.Settings))
    fun jump(page: SettingPage) {
        if (page == SettingPage.COMPANION && !settings.companionFeatureEnabled) return
        setting = page
        vm.selectTab(KinTab.SETTINGS)
    }
    fun days(tab: AlmanacTab) { vm.selectAlmanacTab(tab); vm.selectTab(KinTab.ALMANAC) }
    LaunchedEffect(vm) { vm.feedback.collect { notices.show(it) } }
    LaunchedEffect(state.error) { state.error?.let { notices.show(it); vm.clearError() } }
    val failure = state.dialogue.outboxFailures.firstOrNull()
    LaunchedEffect(failure?.clientRequestId) { if (failure != null) notices.show("没送到，再试一次") }
    LivingGlassTheme(colors, surfaceMode = settings.surfaceMode) {
        CompositionLocalProvider(Permissions provides permissions, Notices provides notices, Rim provides rim) {
            LivingSceneBackdrop(scene = scene, look = look, plates = vm.scenePlateManager, clock = clock,
                moon = projection.moon, glass = glass, colors = colors, modifier = Modifier.fillMaxSize(),
                canFetchPlates = state.connectivity.linkState == LinkState.ONLINE &&
                    (!state.connectivity.isMetered || !settings.meterSaveMode) && settings.baseUrl.isNotBlank()) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                        Column(Modifier.graphicsLayer { alpha = chrome.value }.align(Alignment.CenterHorizontally)) {
                            if (state.connectivity.linkState != LinkState.ONLINE)
                                Chip(state.connectivity.linkState.label) {
                                    if (settings.baseUrl.isBlank()) jump(SettingPage.RELAY) else vm.refresh()
                                }
                            if (failure != null) LivingGlassButton("没送到，再试一次",
                                { vm.retryOutbox(failure.clientRequestId) }, icon = GlassIcons.Refresh)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = if (presence) 62.dp else 8.dp)) {
                            when (state.selectedTab) {
                                KinTab.PRESENCE -> PresenceScreen(state, vm, astronomy, projection, glass, clock,
                                    chrome, outside, { outside = it }, ::days, { jump(SettingPage.COMPANION) })
                                KinTab.ALMANAC -> AlmanacScreen(state, vm, astronomy, projection, clock)
                                KinTab.STUDIO -> StudioScreen(state.studio, vm)
                                KinTab.SETTINGS -> SettingsScreen(state, vm, setting) { setting = it }
                            }
                        }
                        LivingGlassDock(tabs, state.selectedTab.ordinal, { vm.selectTab(KinTab.entries[it]) },
                            Modifier.fillMaxWidth().padding(bottom = 6.dp).graphicsLayer { alpha = chrome.value },
                            posture = if (presence) DockPosture.LINE else DockPosture.BEAD,
                            onLongPress = { menu = it }, onBeadClick = { vm.setDetent(DialogueDetent.HALF) },
                            beadLabel = "和 Kin 聊聊", approvalLabel = "等你点头", rimAngleDeg = rim, haptics = haptics)
                    }
                    DialogueSheet(state, vm, chrome)
                    LivingGlassToastHost(notices, Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = chrome.value }, rim)
                }
                val shortcuts = listOf(
                    listOf(MenuItem("chat", "和 Kin 聊聊"), MenuItem("voice", "语音陪伴"), MenuItem("mist", "悄悄话")),
                    AlmanacTab.entries.map { MenuItem(it.name, almanacTitles[it.ordinal]) },
                    listOf(MenuItem("rail", "任务列表"), MenuItem("ask", "等你点头")),
                    visibleSettingPages(settings.companionFeatureEnabled).map { MenuItem(it.name, it.label) })
                val roots = tabs.mapIndexed { i, tab -> MenuItem("tab$i", tab.label, tab.icon, children = shortcuts[i]) }
                LivingGlassMenuSheet(menu != null, roots.sortedByDescending { it.id == "tab$menu" }, { item ->
                    menu = null
                    when (item.id) {
                        "chat" -> vm.setDetent(DialogueDetent.HALF)
                        "voice" -> vm.setVoiceActive(true)
                        "mist" -> vm.openShutter()
                        "rail", "ask" -> {
                            vm.selectTask(if (item.id == "ask") state.studio.pendingApprovals.firstOrNull()?.taskId else null)
                            vm.selectTab(KinTab.STUDIO)
                        }
                        else -> AlmanacTab.entries.find { it.name == item.id }?.let(::days)
                            ?: jump(SettingPage.valueOf(item.id))
                    }
                }, { menu = null }, title = "快速前往", rimAngleDeg = rim, backLabel = "返回", paneLabel = "快捷菜单")
            }
        }
    }
}
