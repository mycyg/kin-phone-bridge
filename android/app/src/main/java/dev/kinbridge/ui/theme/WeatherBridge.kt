package dev.kinbridge.ui.theme

import dev.kinbridge.ui.scene.*
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.Instant
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

private val weatherNames = listOf(
    "晴", "多云", "阴", "阵雨", "雷阵雨", "雷阵雨伴有冰雹",
    "小雨", "小到中雨", "中雨", "中到大雨", "大雨", "大到暴雨", "暴雨", "暴雨到大暴雨",
    "大暴雨", "大暴雨到特大暴雨", "特大暴雨", "冻雨", "雨夹雪", "阵雪", "小雪", "小到中雪",
    "中雪", "中到大雪", "大雪", "大到暴雪", "暴雪", "雾", "霾", "浮尘", "扬沙", "沙尘暴",
    "强沙尘暴", "雨", "雪",
)
private val byWeather35 = weatherNames.zip(WeatherSlug.entries).toMap()
fun weather35ToSlug(raw: String?): WeatherSlug =
    byWeather35[raw?.trim()] ?: WeatherSlug.fromSlug(raw.orEmpty().trim()) ?: WeatherSlug.CLEAR
fun slugToWeather35(slug: WeatherSlug): String = weatherNames[slug.ordinal]

private val scenes = mapOf(
    SceneId.SPRING_1 to ("蒲公英原野" to "柔光漫过新草，蒲公英的种子乘风远去。"),
    SceneId.SPRING_2 to ("樱色微风" to "樱花轻轻落下，树影里透着粉色的光。"),
    SceneId.SUMMER_1 to ("林中溪流" to "溪水流过树荫，叶隙间漏下点点日光。"),
    SceneId.SUMMER_2 to ("萤火夏夜" to "暮色沉进林间，萤火沿着水岸亮起。"),
    SceneId.AUTUMN_1 to ("银杏大道" to "金黄的银杏叶随风打转，落满长街。"),
    SceneId.WINTER_1 to ("冰封的湖" to "雪落在湖面上，冰层映着清冷的天光。"),
)
val SceneId.labelZh get() = scenes.getValue(this).first
val SceneId.descriptionZh get() = scenes.getValue(this).second
private val phases = listOf("新月", "蛾眉月", "上弦月", "盈凸月", "满月", "亏凸月", "下弦月", "残月")
val MoonPhaseSlug.labelZh get() = phases[ordinal]
fun sceneFromSlug(slug: String) = SceneId.entries.find { it.slug == slug.trim() } ?: SceneId.SUMMER_1
fun parseSurfaceMode(raw: String) = SurfaceMode.entries.find { it.name.equals(raw.trim(), true) } ?: SurfaceMode.CLEAR

data class SkyProjection(val sky: DaylightSky, val moon: MoonDisc, val orbit: BeadOrbit, val localHour: Float)

fun buildSkyAndMoon(astronomy: AstronomySnapshot, zoneId: ZoneId, hourOverride: Float? = null): SkyProjection {
    fun hour(ms: Long) = Instant.ofEpochMilli(ms).atZone(zoneId).toLocalTime().toSecondOfDay() / 3600f
    fun project(body: HorizontalCoords): ScreenPos {
        val alt = Math.toRadians(body.altDeg)
        return ScreenPos(.5 - .45 * sin(Math.toRadians(body.azDeg)) * cos(alt), .78 - .7 * sin(alt))
    }
    val a = astronomy
    val override = hourOverride?.takeIf { it.isFinite() }?.let { ((it % 24f) + 24f) % 24f }
    val ms = override?.let {
        a.date.atStartOfDay().plusSeconds((it * 3600).toLong()).atZone(zoneId).toInstant().toEpochMilli()
    } ?: a.nowMs
    val sun = if (override == null) a.sun else OfflineAstronomy.sunAt(ms, a.latitude, a.longitude)
    val moon = if (override == null) a.moon else OfflineAstronomy.moonAt(ms, a.latitude, a.longitude)
    val phase = if (override == null) a.moonPhase else OfflineAstronomy.moonPhase(ms)
    val lean = if (override == null) a.moonLeanRad else OfflineAstronomy.moonLean(ms, a.latitude, a.longitude)
    val position = project(moon)
    val span = if (a.sunriseMs != null && a.sunsetMs != null) SunSpan(a.sunriseMs, a.sunsetMs) else null
    val sky = DaylightSky(sun.altDeg, project(sun), moon.altDeg > OfflineAstronomy.MOON_HORIZON_DEG,
        position, phase.illuminationPct / 100, moon.altDeg, span, ms)
    val visibility = DaylightEngine.smoothstep(OfflineAstronomy.MOON_HORIZON_DEG, 5.0, moon.altDeg) *
        (1 - DaylightEngine.smoothstep(-6.0, 6.0, sun.altDeg))
    val disc = MoonDisc(position.x.toFloat(), position.y.toFloat(), sky.moonLit.toFloat(), lean.toFloat(), visibility.toFloat())
    val local = override ?: hour(ms)
    return SkyProjection(sky, disc, BeadOrbit(local, a.sunriseMs?.let(::hour), a.sunsetMs?.let(::hour), a.isPolarDay), local)
}

internal fun epochMillis(value: String?): Long? = value?.trim()?.let {
    it.toLongOrNull() ?: runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
}

fun formatCountdownZh(targetIsoOrMs: String?, nowMs: Long): String? {
    val target = epochMillis(targetIsoOrMs) ?: return null
    val seconds = (target - nowMs + 999) / 1000
    return when {
        seconds <= 0 -> "现在"
        seconds < 60 -> "${seconds}秒后"
        seconds < 3600 -> "${seconds / 60}分钟后"
        seconds < 86400 -> "${seconds / 3600}小时${seconds / 60 % 60}分钟后"
        else -> "${seconds / 86400}天${seconds / 3600 % 24}小时后"
    }
}

data class NextThinkItem(val kind: String, val label: String, val targetMs: Long, val countdown: String)
internal val thinkLabels = mapOf(
    "review" to "回顾", "daily" to "日常", "enrichment" to "充实自己",
    "preparation" to "准备", "contact" to "联系小光", "wander" to "漫游",
)
fun computeNextThinkItems(targets: Map<String, String?>, nowMs: Long): ImmutableList<NextThinkItem> =
    thinkLabels.mapNotNull { (kind, label) ->
        val ms = epochMillis(targets[kind]) ?: return@mapNotNull null
        NextThinkItem(kind, label, ms, formatCountdownZh(ms.toString(), nowMs)!!)
    }.sortedBy { it.targetMs }.toImmutableList()
