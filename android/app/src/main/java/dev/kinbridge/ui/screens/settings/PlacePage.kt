package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.SkyNow
import dev.kinbridge.ui.SkyWarning
import dev.kinbridge.ui.WarningColour
import dev.kinbridge.ui.Where
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.Held
import dev.kinbridge.ui.actions.LookChange
import dev.kinbridge.ui.art.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.ColourWay
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SeasonPalettes
import dev.kinbridge.ui.theme.WeatherCatalog
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.ui.theme.labelZh
import dev.kinbridge.ui.theme.slugToWeather35
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val Season.label: String
    get() = when (this) {
        Season.SPRING -> "春天"
        Season.SUMMER -> "夏天"
        Season.AUTUMN -> "秋天"
        Season.WINTER -> "冬天"
    }

private const val OpeningMs = 1000

/** 景和天气: where the window looks out, at what hour, in what weather. */
@Composable
internal fun PlacePage(s: SettingsState, sky: SkyNow?, vm: KinViewModel, back: () -> Unit) {
    val now = LocalMinute.current
    val astronomy = rememberHere(sky.takeIf { s.followLocation }, now)
    val notices = Notices.current
    /** The colour a place is known by, at every hour and wherever one is. */
    fun wear(scene: SceneId) {
        val before = s.colourConfig
        fun keep(colour: ColourConfig) = vm.saveSettings(vm.state.value.settings.copy(colourConfig = colour))
        val known = SeasonPalettes.of(scene.season)
        keep(OklchColorMath.fromColors(known.lum, known.depth, before).copy(way = ColourWay.OWN, light = true))
        notices.offer("已更新") { keep(before) }
    }
    HousePane(
        HousePage.PLACE.label, back,
        menu = { listOf(MenuItem("同步到电脑", GlassIcons.Outside) { vm.house.setLook(s.asLook()) }) },
    ) {
        Where(s, sky, now, vm)
        SixPlaces(s.sceneId, Modifier.foundAs(Find.PLACES).padding(top = 14.dp), ::wear) { vm.saveSettings(s.copy(sceneId = it)) }
        SwitchLine(
            "节省移动流量", s.meterSaveMode, { vm.saveSettings(s.copy(meterSaveMode = it)) }, Modifier.padding(top = 8.dp, bottom = 6.dp).foundAs(Find.TRAFFIC),
            note = "仅通过 Wi-Fi 下载新场景",
        )
        BelowTheFold {
            Part(Modifier.foundAs(Find.HOUR)) { Hour(s, sky, astronomy, now, vm) }
            Part(Modifier.foundAs(Find.WEATHER)) { WeatherLine(s, sky, vm) }
            Part(Modifier.foundAs(Find.SERVICE).showsWhatOpens()) { WeatherService(s.weather, vm) }
        }
    }
}

/** What the phone shows now, for the computer to show too. */
private fun SettingsState.asLook() = LookChange(
    scene = sceneId.slug, followDate = false, hour = Held(manualHour), weather = Held(manualWeatherSlug.slug.takeUnless { followWeather }),
)

/** The sky over the place she tells of, or over the one this phone's clock belongs to. */
@Composable
internal fun rememberHere(sky: SkyNow?, now: Long): AstronomySnapshot {
    val zone = remember(now) { ZoneId.systemDefault() }
    return remember(sky?.lat, sky?.lon, zone, now / 600_000L) {
        val where = Where.of(sky, zone, now)
        OfflineAstronomy.computeAstronomy(where.lat, where.lon, zone, now)
    }
}

/** Where the two of you are, how it is there, and what the sky warns of. */
@Composable
private fun Where(s: SettingsState, sky: SkyNow?, now: Long, vm: KinViewModel) {
    val place = listOfNotNull(sky?.place, sky?.near).distinct().joinToString("，")
    Column(Modifier.fillMaxWidth().foundAs(Find.WHERE)) {
        if (sky != null && place.isNotEmpty()) Line(
            place, note = listOfNotNull(Words.saySky(sky.weatherName, sky.temp), "上次更新".takeIf { sky.old }).joinToString("，"),
        )
        sky?.warnings?.forEach { WarningLine(it, now) }
        SwitchLine(
            "按当前位置计算日出日落", s.followLocation, { vm.saveSettings(s.copy(followLocation = it)) },
            note = if (s.followLocation) null else "当前按时区估算",
        )
        Hair()
    }
}

@Composable
private fun WarningLine(warning: SkyWarning, now: Long) {
    val colour = when (warning.colour) {
        WarningColour.BLUE, null -> glassColors.info
        WarningColour.YELLOW, WarningColour.ORANGE -> glassColors.warn
        WarningColour.RED -> glassColors.danger
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(11.dp)) {
        Spacer(Modifier.padding(top = 6.dp).size(7.dp).drawBehind { drawCircle(colour) })
        Words(listOfNotNull(warning.text, Words.warningUntil(warning, now)).joinToString("，"), style = lineNote)
    }
}

/** Six windows onto six places. A touch walks into one; held, a place can also give only its colour. */
@Composable
private fun SixPlaces(chosen: SceneId, modifier: Modifier = Modifier, wear: (SceneId) -> Unit, choose: (SceneId) -> Unit) {
    val haptics = rememberLivingGlassHaptics()
    // The one that opens lies over its neighbours.
    var opened by remember { mutableStateOf<SceneId?>(null) }
    Column(modifier.selectableGroup(), Arrangement.spacedBy(14.dp)) {
        SceneId.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().zIndex(if (opened in pair) 1f else 0f), Arrangement.spacedBy(12.dp)) {
                pair.forEach { scene ->
                    PlaceWindow(scene, scene == chosen, Modifier.weight(1f).zIndex(if (scene == opened) 1f else 0f), { wear(scene) }) {
                        if (scene != chosen) haptics.click()
                        opened = scene
                        choose(scene)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceWindow(scene: SceneId, isChosen: Boolean, modifier: Modifier, onWear: () -> Unit, onChoose: () -> Unit) {
    val colors = glassColors
    val light = animateFloatAsState(if (isChosen) 1f else 0f, movesBy(LivingMotion.Lens), label = "chosen")
    val shape = RoundedCornerShape(20.dp)
    val opening = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    fun walkIn() {
        if (!isChosen && !isReduced) scope.launch {
            opening.snapTo(0f)
            opening.animateTo(1f, tween(OpeningMs, easing = LinearOutSlowInEasing))
        }
        onChoose()
    }
    Column(
        modifier
            .holdsMenu(scene.labelZh) { listOf(MenuItem("选择场景", GlassIcons.Outside, isEnabled = !isChosen, act = ::walkIn), MenuItem("应用场景配色", act = onWear)) }
            .selectable(isChosen, role = Role.RadioButton, interactionSource = null, indication = remember(colors.lum) { GlassIndication(colors.lum, 20.dp) }, onClick = ::walkIn),
        Arrangement.spacedBy(2.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
            Box(Modifier.fillMaxSize().ringOfLight(20.dp) { light.value }.clip(shape)) {
                PlacePicture(scene, Modifier.fillMaxSize().graphicsLayer { alpha = 0.82f + 0.18f * light.value })
            }
            if (opening.isRunning) PlacePicture(
                scene,
                Modifier.fillMaxSize().graphicsLayer {
                    // It grows out of its frame and is gone where the place itself takes over.
                    val scale = 1f + 1.1f * opening.value
                    scaleX = scale
                    scaleY = scale
                    alpha = 0.92f * (1f - smoothBetween(0.3f, 1f, opening.value))
                    clip = true
                    this.shape = shape
                },
            )
        }
        Words(scene.labelZh, Modifier.padding(start = 3.dp, top = 6.dp), lineName, lines = 1)
        Words(scene.season.label, Modifier.padding(start = 3.dp, bottom = 4.dp), lineNote, colors.ink2, lines = 1)
    }
}

/** A line around a picture; when it is the chosen one, a ring of light that shines a little. [light] is read while drawing. */
@Composable
internal fun Modifier.ringOfLight(radius: Dp, light: () -> Float): Modifier {
    val colors = glassColors
    return drawWithCache {
        val corner = radius.toPx()
        // Many wide faint lines, so that none of them can be seen.
        val halo = Array(12) { Stroke((3f + it * 1.9f).dp.toPx()) }
        val ring = Stroke(2.5.dp.toPx())
        val hair = Stroke(1.dp.toPx())
        onDrawWithContent {
            val shown = light().coerceIn(0f, 1f)
            if (shown > 0.01f) halo.forEach { drawRoundRect(colors.lum, cornerRadius = CornerRadius(corner), alpha = 0.045f * shown, style = it) }
            drawContent()
            val inset = hair.width / 2f
            drawRoundRect(
                colors.spec, Offset(inset, inset), Size(size.width - hair.width, size.height - hair.width), CornerRadius(corner - inset), hair, 0.34f * (1f - shown),
            )
            if (shown > 0.01f) drawRoundRect(colors.lum, cornerRadius = CornerRadius(corner), alpha = shown, style = ring)
        }
    }
}

/** The hour outside: the clock's own, or one that is held. */
@Composable
private fun Hour(s: SettingsState, sky: SkyNow?, astronomy: AstronomySnapshot, now: Long, vm: KinViewModel) {
    val zone = remember(now) { ZoneId.systemDefault() }
    val clock = remember(now, zone) { Instant.ofEpochMilli(now).atZone(zone).toLocalTime().toSecondOfDay() / 3600f }
    val slug = if (s.followWeather) sky?.weather else s.manualWeatherSlug
    val weather = remember(slug) { slug?.let(WeatherCatalog::weatherOf) }
    val day = rememberDayLight(astronomy, s.sceneId, weather, zone)
    // What was kept before the finger came, in case the page takes it away again.
    var kept by remember { mutableStateOf<Float?>(s.manualHour) }
    var isTouched by remember { mutableStateOf(false) }
    LaunchedEffect(s.manualHour, isTouched) { if (!isTouched) kept = s.manualHour }
    val hour = s.manualHour ?: clock
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current

    /** Time runs back to now, and the light with it. */
    fun goHome() {
        val from = s.manualHour ?: return
        scope.launch {
            if (!isReduced) for (step in 1..10) {
                vm.previewHour(from + (clock - from) * smooth(step / 10f))
                delay(46)
            }
            vm.saveSettings(vm.state.value.settings.copy(manualHour = null))
        }
    }
    Moment(
        "时间模拟", Words.sayHour(hour), airOf(hour, day?.sunHeightAt(hour * 60f) ?: 0f) + if (s.manualHour == null) "，跟随当前时间" else "，已固定",
        key = { Arrives(s.manualHour != null) { LivingGlassButton("恢复当前时间", ::goHome) } },
    )
    HourBand(
        day, hour, s.manualHour != null,
        onLive = { live ->
            isTouched = live >= 0f
            if (live >= 0f) vm.previewHour(live) else vm.saveSettings(vm.state.value.settings.copy(manualHour = kept))
        },
        onDone = {
            isTouched = false
            vm.saveSettings(vm.state.value.settings.copy(manualHour = it))
        },
        modifier = Modifier.padding(top = 14.dp),
    )
    MoonLine(astronomy, Modifier.padding(top = 12.dp))
}

/** A key that is only there while there is something to do; it comes from the side it stands on. */
@Composable
internal fun Arrives(isThere: Boolean, content: @Composable () -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        isThere,
        enter = if (isReduced) fadeIn(LivingMotion.hush()) else fadeIn(tween(180)) + slideInHorizontally(tween(260)) { it / 5 },
        exit = fadeOut(tween(LivingMotion.LeaveMs)),
    ) { content() }
}

/** The weather outside the window: the real one, or one that stays. */
@Composable
private fun WeatherLine(s: SettingsState, sky: SkyNow?, vm: KinViewModel) {
    val menus = LocalMenus.current
    val latest by rememberUpdatedState(s)
    val shown = if (s.followWeather) null else s.manualWeatherSlug
    fun hold(weather: WeatherSlug?) =
        vm.saveSettings(if (weather == null) latest.copy(followWeather = true) else latest.copy(followWeather = false, manualWeatherSlug = weather))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        LineWords("模拟天气", if (shown == null) null else "仅影响画面效果，气象预警保持实时", Modifier.weight(1f))
        Arrives(shown != null) { RoundKey(GlassIcons.Undo, "跟随实时天气", { hold(null) }) }
        LivingGlassButton(
            { menus.open("模拟天气", hint = "搜索天气") { weatherLines(if (latest.followWeather) null else latest.manualWeatherSlug, sky?.weather, ::hold) } },
            Modifier.heightIn(min = 48.dp),
        ) {
            GlassIcon((shown ?: sky?.weather).sign, glassColors.ink, 19.dp)
            Spacer(Modifier.size(9.dp))
            Words(shown?.let(::slugToWeather35) ?: "跟随实时天气", style = lineName, lines = 1)
        }
    }
}
