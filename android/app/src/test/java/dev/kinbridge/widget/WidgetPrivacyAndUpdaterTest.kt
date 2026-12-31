package dev.kinbridge.widget

import dev.kinbridge.ui.Words
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.theme.WeatherSlug
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.ZoneId

class WidgetPrivacyAndUpdaterTest {
    private val now = Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
    private fun snapshot(p: String? = null, a: String? = null, c: String? = null, s: String? = null) =
        buildWidgetSnapshot(p, a, c, s, "summer-1", now, null, null, ZoneId.of("UTC"))

    @Test fun filtersCompleteAndBrokenReferences() {
        val privateRef = "@kin-ref:" + "a".repeat(32)
        assertTrue(WidgetPrivacyFilter.containsSensitiveRef("前缀$privateRef"))
        assertTrue(WidgetPrivacyFilter.containsSensitiveRef("@kin-ref:"))
        assertFalse(WidgetPrivacyFilter.containsSensitiveRef(null))
        assertEquals("有一项任务等待审批", WidgetPrivacyFilter.redactStudioTitle(privateRef, false))
        assertEquals("有一项任务等待审批", WidgetPrivacyFilter.redactStudioTitle(" ", false))
        assertEquals("工作室有一项私密任务等待审批", WidgetPrivacyFilter.redactStudioTitle(privateRef, true))
        assertEquals("工作室有一项私密任务等待审批", WidgetPrivacyFilter.redactStudioTitle("示例", true))
        assertEquals("隐藏", WidgetPrivacyFilter.redactText("示例", true, "隐藏"))
        assertEquals("公开", WidgetPrivacyFilter.redactText("公开", false, "隐藏"))
    }

    private fun at(ms: Long) = Instant.ofEpochMilli(now + ms).toString()
    private fun entry(title: String, ms: Long, more: String = "") = """{"id":"$title","kind":"reminder","title":"$title","at":"${at(ms)}"$more}"""

    @Test fun snapshotUsesNextFutureReminderAndWhatWaitsForAWord() {
        val result = snapshot(
            """{"affect":{"feeling":{"text":"轻快"}},"whisper":{"reason":"看云","at":"${at(-60000)}"}}""",
            """{"location":{"city":"示例城"},"now":{"weather35":"小雪","tempC":2},"warnings":[{"id":"w","headline":"降温"}]}""",
            """[${entry("过期", -1)},${entry("晚些", 30000)},${entry("完成", 1, ""","done":true""")},${entry("散步", 5000)},${entry("阅读", 10000)}]""",
            """[{"id":"a","label":"整理","state":"running"},{"id":"b","label":"核对","state":"running","asks":[{"id":"2","kind":"approval","summary":"检查"}]}]""")
        assertEquals("轻快", result.feeling)
        assertEquals("看云", result.thought)
        assertEquals("示例城 · 小雪 2° · 有预警", result.place)
        assertEquals(WeatherSlug.LIGHT_SNOW, result.weatherSlug)
        assertEquals("散步", result.nextReminder)
        assertEquals("今天 12:00", result.nextWhen)
        assertTrue(result.task?.text.orEmpty().endsWith("检查"))
        assertEquals("核对", result.task?.line)
        assertEquals(true, result.task?.waits)
        assertEquals("b", result.task?.taskId)
        assertTrue(result.solarAltitude > 0)
    }

    @Test fun aWindowSaysWhoAsksOrWhatIsBeingDone() {
        val asks = """{"id":"b","label":"温室补丁","state":"running","asks":[{"id":"2","summary":"检查","specialistId":"codex"}]}"""
        val waiting = snapshot(s = """[{"id":"a","label":"相册","state":"running"},$asks]""").task
        assertEquals("Codex 想检查", waiting?.text)
        assertEquals("温室补丁", waiting?.line)
        assertEquals("X", waiting?.letter)
        val busy = snapshot(s = """[{"id":"a","label":"相册","state":"running"}]""").task
        assertEquals("相册", busy?.text)
        assertEquals(false, busy?.waits)
        assertEquals("a", busy?.taskId)
        assertNull(snapshot(s = """[{"id":"a","label":"相册","state":"completed"}]""").task)
        val secret = snapshot(s = """[{"id":"a","label":"相册","state":"running","tainted":true}]""").task
        assertEquals("私密任务进行中", secret?.text)
        assertNull(secret?.taskId)
    }

    @Test fun whatHasNoContentIsNotThere() {
        val empty = snapshot()
        assertEquals(listOf(null, null, null, null, null, null), listOf(empty.feeling, empty.thought, empty.place, empty.nextWhen, empty.nextReminder, empty.task))
        assertEquals("安静而清醒", oneFeeling("安静而清醒，有点惦记温室的补丁"))
        assertNull(oneFeeling("今天从早上开始就一直在想着那件还没有做完的事"))
        assertEquals("安静、专注", oneWord("安静、专注", room = 90f))
        assertEquals("安静", oneWord("安静、专注", room = 40f))
        assertEquals("安静", oneWord("安静而清醒", room = 60f))
        assertNull(oneWord("安静", room = 20f))
    }

    @Test fun aPeriodIsNeverNamedWhoeverMentionsIt() {
        val hidden = Words.discreet("生理期快来了")
        val result = snapshot(
            """{"affect":{"feeling":{"text":"有点累"}},"whisper":{"reason":"她的生理期快来了，备好热水袋"}}""", c = "[${entry("姨妈快来了", 5000)}]",
            s = """[{"id":"a","label":"整理生理期记录","state":"running"}]""")
        assertEquals("有点累", result.feeling)
        assertNull(result.nextReminder)
        assertEquals(hidden, result.thought)
        assertEquals(hidden, result.task?.text)
        assertFalse(Regex("生理期|姨妈").containsMatchIn(result.toString()))
    }

    @Test fun nextReminderCanBeOnAnotherDayInTheCachedWeek() {
        val result = snapshot(c = """{"calendar7d":[${entry("过期", -1)},${entry("后来", 172800000)},${entry("阅读", 90000000)},
            ${entry("已做", 85000000, ""","done":true""")},${entry("散步", 86400000)},${entry("晚些", 88000000)}]}""")
        assertEquals("散步", result.nextReminder)
        assertEquals("明天 12:00", result.nextWhen)
    }

    @Test fun aCycleStaysAwayWhateverItIsCalled() {
        fun next(vararg rows: String) = snapshot(c = """{"calendar7d":[${rows.joinToString(",")}]}""").nextReminder
        val own = """{"id":"cycle:c","kind":"cycle","title":"小红","at":"${at(5000)}"}"""
        val told = entry("周期预告：小红预计 2027-01-09 前后（窗口 2027-01-07 到 2027-01-11，约 28±2 天）", 6000)
        assertEquals("散步", next(own, told, entry("散步", 90000)))
        assertNull(next(own, told))
        assertNull(next(entry("小红花", 1000, ""","purpose":"period""""), entry("明天", 2000, ""","cycleId":"c1"""")))
    }

    @Test fun privateTaskProtectsSeparateApprovalAndMalformedSnapshotsStayUsable() {
        val result = snapshot("bad", s = """{"tasks":[{"id":"b","label":"公开任务"},{"id":"a","tainted":true}],"pendingApprovals":[{"taskId":"a","summary":"私密摘要"}]}""")
        assertFalse(result.toString().contains("私密摘要"))
        assertEquals("工作室有一项私密任务等待审批", result.task?.text)
        assertNull(result.task?.taskId)
    }

    /** Everything a window reads, with [flag] on each part of it and with [all] on the whole answer. */
    private fun marked(flag: String, all: String = "") = snapshot(
        """{$all"affect":{$flag"feeling":{"text":"标记甲"}},"whisper":{$flag"reason":"标记乙"}}""",
        """{$all"location":{$flag"city":"标记丙"},"now":{"weather35":"多云"}}""",
        """{$all"calendar7d":[{$flag"id":"1","kind":"reminder","title":"标记丁","at":"${at(5000)}"}]}""",
        """{$all"studioActive":[{$flag"id":"标记戊","label":"标记己","state":"running","asks":[{$flag"id":"2","summary":"标记庚"}]}]}""",
    )

    @Test fun nestedPrivateFieldsDoNotReachAnyWidget() {
        val open = marked("").toString()
        for (part in "甲乙丙丁戊己庚") assertTrue("标记$part is read when nothing is private", open.contains("标记$part"))
        for (flag in listOf(""""ephemeral":true,""", """"shutter":true,""", """"mode":"shutter",""", """"tainted":"wechat-sensitive",""", """"tainted":true,""")) {
            assertFalse(flag, marked(flag).toString().contains("标记"))
            assertFalse(flag, marked("", all = flag).toString().contains("标记"))
        }
        val result = marked(""""tainted":true,""")
        assertNull(result.task?.taskId)
        assertEquals("工作室有一项私密任务等待审批", result.task?.text)
    }

    @Test fun referencesAndMalformedSnapshotsNeverReachAWindow() {
        val result = snapshot(
            """{"affect":{"feeling":{"text":"@kin-ref:abcd"}},"whisper":{"reason":"@kin-ref:"}}""", "bad",
            """{"calendar7d":[{"id":"1","kind":"reminder","title":"@kin-ref:","at":"${at(5000)}"}]}""",
            """{"tasks":[{"id":"@kin-ref:abc","label":"公开任务","state":"running"}],"pendingApprovals":[{"taskId":"a","summary":"私密摘要"}]}""")
        assertFalse(result.toString().contains("@kin-ref:"))
        assertFalse(result.toString().contains("私密摘要"))
        assertNull(result.feeling)
        assertNull(result.task?.taskId)
    }

    @Test fun refreshReadsCachedSectionsAndPublishesTheSelectedWeather() = runTest {
        val cache = mutableMapOf(
            "ambient" to """{"location":{"city":"示例城","lat":0,"lon":179},"now":{"weather35":"小雪"}}""",
            "presence" to """{"whisper":{"reason":"样例"}}""",
            "calendar7d" to """{"calendar7d":[${entry("散步", 1000)}]}""",
            "studioActive" to """{"studioActive":[{"id":"t","label":"示例任务","state":"running"}]}""",
        )
        val reads = mutableListOf<String>()
        suspend fun refresh(follow: Boolean) = WidgetUpdater.refreshFrom(
            { reads.add(it); cache[it] }, "winter-1", followLocation = follow, followWeather = follow,
            manualWeatherSlug = "storm_rain", nowMs = now, zoneId = ZoneId.of("UTC"))
        val live = refresh(true)
        assertEquals(cache.keys, reads.toSet())
        assertEquals(live, WidgetUpdater.latest.value)
        assertEquals("winter-1", live.sceneSlug)
        assertEquals("样例", live.thought)
        assertEquals("散步", live.nextReminder)
        assertEquals("t", live.task?.taskId)
        assertEquals(WeatherSlug.LIGHT_SNOW, live.weatherSlug)
        assertTrue(live.solarAltitude < 0)
        cache["presence"] = """{"whisper":{"reason":"新样例"}}"""
        val manual = refresh(false)
        assertEquals("新样例", manual.thought)
        assertEquals("the look follows the weather held", WeatherSlug.STORM_RAIN, manual.weatherSlug)
        assertEquals("the words keep to what it is like outside", live.place, manual.place)
        assertTrue(manual.solarAltitude > 0)
        assertEquals(manual, WidgetUpdater.latest.value)
    }

    @Test fun recentlyCompletedTasksCountsAndFreshShelfItemsProjectSafely() {
        val recentEnd = at(-60_000)
        val completed = buildWidgetSnapshot(
            null, null, null,
            """[{"id":"done1","label":"温室修好了","state":"completed","ended":"$recentEnd"}]""",
            "summer-1", now, null, null, ZoneId.of("UTC"),
            pagesPreviewJson = """[{"kind":"letter","title":"春风来信","at":"$recentEnd","unread":true}]""",
        )
        assertEquals("温室修好了", completed.task?.text)
        assertEquals(true, completed.task?.completed)
        assertEquals("done1", completed.task?.taskId)
        assertEquals("时光信 · 春风来信", completed.freshNote)

        val multi = buildWidgetSnapshot(
            null, null, null,
            """[
                {"id":"a","label":"整理","state":"running","doing":[{"specialistId":"codex","state":"running","summary":"检查中"}]},
                {"id":"b","label":"复核","state":"running","doing":[{"specialistId":"gemini","state":"running","summary":"比对中"}]}
            ]""",
            "summer-1", now, null, null, ZoneId.of("UTC"),
        )
        assertEquals(2, multi.task?.activeTaskCount)
        assertEquals(2, multi.task?.activeSpecialistCount)
        assertEquals("2 项任务进行中", studioCountsFooter(multi.task!!.copy(activeSpecialistCount = 0)))
        assertEquals("2 项任务进行中 · 2 位帮手在忙", studioCountsFooter(multi.task!!))
    }

    @Test fun thinHostSnapshotsUseOnlySafeLiveMetadata() {
        val end = at(-1000)
        val hot = payload("""[{"id":"a","state":"done","generation":2,"label":"整理好了"}]""")
        val live = payload("""{"work":[{"id":"a","generation":2,"state":"done","ended":"$end","result":"原始结果"}]}""")
        val completed = widgetWork(hot, live)
        assertFalse(completed.toString().contains("原始结果"))
        assertEquals(true, snapshot(s = completed.toString()).task?.completed)
        val active = widgetWork(payload("""[{"id":"b","state":"running","label":"整理中","generation":1}]"""),
            payload("""{"work":[{"id":"b","state":"running","generation":1,"doing":[{"specialistId":"codex","progress":{"text":"原始结果"}}],"activeRuns":[{"specialistId":"codex"}]}]}"""))
        assertEquals(1, snapshot(s = active.toString()).task?.activeSpecialistCount)
        assertFalse(active.toString().contains("原始结果"))
        val pages = widgetPages(payload("[]"), payload("""{"creations":[
            {"title":"保密标题","finished_at":"$end","artifacts":[{"path":".kin-sensitive/p_0/a.html"}]},
            {"title":"公开标题","finished_at":"$end"},{"title":"悄悄话","shutter":true,"finished_at":"$end"}]}"""))
        assertFalse(pages.toString().contains("标题"))
        assertEquals("有一件新手作", projectFreshNote(payload("{}"), pages.toString(), now, ZoneId.of("UTC")))
    }

    @Test fun closedLettersAndPrivateShelfBranchesStayOffTheLauncher() {
        fun note(json: String) = buildWidgetSnapshot(null, null, null, null, "summer-1", now, null, null,
            ZoneId.of("UTC"), pagesPreviewJson = json).freshNote
        assertNull(note("""[{"kind":"letter","unread":false,"at":"${at(-1)}","title":"已读"}]"""))
        assertNull(note("""[{"kind":"letter","opened_at":"${at(-1)}","at":"${at(-10)}","title":"已读"}]"""))
        assertNull(note("""[{"kind":"creation","purpose":"cycle","fresh":true,"title":"隐私"}]"""))
        assertNull(note("""[{"kind":"creation","fresh":true,"cycle":{"id":"c"},"title":"隐私"}]"""))
        assertNull(note("""[{"kind":"creation","fresh":true,"title":"@kin-ref:private","shutter":true}]"""))
    }
}
