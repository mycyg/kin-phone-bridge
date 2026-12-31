package dev.kinbridge.ui.screens.settings

import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.AppUsageItemDto
import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.ForegroundAppDto
import dev.kinbridge.network.LocationStateDto
import dev.kinbridge.network.PhoneTelemetryDto
import dev.kinbridge.network.RecentUsageItemDto
import dev.kinbridge.network.UsageSummaryDto
import dev.kinbridge.ui.PermissionStatusSummary
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Rhythm
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.Trouble
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.ColourWay
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SecondColour
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.ui.theme.slugToWeather35
import dev.kinbridge.ui.validRelayConfig
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsWordsTest {
    private val zone: ZoneId = ZoneOffset.ofHours(8)
    private val now = Instant.parse("2026-12-30T06:20:00Z").toEpochMilli()

    /** What must never be read on a screen: code, moments of a machine, signs that stand for nothing. */
    private val raw = Regex("""[{}\[\]_]|\d{4}-\d\d-\d\d|\bnull\b|—|暂无|true|false|dev\.|com\.""")

    @Test fun everyPageStandsOnceInTheListAndOnlyTheCompanionStandsApart() {
        val listed = HouseGroup.entries.flatMap { it.pages.toList() }
        assertEquals(listed.size, listed.toSet().size)
        assertEquals(setOf(HousePage.COMPANION), HousePage.entries.toSet() - listed.toSet())
        assertEquals(HousePage.entries - HousePage.COMPANION, listed)
    }

    @Test fun whateverOneCouldLookForBeforeIsStillFound() {
        val before = mapOf(
            "VPS" to HousePage.RELAY, "HTTPS" to HousePage.RELAY, "Token" to HousePage.RELAY, "证书" to HousePage.RELAY, "指纹" to HousePage.RELAY, "JSON" to HousePage.RELAY,
            "主题" to HousePage.COLOUR, "配色" to HousePage.COLOUR, "玻璃" to HousePage.COLOUR, "动效" to HousePage.COLOUR, "桌面" to HousePage.COLOUR,
            "和风天气" to HousePage.PLACE, "场景" to HousePage.PLACE, "位置" to HousePage.PLACE, "流量" to HousePage.PLACE, "预警" to HousePage.PLACE,
            "同步" to HousePage.PRIVACY, "黑名单" to HousePage.PRIVACY, "应用" to HousePage.PRIVACY, "锁屏" to HousePage.PRIVACY, "上报" to HousePage.PRIVACY,
            "自启动" to HousePage.PHONE, "电池" to HousePage.PHONE, "后台" to HousePage.PHONE, "通知" to HousePage.PHONE, "冻结" to HousePage.HEALTH,
        )
        for ((word, page) in before) assertTrue(word, findsFor(word).any { it.page == page })
        assertEquals(Find.MISSING, findsFor("手机上的健康").first())
        assertEquals(Find.SERVICE, findsFor("天气从哪儿来").first())
        assertEquals(Find.CHARACTER, findsFor("写写她是谁").first())
        assertTrue(findsFor("  ").isEmpty())
        assertTrue(findsFor("没有这样的东西").isEmpty())
        assertEquals("the name itself comes first", Find.GLASS, findsFor("玻璃").first { it.page == HousePage.COLOUR && it.label == "玻璃材质" })
        assertTrue(findsFor("钟点", listOf(HousePage.COLOUR)).none { it.page == HousePage.PLACE })
        assertTrue("the switch at the end of the list has a name too", asksForCompanion("陪伴") && asksForCompanion("心率") && !asksForCompanion("天气") && !asksForCompanion(" "))
    }

    @Test fun onlyWhatIsSwitchedOnMissesAnything() {
        val none = PermissionStatusSummary(usageAccess = false, bluetooth = false, notifications = false, batteryUnrestricted = false)
        assertEquals(listOf(Leave.NOTICES, Leave.AWAKE), missingLeaves(SettingsState(), none))
        assertEquals(listOf(Leave.NOTICES, Leave.AWAKE, Leave.NEARBY), missingLeaves(SettingsState(companionFeatureEnabled = true), none))
        assertEquals("one question about the place is enough", listOf(Leave.NOTICES, Leave.AWAKE, Leave.WHERE), missingLeaves(SettingsState(locationMode = LocationMode.FINE), none))
        val rough = none.copy(notifications = true, batteryUnrestricted = true, locationCoarse = true)
        assertEquals(listOf(Leave.WHERE_EXACTLY), missingLeaves(SettingsState(locationMode = LocationMode.FINE), rough))
        assertTrue(missingLeaves(SettingsState(locationMode = LocationMode.COARSE), rough).isEmpty())
    }

    @Test fun whatIsSentIsToldInWords() {
        val sent = PhoneTelemetryDto(
            capturedAt = "2026-12-30T14:20:00+08:00",
            device = DeviceStateDto(45, true, "usb", true, false, "vibrate", true, "wifi", true, "AirPods Pro", "Xiaomi M2012K11AC"),
            usage = UsageSummaryDto(
                "2026-12-30", 187, 42, ForegroundAppDto("微信", "social"), listOf(AppUsageItemDto("微信", 52, "social"), AppUsageItemDto("Kindle", 130)),
                listOf(RecentUsageItemDto("微信", 12, "2026-12-30T14:10:00+08:00")), 25, true,
            ),
            locationStatus = "available", location = LocationStateDto(31.23, 121.47, "coarse", "network", 1200, "上海市", "黄浦区", tz = "Asia/Shanghai", updatedAt = "2026-12-30T14:02:00+08:00"),
        )
        val told = tellsOf(sent, now).associate { it.about to it.lines.joinToString("") }
        assertEquals("上海市，黄浦区。定位精度约 1 公里。定位时间为今天 14:02。", told["位置共享"]!!.replace(Regex("(今天 )\\d\\d:\\d\\d"), "$114:02"))
        assertEquals("今日亮屏 3 小时，解锁 42 次。当前应用为微信。最近两小时：微信 12 分钟。今天：微信 52 分钟，Kindle 2 小时。夜间使用 25 分钟。", told["应用使用统计"])
        assertEquals("电量 45%，正在充电。亮屏，未锁屏。仅振动，勿扰模式已开启。已连接 Wi-Fi。已连接耳机 AirPods Pro。设备型号为 Xiaomi M2012K11AC。", told["设备状态"])
        for (words in told.values) assertNull(words, raw.find(words))
    }

    @Test fun whatIsNotSentIsSaidToo() {
        val sent = PhoneTelemetryDto("2026-12-30T14:20:00+08:00", DeviceStateDto(9, false, "none", false, true, "normal", false, "offline", false), UsageSummaryDto("2026-12-30", 0, 0, usagePermissionGranted = false), locationStatus = "off")
        val told = tellsOf(sent, now).associate { it.about to it.lines }
        assertEquals(listOf("本次未上报。"), told["位置共享"])
        assertEquals(listOf("未授权，未上报应用使用统计。"), told["应用使用统计"])
        assertEquals(listOf("电量 9%。", "熄屏，已锁屏。", "响铃。", "无网络。"), told["设备状态"])
    }

    @Test fun aRestEndsInTheMorningThatIsStillToCome() {
        fun at(time: String) = Instant.parse("2026-12-30T${time}:00Z").toEpochMilli()
        assertEquals(at("00:00") + 24 * 3_600_000L, nextMorning(at("06:20"), zone))
        // Six in the morning: the same day still has a morning. Seven: hardly any of it is left.
        assertEquals(Instant.parse("2026-12-30T00:00:00Z").toEpochMilli(), nextMorning(Instant.parse("2026-12-29T22:00:00Z").toEpochMilli(), zone))
        assertEquals(Instant.parse("2026-12-31T00:00:00Z").toEpochMilli(), nextMorning(Instant.parse("2026-12-29T23:10:00Z").toEpochMilli(), zone))
    }

    @Test fun aTroubleIsSaidInWholeSentences() {
        fun trouble(text: String?, advice: String?) = Trouble(Ref("one"), "记忆没存好", text, advice, null).says()
        assertEquals("磁盘快满了。清出一点地方。", trouble("磁盘快满了。", "清出一点地方"))
        assertEquals("磁盘快满了。", trouble("磁盘快满了", " "))
        assertEquals("请稍后重试。", trouble(null, null))
    }

    @Test fun aPaceIsSaidWithoutFiguresNobodyNeeds() {
        val even = Rhythm(18.0, 25.0, 90.0, 180.0, true, 15.0, 7.0)
        assertEquals("白天大约 1 小时一次，夜里 3 小时一次", sayPace(even))
        val lively = even.copy(idleFrom = 15.0, idleTo = 45.0, quietAfter = 120.0)
        assertEquals("白天大约 30 分钟一次，夜里 2 小时一次", sayPace(lively))
        val beats = beatsOf(even)
        assertTrue(beats.zipWithNext().all { (a, b) -> b > a } && beats.last() < 24f)
        assertTrue("a livelier pace has more of them", beatsOf(lively).size > beats.size)
        assertTrue("never without end", beatsOf(even.copy(idleFrom = 0.0, idleTo = 0.0, quietAfter = 0.0)).size <= 72)
    }

    @Test fun theSunNamesTheHour() {
        assertEquals("上午", airOf(10.7f, 30f))
        assertEquals("日落", airOf(18.1f, 0f))
        assertEquals("深夜", airOf(2f, -40f))
        assertEquals("晚上", airOf(20f, -30f))
        assertEquals(10.75f, quarterOf(10.7f), 0f)
        assertEquals("midnight is the next day's", 23.75f, quarterOf(23.98f), 0f)
    }

    @Test fun coloursHaveNamesAndNoNumbers() {
        assertTrue(OklchColorMath.SWATCHES.all { it.label.isNotEmpty() })
        val persimmon = OklchColorMath.SWATCHES.first { it.id == "persimmon" }.toConfig()
        assertEquals("柿子", colourName(persimmon))
        assertEquals("柿子", saysColour(persimmon))
        assertEquals("跟随场景", saysColour(persimmon.copy(way = ColourWay.AUTO)))
        assertEquals("柔和的薄荷", colourName(ColourConfig(way = ColourWay.OWN, hue = 160.0, vivid = 30.0, second = SecondColour.OWN)))
        for (hue in 0..720 step 7) assertTrue(hueName(hue.toDouble() - 360).isNotEmpty())
        assertEquals("刚好", strengthWord(100.0))
    }

    @Test fun everyWeatherStandsOnceInTheMenu() {
        val lines = weatherLines(WeatherSlug.HEAVY_SNOW, WeatherSlug.PARTLY_CLOUDY) {}
        val all = lines.drop(1).flatMap { line -> line.within.ifEmpty { listOf(line) } }.map { it.label }
        assertEquals(WeatherSlug.entries.map(::slugToWeather35).sorted(), all.sorted())
        assertEquals("大雪", lines.single { it.label == "雪" && it.within.isNotEmpty() }.detail)
        assertEquals("多云", lines.first().detail)
        assertFalse(lines.first().isChosen)
        assertTrue("one tries them with the menu open", lines.flatMap { it.within }.all { it.keepsOpen })
    }

    @Test fun aHeldPlaceStandsInTheMiddleOfItsSeason() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals(YearMoment(YearSeason.WINTER, 29f, 9f), YearMoment.of(today, 9f, Season.WINTER))
        assertEquals(YearMoment(YearSeason.SUMMER, 46f, 9f), YearMoment.of(today, 9f, Season.SUMMER))
        assertEquals("January belongs to the winter that began before", 40f, YearMoment.of(LocalDate.of(2027, 1, 10), 9f, Season.WINTER).day, 0f)
    }

    @Test fun theYearHasAColourForEveryHour() {
        val place = YearPlace(31.2, 121.5, ZoneId.of("Asia/Shanghai"), 2026)
        for (season in YearSeason.entries) for (hour in listOf(0f, 6f, 12f, 18f, 23.75f)) {
            val worn = wornAt(YearMoment(season, season.days / 2f, hour), place, ColourConfig())
            assertEquals(ColourWay.OWN, worn.way)
            assertTrue(worn.hue in 0.0..360.0 && worn.vivid in 0.0..100.0)
        }
        assertNotNull(YearColours.of(place, fine = false))
    }

    @Test fun whatIsWrongWithTheWayToHerIsSaidWhereItIs() {
        val good = SettingsState(baseUrl = "https://203.0.113.7:8443", phoneToken = "a".repeat(24))
        RelayTrouble(good).let { assertTrue(it.address == null && it.key == null && it.certificate == null) }
        assertNotNull(RelayTrouble(good.copy(baseUrl = "http://203.0.113.7")).address)
        assertNotNull(RelayTrouble(good.copy(baseUrl = "https://")).address)
        assertNotNull(RelayTrouble(good.copy(baseUrl = "https://two words")).address)
        for (one in listOf(good, good.copy(baseUrl = "https://two words"), good.copy(phoneToken = "short"), good.copy(tlsPin = "nonsense")))
            assertEquals("whatever cannot be kept is said", one.validRelayConfig(), RelayTrouble(one).run { address == null && key == null && certificate == null })
        assertNotNull(RelayTrouble(good.copy(phoneToken = "short")).key)
        assertNotNull(RelayTrouble(good.copy(tlsPin = "nonsense")).certificate)
    }
}
