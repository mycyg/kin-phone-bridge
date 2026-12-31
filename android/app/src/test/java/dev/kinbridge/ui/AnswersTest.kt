package dev.kinbridge.ui

import dev.kinbridge.network.ConnectivitySnapshot
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.Fixtures.read
import dev.kinbridge.ui.Fixtures.today
import dev.kinbridge.ui.Fixtures.zone
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.widget.buildWidgetSnapshot
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** What the host answers, and what the screens get to work with. */
class AnswersTest {
    private fun at(text: String) = Instant.parse(text).toEpochMilli()
    private fun day(text: String) = LocalDate.parse(text)
    private fun section(route: String, json: String, from: KinUiState = KinUiState(), query: Map<String, String> = emptyMap()) =
        from.withSection(route, payload(json), now, query, zone)

    // 此刻

    @Test fun homeTellsHowSheIsAndWhatIsOnHerMind() {
        val state = read("home").now
        assertEquals("安静而清醒，有点惦记温室传感器的补丁", state.feeling)
        assertEquals("傍晚起风前，适合把桌面理干净再泡一壶热茶", state.undertone)
        assertEquals(at("2026-12-30T03:13:30.276Z"), state.thought?.at)
        assertTrue(state.thought!!.text.startsWith("刚才把三席专家的盲审结论过了一遍"))
        assertEquals("比平时更期待，也更想动手做点什么。", state.moodSentence)
        assertEquals(listOf("心情", "亲近", "牵挂", "动力"), state.moodGroups.map { it.name })
        assertEquals(state.moods.size, state.moodGroups.sumOf { it.lines.size })
        assertEquals(listOf("期待", "创作", "心情", "牵挂"), state.strongest().map { it.name })
        val hope = state.strongest().first()
        assertEquals(68 to 55, hope.value to hope.usual)
        assertEquals("期待傍晚微雨与周末里斯本行程", hope.because)
        assertNull(state.moods.single { it.name == "玩心" }.because)
        assertEquals(listOf("下次思考" to "26 分钟后", "上次主动联系" to "今天 11:19", "上次自主探索" to "今天 09:56", "上次产生心愿" to "今天 08:21"), Words.mindLines(state, now, zone))
        assertEquals(listOf("18 分钟前主动思考过", "7 小时前回顾过今天", "52 分钟前整理过记忆", null), state.beats.map { Words.beatSays(it, now, zone) })
        assertNull(Words.nowSays(state))
    }

    @Test fun theHotScreenAloneFillsTheFirstPage() {
        val state = read("hot-screen")
        assertEquals("安静、专注，带着一点傍晚落雨前的期待", state.now.feeling)
        assertNotNull(state.now.thought)
        assertEquals(4, state.now.moodGroups.size)
        assertEquals("温哥华 · 多云 15°", Words.sayPlace(state.now.sky!!))
        assertEquals(listOf("风起之前的白桦林", "梦见一间漂浮在湖面上的玻璃温室", null), state.shelf.glimpse.map { it.title })
        // The fuller answer keeps what only it knows when the hot screen comes again.
        val full = read("home", "hot-screen").now
        assertEquals(at("2026-12-30T03:57:30.276Z"), full.nextThought)
    }

    @Test fun theSkyKeepsAWarningAsASentenceAndAColour() {
        val sky = read("ambient").now.sky!!
        assertEquals("温哥华", sky.place)
        assertEquals(WeatherSlug.PARTLY_CLOUDY, sky.weather)
        assertEquals("多云", sky.weatherName)
        assertEquals("海岸线傍晚阵风可达 5–6 级，外出注意添衣", sky.warnings.single().text)
        assertEquals(WarningColour.BLUE, sky.warnings.single().colour)
        assertEquals(3, sky.hours.size)
        assertEquals(15, sky.hours.first().rain)
        assertFalse(sky.old)
        val odd = section("ambient", """{"now":{"weather35":"partly_odd","tempC":3},"warnings":[{"typeName":"大风","severity":"weird"}]}""").now.sky!!
        assertNull(odd.weather)
        assertNull(odd.weatherName)
        assertEquals("风会很大，出门当心", odd.warnings.single().text)
        assertNull(odd.warnings.single().colour)
    }

    @Test fun yourReadingsAreWholeNumbersWhateverTheScale() {
        val you = read("owner-state").now.you!!
        assertEquals(listOf(72, 64, 45), you.axes.map { it.value })
        assertEquals(listOf(68, 62, 51), you.axes.map { it.usual })
        assertEquals(OwnerBand.STEADY, you.axes.first().band)
        assertEquals(listOf("昨晚睡眠 7 小时", "手机电量 76%"), you.axes.first().reasons)
        assertTrue(you.sentence!!.startsWith("今天节奏整体从容"))
        assertFalse(you.learning || you.resting || you.axes.any { it.yourWord })
        val hundred = section("owner-state", """{"status":"partial","axes":{"energy":{"value":81,"band":"high","baselineDelta":6,"overriddenByOwner":true},"load":{"value":null,"band":"odd"}}}""").now.you!!
        assertEquals(81 to 75, hundred.axes.first().let { it.value to it.usual })
        assertTrue(hundred.axes.first().yourWord)
        assertNull(hundred.axes.last().value)
        assertNull(hundred.axes.last().band)
        assertTrue(section("owner-state", """{"status":"insufficient","axes":{"energy":{"value":null}}}""").now.you!!.learning)
        assertTrue(section("owner-state", """{"status":"opted-out","axes":{"energy":{"value":null}}}""").now.you!!.run { resting && !learning })
    }

    @Test fun theDayHasItsUpsAndDowns() {
        val story = read("day-timeline").days.stories.getValue(today)
        assertEquals(listOf(8.5f, 13.3f, 16.6f), story.moods.map { it.hour })
        assertEquals("清亮松弛", story.moodAt(12f)?.feeling)
        assertEquals("清亮松弛", Words.hourSays(story, 8.5f)?.substringAfter('，'))
        assertNull(story.moodAt(3f))
        assertEquals(.32f, story.moods.first().lift)
        assertEquals(84, story.moods.first().energy)
        assertEquals(listOf(DayKind.DIARY, DayKind.WORK, DayKind.DAILY), story.moments.map { it.kind })
        assertEquals("晨间窗景随笔", story.momentAt(9f)?.title)
        assertNull(story.momentAt(14f))
        assertEquals(false, story.moments.last().done)
        assertEquals("多云", story.weather.first().weatherName)
    }

    @Test fun aReminderWrittenForHerIsRetoldInTheStoryOfTheDay() {
        val moments = section("day-timeline", """{"date":"2026-12-30","moments":[
            {"id":"a","at":"2026-12-30T09:30:00","kind":"reminder","title":"周期预告：生理期预计 2027-01-04 前后（约 28.3±1.2 天）。用 kin_cycle(action=\"log\") 校准"},
            {"id":"b","at":"2026-12-30T10:00:00","kind":"daily","title":"生理期用品补一点","preview":"路过药店时"}]}""", query = mapOf("date" to "2026-12-30")).days.stories.getValue(today).moments
        assertEquals(listOf(DayKind.CYCLE to "生理期大约 5 天后来", DayKind.DAILY to "生理期用品补一点"), moments.map { it.kind to it.title })
        assertEquals(listOf(null, "路过药店时"), moments.map { it.text })
    }

    // 日子

    @Test fun everyEntryStandsOnItsOwnDay() {
        val days = read("calendar").days
        assertEquals(listOf("核对工作室 UI 烟熏玻璃对比度与动效参数", "温室传感器持续丢数 · 等待审批", "给温室传感器换一颗新 CR2032 低温电池", "傍晚转小雨，出门带深绿折叠伞"),
            days.on(today, zone).filter { !it.allDay }.map { it.title })
        val battery = days.items.single { it.ref.raw == "cal_2" }
        assertEquals(DayKind.DAILY, battery.kind)
        assertEquals("今天 16:00", Words.sayWhen(battery.start!!, now, battery.allDay, zone))
        assertEquals("提前 30 分钟告诉你", Words.itemSays(battery, now, zone))
        assertEquals(Author.YOU, battery.author)
        assertEquals("d2", battery.handles.daily?.raw)
        assertFalse(battery.done)
        assertTrue(days.items.single { it.ref.raw == "cal_1" }.done)
        val umbrella = days.items.single { it.ref.raw == "cal_3" }
        assertEquals(Author.KIN to null, umbrella.author to umbrella.forWhom)
        val away = days.items.single { it.ref.raw == "cal_6" }
        assertTrue(away.allDay)
        assertEquals(DayKind.SPAN, away.kind)
        assertEquals("到周日，每天只安排一件事", Words.itemSays(away, now, zone))
        for (date in listOf("2027-01-01", "2027-01-02", "2027-01-03")) assertTrue(date, away in days.on(day(date), zone))
        assertFalse(away in days.on(day("2027-01-04"), zone))
        assertEquals("周五到周日", Words.sayRange(away.start!!, away.end!!, now, away.allDay, zone))
    }

    @Test fun whatTheHostReckonedStaysOutOfTheNotes() {
        val items = section("calendar", """{"items":[
            {"id":"a","kind":"routine","at":"2026-12-30T20:00:00","title":"听一首歌","note":"已跳过本次"},
            {"id":"b","kind":"anniversary","at":"2026-12-30","title":"搬家的日子","note":"推算周期约 90.5±1.2 天 · 窗口 12-29~01-02"},
            {"id":"c","kind":"something_new","at":"2026-12-30T21:00:00","title":"新的一种"},
            {"id":"d","kind":"diary","at":"2026-12-30"},{"id":"e","at":"2026-12-30","title":"{\"a\":1}"}]}""").days.items.associateBy { it.ref.raw }
        assertTrue(items.getValue("a").idle)
        assertEquals("已跳过本次", items.getValue("a").note)
        assertNull(items.getValue("b").note)
        assertNull(items.getValue("c").kind)
        assertEquals("新的一种", items.getValue("c").title)
        assertEquals("日记", items.getValue("d").title)
        assertEquals("一件小事", items.getValue("e").title)
    }

    @Test fun aPeriodIsReadFromTheCycleAndNeverFromTheHostsText() {
        val state = read("calendar")
        val cycle = state.days.cycles.single()
        assertTrue(cycle.isPeriod)
        assertEquals("生理期", cycle.name)
        assertEquals(day("2026-12-07"), cycle.last)
        assertEquals(24, cycle.day(today))
        assertEquals(28 to 5, cycle.length to cycle.lasts)
        assertEquals(2, cycle.spread)
        assertEquals(listOf(28, 29, 28), cycle.rounds.map { it.days })
        assertEquals("备好棉条和热水袋", cycle.note)
        assertTrue(cycle.isNear(today))

        val reminder = state.days.items.single { it.ref.raw == "cal_9" }
        assertEquals("生理期大概后天来", reminder.titleOn(day("2027-01-02")))
        assertEquals("生理期大约 5 天后来", reminder.titleOn(today))
        assertEquals("备好棉条和热水袋", reminder.note)
        assertEquals("cyc_1", reminder.handles.cycle?.raw)
        assertEquals("生理期大概今天来", state.days.items.single { it.ref.raw == "cal_8" }.titleOn(day("2027-01-04")))
        for (item in state.days.items.filter { it.cycle != null }) assertEquals("日历册里有件事", Words.itemDiscreet(item, today))
    }

    @Test fun theRingKnowsWhereEachDayStands() {
        val cycle = read("calendar").days.cycles.single()
        assertEquals(listOf(24, 28, 5), listOf(cycle.day(today), cycle.length, cycle.stays))
        assertEquals("1月2日 to 1月6日, over the top of the ring", 27..31, cycle.expected)
        assertEquals(day("2026-12-28"), cycle.startIf(today, 3))
        assertEquals("12月28日来的？", Words.cycleGuess(cycle, cycle.startIf(today, 3), today))
        val late = cycle.copy(next = day("2026-12-27"), from = day("2026-12-25"), to = day("2026-12-29"), history = persistentListOf(day("2026-11-29")))
        assertEquals("the number goes on", listOf(3, 32), listOf(late.daysLate(today), late.day(today)))
        assertEquals("大约 28 天一轮" to "比推算的晚了 3 天。", Words.cycleUnder(late, today) to Words.cycleSays(late, today))
        val here = cycle.copy(history = persistentListOf(day("2026-12-29")), next = day("2027-01-26"))
        assertEquals(listOf(2, "来的第 2 天", "大概到周六。"), listOf(here.hereDay(today), Words.cycleUnder(here, today), Words.cycleSays(here, today)))
        assertEquals("大概今天就结束了。", Words.cycleSays(here, day("2027-01-02")))
        val forgotten = cycle.copy(next = day("2026-12-10"), from = day("2026-12-08"), to = day("2026-12-12"), history = persistentListOf(day("2026-11-12")))
        assertEquals("nothing is counted any more", listOf(null, "有一阵没记了，上次是 11月12日。"), listOf(forgotten.day(today), Words.cycleSays(forgotten, today)))
        val check = cycle.copy(name = "定期复查", isPeriod = false)
        assertEquals(0, check.stays)
        assertEquals("就是今天" to "大约 5 天后，前后差两天。", Words.cycleAct(check) to Words.cycleSays(check, today))
        assertEquals(listOf(null, null, "先不推算了。"), cycle.copy(resting = true).let { listOf(it.day(today), it.expected, Words.cycleSays(it, today)) })
    }

    @Test fun aCycleReminderIsKnownEvenWithoutItsId() {
        val items = section("calendar7d", """[
            {"id":"rem_9","kind":"reminder","title":"周期预告：猫驱虫预计 2027-01-03 前后（窗口 2027-01-01~2027-01-05，约 90±2 天）；实际日期确认后用 kin_cycle(action=\"log\", id=\"cyc_2\", date=\"YYYY-MM-DD\") 校准下轮","at":"2027-01-01T01:30:00.000Z"},
            {"id":"rem_8","kind":"reminder","title":"周期待确认：你的「生理期」原推算 2026-12-26（已过 4 天）还没确认实际日期；合适时顺嘴确认一下，确认后用 kin_cycle(action=\"log\")","at":"2026-12-30T09:30:00.000Z"}]""").days.items
        val (late, cat) = items.sortedBy { it.start }
        assertEquals("生理期来了吗", late.titleOn(today))
        assertEquals("猫驱虫大约 4 天后", cat.titleOn(today))
        assertTrue(items.all { it.kind == DayKind.CYCLE })
    }

    @Test fun nothingOfAPeriodLeavesTheCalendar() {
        val hot = Fixtures.raw("hot-screen")
        val old = payload(hot["calendar7d"].toString()).parseCalendar(AlmanacState(selectedDate = day("2027-01-02")), sevenDays = true)
        val titles = old.upcoming(emptyList(), now).map { it.title }
        assertTrue(titles.toString(), "日历册里有件事" in titles)
        assertTrue(titles.none { Words.isPeriod(it) || "kin_cycle" in it })
    }

    @Test fun theFullerAccountOfADayOutlivesTheHotScreen() {
        val days = read("calendar", "hot-screen").days
        val battery = days.items.single { it.ref.raw == "cal_2" }
        assertEquals(30, battery.remindBefore)
        assertEquals("d2", battery.handles.daily?.raw)
        assertEquals(days.items.map { it.ref to it.start }.distinct().size, days.items.size)
        assertEquals("备好棉条和热水袋", days.items.single { it.ref.raw == "cal_9" }.note)
        assertEquals(2, days.routines.size)
    }

    @Test fun aWidgetNeverNamesThePeriod() {
        fun widget(title: String) = buildWidgetSnapshot(null, null, """{"calendar7d":[{"id":"a","kind":"reminder","at":"2027-01-02T09:30:00","title":"$title"}]}""", null, "summer-1", now, null, null, zone).nextReminder
        assertNull(widget("周期预告：生理期预计 2027-01-04 前后（约 28.3±1.2 天）。用 kin_cycle 校准"))
        assertNull(widget("姨妈快来了，备点热水袋"))
        assertEquals("带伞", widget("带伞"))
    }

    @Test fun anAnswerOnlySpeaksForItsOwnDays() {
        fun calendar(vararg items: String) = payload("""{"items":[${items.joinToString(",")}]}""")
        fun entry(id: String, at: String) = """{"id":"$id","kind":"daily","title":"带伞","at":"$at"}"""
        val known = KinUiState().withSection("calendar7d", payload("""{"calendar7d":[${entry("a", "2026-12-30T16:00:00")},${entry("b", "2027-01-03T10:00:00")}]}"""), now, zone = zone)
        fun after(answer: JsonObject, vararg query: Pair<String, String>) = known.withSection("calendar", answer, now, mapOf(*query), zone).days.items.map { it.ref.raw }
        assertEquals(listOf("a", "b"), known.days.items.map { it.ref.raw })
        assertEquals("the host told of today, though another day was meant", listOf("c", "b"), after(calendar(entry("c", "2026-12-30T18:00:00")), "date" to "2027-01-03"))
        assertEquals("the day is empty now", listOf("a"), after(calendar(), "from" to "2027-01-03", "to" to "2027-01-04"))
        assertEquals(listOf("b"), after(calendar()))
    }

    @Test fun whatIsStillToCome() {
        val coming = read("calendar", "day-timeline").days.comingUp(now, zone)
        assertEquals("给温室传感器换一颗新 CR2032 低温电池", coming.next?.title)
        assertEquals(listOf("cal_2", "cal_3"), coming.today.map { it.ref.raw })
        assertEquals(listOf("cal_6", "cal_9", "cal_8", "cal_7"), coming.later.map { it.ref.raw }.filter { it.startsWith("cal_") })
        assertNull(KinUiState().days.comingUp(now, zone).next)
        fun routine(more: String) = section("calendar", """{"routines":[{"id":"r","title":"睡前听雨","rule":"每天 22:00","nextAt":"2026-12-30T22:00:00"$more}]}""").days.comingUp(now, zone).next?.title
        assertEquals(listOf("睡前听雨", null, null), listOf(routine(""), routine(""","frozen":true"""), routine(""","desiredActive":false""")))
        val ring = read("calendar", "day-timeline").days.ring(now, zone)
        assertEquals(listOf(9.25f to true, 11.5f to true, 16f to false, 18.5f to false), ring.map { it.hour to it.done })
    }

    @Test fun regularThingsPlansWishesAndWorries() {
        val days = read("calendar", "home", "explore").days
        assertEquals(listOf("每天 08:30", "每周日 20:00"), days.routines.map { it.rhythm })
        assertEquals(listOf(null, "她自己"), days.routines.map { it.forWhom })
        assertTrue(days.routines.all { it.on && !it.skipped })
        val plan = days.plans.single()
        assertEquals("傍晚前完成温室传感器补丁验证", plan.title)
        assertEquals(listOf(true, false), plan.steps.map { it.done })
        assertEquals(listOf(WishKind.MAKE to WishState.WANTED, WishKind.FIND_OUT to WishState.UNDER_WAY), days.wishes.map { it.kind to it.state })
        assertEquals("整理一份能直接试听的雨声/风声调色板" to "做一个四季风声与雨滴频率对照卡片", days.wishes.first().let { it.title to it.text })
        assertEquals(listOf("想创作", "进行中"), days.wishes.map { Words.wishSays(it) })
        assertEquals("温室树莓派采样补丁等待审批", days.worries.single().title)
        val routine = section("calendar", """{"items":[],"routines":[{"id":"r","title":"浇花","rule":"FREQ=WEEKLY;BYDAY=MO,TH;BYHOUR=9","active":true,"nextAt":"2026-12-31T01:00:00.000Z","skippedAt":1}]}""").days.routines.single()
        assertEquals("每周一、四 09:00", routine.rhythm)
        assertEquals(at("2026-12-31T01:00:00Z"), routine.next)
        assertTrue(routine.skipped)
    }

    // 书页

    @Test fun thePapersOnTheShelf() {
        val shelf = read("creations", "outing", "explore", "memes", "diary", "letters", "dreams", "window-notes", "traits").shelf
        val cards = shelf.creations.first()
        assertEquals("四季光色与雨滴折射卡片集", cards.title)
        assertEquals("网页" to "season-palette-cards.html", cards.files.single().let { it.kind.word to it.name })
        assertEquals("正在探索「雾天里的灯塔」", Words.outingSays(shelf.outNow.single()))
        assertEquals("梳理 WebGL2 光学玻璃与弹簧参数参考", shelf.outings.first().title)
        assertEquals(OutingEnd.DONE, shelf.outings.first().end)
        assertEquals(OutingPace.SOMETIMES, shelf.exploring?.pace)
        assertEquals(listOf("动效设计", "气象与天象", "树莓派传感"), shelf.exploring?.interests)
        assertEquals("淡定喝热茶" to "api/kin/media?file=tea-calm.svg", shelf.stickers.first().let { it.name to it.image.raw })
        assertTrue(shelf.diaryTakesReplies)
        assertEquals("这段形容真好，晚上我也去泡杯乌龙茶。", shelf.diary.first().replies.single().text)
        assertEquals("聊到 Living Glass 工作室视觉方向：希望保留 PC Studio 的烟熏通透感和顶部共识星座图。", shelf.notes.single().text)
        assertEquals(listOf(TraitState.SETTLED, TraitState.SETTLED, TraitState.FORMING), shelf.traits.map { it.state })
        assertFalse(shelf.hunches.single().past)
        assertEquals(listOf(PageKind.NOTE, PageKind.OUTING), shelf.papers().take(2).map { it.kind })
        assertTrue(PageKind.entries.all { kind -> shelf.papers().any { it.kind == kind } })
    }

    @Test fun aLetterStaysShutUntilItsDay() {
        val state = read("letters")
        val (shut, open) = state.shelf.letters
        assertEquals("还有 5 天", Words.letterSays(shut, now, zone))
        assertEquals("写给下一个放晴的周末，届时拆封。", shut.hint)
        assertNull(open.sealedUntil)
        assertTrue(Words.letterSays(open, now, zone)!!.endsWith("已拆封"))
        assertNull(open.text)
        val opened = state.withLetter("let_02", Fixtures.raw("letters-read"), zone)
        assertEquals("愿你在下一个晴朗的傍晚读到这封信时，手边刚好有一杯热茶，窗外刚好起风。", opened.shelf.letters.last().text)
        assertEquals(opened.shelf.letters.last().text, read("letters", from = opened).shelf.letters.last().text)
        assertNull(section("letters", """{"items":[{"id":"x","state":"sealed","text":"早了"}]}""").shelf.letters.single().text)
    }

    // 记忆

    @Test fun whatSheRemembers() {
        val memory = read("recall", "memories-topics", "memories-events", "wechat-archive-events", "wechat-archive-status", "memory-sleep-preview", "elsewhere").memory
        val sensor = memory.found.first()
        assertEquals("你私下跟她说", sensor.from)
        assertTrue(sensor.treasured && !sensor.quiet)
        assertEquals("3 天前", Words.sayAgo(sensor.at!!, now, zone = zone))
        assertEquals("温室与传感器" to 8, memory.topics.first().let { it.title to it.count })
        val thread = memory.threads.first()
        assertEquals("已完成三席盲审与补丁编写，待重启验证。", thread.text)
        assertEquals(2, thread.course.size)
        assertEquals(listOf("采用 3 次退避重试并更换耐低温电池"), thread.settled)
        val chat = memory.wechat.single()
        assertEquals(WeChatState.ONGOING, chat.state)
        assertEquals(listOf("温室自动化小组"), chat.chats)
        assertEquals(FileKind.PATCH, chat.files.single().kind)
        assertEquals("Maya 确认仪表盘告警阈值为 4.5°C", chat.notes.single().text)
        assertEquals("14 分钟前同步", Words.archiveSays(memory.wechatLink!!, now, zone))
        assertEquals(6, memory.wechatLink!!.openChats)
        assertEquals("预计归档 2 条，合并 1 条", Words.nightSays(memory.tidyUp!!))
        assertEquals(listOf(TidyReason.EXPIRED, TidyReason.ALIKE), memory.tidyUp!!.letGo.map { it.why })
        assertEquals(listOf("微信", "飞书"), memory.elsewhere.map { it.app })
        assertTrue(memory.elsewhere.all { it.byKin && it.arrived })
        assertEquals(listOf("她", "对方"), memory.elsewhere.first().let { listOf(it, it.copy(byKin = false)) }.map(Words::speaker))
        val dream = section("recall", """{"memories":[{"text":"楼梯自己调音","basis":"imagined"}]}""", query = mapOf("query" to "")).memory.found.single()
        assertEquals("梦境内容", dream.from)
    }

    @Test fun whatSheHadInMind() {
        val recalled = read("provenance").dialogue.recalled!!
        assertEquals(42L, recalled.turn)
        assertEquals(2, recalled.memories.size)
        assertEquals(RecalledSpan(0, 18, Ref("mem_01")), recalled.spans.first())
        assertEquals(listOf("直接引用", "上下文联想"), recalled.memories.map { it.tier?.word })
        assertTrue(recalled.memories.first().run { mayCorrect && mayQuiet && mayForget && mayLeaveOut && !leftOut && memory.treasured })
    }

    // 人物

    @Test fun peopleAndWhatSheSeesInThem() {
        val people = read("people", "impressions", "contact").people
        assertEquals(listOf("Alex" to true, "Maya" to false, "Liam" to false), people.people.map { it.name to it.isYou })
        assertEquals(listOf("微信", "飞书"), people.people[1].accounts.map { it.app })
        assertEquals("温室自动化小组", people.groups.single().name)
        val card = people.impressions.getValue("person:person_a")
        assertEquals(listOf("你", "Maya", "Liam"), people.people.map(Words::personName))
        assertEquals(listOf("事实记录", "习惯偏好", "重要日期"), ImpressionGroup.entries.filter { card.of(it).isNotEmpty() }.map { it.word })
        assertEquals("建议修改为「偏好暗色烟熏玻璃界面、PC Studio 空间层次与克制细腻的物理弹簧动效」", Words.suggestionSays(card.of(ImpressionGroup.LIKES).single().change!!))
        assertEquals(day("2027-01-03"), card.of(ImpressionGroup.DATES).single().until)
        assertTrue(people.impressions.getValue("person:maya").waiting)
        val retire = section("impressions", """{"person":{"personId":"a","items":[{"id":"x","bucket":"odd","text":"早起","pendingSuggestion":{"action":"retire","reason":"很久没提了"}}]}}""")
            .people.impressions.getValue("a").items.single()
        assertEquals("建议移除此条", Words.suggestionSays(retire.change!!))
        assertEquals("很久没提了", retire.change?.because)
        assertEquals(ImpressionGroup.KNOWN, retire.group)
    }

    @Test fun whetherSheMaySpeakFirst() {
        val people = read("people", "contact").people
        fun says(who: String, from: PeopleState = people) = from.reachOf(Ref(who))?.let { Words.reachSays(it, now) }
        assertEquals("可以主动联系，今日剩余 2 次。", says("person:person_a"))
        assertEquals("可以主动联系，今日剩余 4 次。", says("person:maya"))
        assertEquals("未开启主动联系。", says("person:liam"))
        assertNull(says("nobody"))
        assertEquals("23:00 至 08:00", Words.quietSays(people.rules!!))
        assertEquals("已送达", Words.deliverySays(people.deliveries.single(), now, zone))
        assertEquals("主动联系", people.deliveries.single().kind?.word)
        fun told(reason: String) = section("contact", """{"rules":{"enabled":true,"maxPerDay":4},"people":{"a":{"name":"A"}},"status":{"a":{"state":"waiting","reason":"$reason"}},"activity":{"a":{"reached":["2026-12-30T01:00:00Z"]}}}""")
            .people.let { says("a", it) }
        assertEquals("当前为免打扰时段。", told("quiet-hours"))
        assertEquals("可以主动联系，今日剩余 3 次。", told("some-new-reason"))
    }

    // 工作室

    @Test fun tasksSayWhatTheyWaitFor() {
        val work = read("orchestrator-quota", "work").work
        assertEquals(listOf(2, 2, 1, 1), TaskGroup.entries.map { work.of(it).size })
        val (greenhouse, lease) = work.of(TaskGroup.NEEDS_YOU)
        assertEquals("Codex 等待审批", greenhouse.line)
        assertEquals("三位帮手全部已完成，等待揭晓", lease.line)
        assertEquals("第 14 条写着续租后物业费涨幅随 CPI 浮动，需要我把上限条款草拟进回复邮件吗？", lease.questions.single().text)
        assertEquals(TaskTone.WARM, greenhouse.tone)
        assertEquals("5 小时", Words.taskTime(greenhouse, now, zone))
        assertNull(greenhouse.measure)
        val (heat, photos) = work.of(TaskGroup.UNDER_WAY)
        assertEquals("Gemini 正在拟合 12 月寒潮能耗曲线", heat.line)
        assertEquals("37%", Words.percent(photos.measure!!))
        assertEquals("已整理 1,210 张照片，共 3,310 张", photos.line)
        val lisbon = work.of(TaskGroup.DONE).single()
        assertEquals("已完成" to "已整理四天行程", lisbon.line to lisbon.gist)
        assertEquals("已通过检查", Words.gateSays(lisbon))
        assertEquals("12月28日", Words.taskTime(lisbon, now, zone))
        assertEquals("上季度电费账单核对归档", work.of(TaskGroup.AWAY).single().title)
        assertEquals(greenhouse, work.foremost)
        assertEquals(2, work.waiting)
    }

    @Test fun seatsSayWhatTheyMayDoAndWhatIsLeft() {
        val seats = read("orchestrator-quota", "work").work.tasks.first { it.ref.raw == "work_greenhouse" }.seats
        assertEquals(listOf("Kin 总指挥", "Claude CodeKin 预审", "Codex 逐项审批", "Antigravity 工作区自动", "Gemini 工作区自动，剩余 18%"), seats.map { Words.helperSays(it, now, zone) })
        assertEquals(listOf("K", "C", "X", "A", "G"), seats.map { it.helper.letter })
        assertEquals("Antigravity 正在用昨晚低温日志回放验证这个补丁", seats.single { it.busy != null }.busy!!.says)
        val later = read("work", "orchestrator-quota").work.tasks.first { it.ref.raw == "work_greenhouse" }.seats
        assertEquals(seats, later)
    }

    @Test fun anApprovalIsASentenceAConsequenceAndACommand() {
        val ask = read("work").work.tasks.first().approvals.single()
        assertEquals("Codex", ask.by?.name)
        assertEquals("Codex 想重启温室树莓派上的传感器采集服务", ask.text)
        assertEquals("加载这个补丁，期间读数会暂停一小会儿", ask.consequence)
        assertEquals("systemctl restart greenhouse-poller.service\n（加载 poller.patch，期间读数会暂停约 10 秒）", ask.command?.text)
        assertTrue(ask.isTold)
        assertEquals("the host has not offered it, and nobody claims that it has to be asked each time", false to false, ask.mayAllowForTask to ask.asksEachTime)
        fun ask(fields: String, task: String = "") = section("work", """{"work":[{"id":"t","label":"x","state":"running"$task,"waiting":[{"id":"a",$fields}]}]}""").work.tasks.single().approvals.single()
        fun forTask(fields: String, task: String = "") = ask(""""canAlwaysAllow":true,$fields""", task).mayAllowForTask
        assertTrue(forTask(""""summary":"跑测试","detail":"npm test""""))
        assertFalse(forTask(""""summary":"跑测试","detail":"npm test"""", ""","tainted":"wechat-sensitive""""))
        for (fields in listOf(""""summary":"Codex 请求清理","detail":"rm -rf build"""", """"summary":"推上去","detail":"git push origin main"""",
            """"summary":"看看钥匙","detail":"cat ~/.ssh/id_rsa"""", """"summary":"跑测试","detail":"npm test","highRisk":true""")) assertFalse(fields, forTask(fields))
        assertTrue(ask(""""summary":"跑测试","detail":"npm test","canAlwaysAllow":false""").run { !mayAllowForTask && asksEachTime })
        assertEquals("有个帮手想运行一条命令", ask(""""tool":"ssh_exec"""").text)
        val hidden = ask(""""summary":"Codex 请求读一封信","detail":"cat letter.txt"""", ""","tainted":"wechat-sensitive"""")
        assertFalse(hidden.mayAllowForTask)
        assertEquals("Codex 想做一件事", hidden.text)
        assertNull(hidden.command)
    }

    @Test fun aConfidentialTaskKeepsItsWordsToItself() {
        val task = read("hot-screen").work.tasks.single { it.confidential }
        assertEquals("私密任务", task.title)
        assertEquals("有 1 项操作等待审批", task.line)
        assertEquals(TaskGroup.NEEDS_YOU, task.group)
        val told = section("work", """{"work":[{"id":"t","label":"给医生的信","tainted":"wechat-sensitive","state":"done","result":"写好了","files":[{"path":"letter.md"}],"progress":"3 / 4"}]}""").work.tasks.single()
        assertFalse(told.toString().contains("信") || told.toString().contains("letter") || told.toString().contains("写好了"))
        assertEquals("已完成", told.line)
    }

    @Test fun theHotScreenOnlyMovesTasksItKnows() {
        val full = read("orchestrator-quota", "work")
        val again = read("hot-screen", from = full).work
        assertEquals("Codex 等待审批", again.tasks.first { it.ref.raw == "work_greenhouse" }.line)
        assertNotNull(again.tasks.first { it.ref.raw == "work_greenhouse" }.approvals.single().command)
        assertNotNull(again.tasks.find { it.ref.raw == "work_lisbon" })
        val answered = section("studioActive", """[{"id":"work_greenhouse","label":"x","state":"running","needsApproval":false,"asks":[]}]""", full).work.tasks
        assertEquals(TaskGroup.UNDER_WAY, answered.first { it.ref.raw == "work_greenhouse" }.group)
        assertEquals(5, answered.first { it.ref.raw == "work_greenhouse" }.seats.size)
        // Its answers are still sealed, and only you can open them.
        assertEquals(TaskGroup.NEEDS_YOU, answered.first { it.ref.raw == "work_lease_review" }.group)
        assertEquals("Kin 有待你回复", section("studioActive", """[{"id":"n","label":"新的一件","state":"running","needsApproval":true,"asks":[{"id":"q","kind":"question"}]}]""").work.tasks.single().line)
    }

    @Test fun theRoomShowsAnswersTogetherThenWhatWasSaid() {
        val state = read("work", "work-room")
        assertEquals("work_greenhouse", state.openTask()?.ref?.raw)
        assertNull(KinUiState().openTask())
        val room = state.openRoom()!!
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), room.events.map { it.seq })
        val feed = room.feed()
        assertEquals(4, feed.size)
        val answers = feed.first() as RoomItem.Answers
        assertFalse(answers.sealed)
        assertTrue(answers.complete)
        assertEquals(listOf("Claude Code", "Codex", "Gemini"), answers.answers.map { it.by?.name })
        val claims = answers.weave!!.claims
        assertEquals(listOf("达成共识", "存在分歧", "仅 Gemini 提及"), claims.map { Words.stanceSays(it) })
        val quote = claims.first().quotes.first()
        assertTrue(answers.answers.first { it.seq == quote.seq }.text!!.contains(quote.text))
        assertEquals(1, answers.weave!!.open.size)
        val patch = (feed[2] as RoomItem.Line).event
        assertEquals("补丁" to "poller.patch", patch.files.single().let { it.kind.word to it.name })
        assertEquals(RoomEventKind.STATUS to "Antigravity 正在使用昨晚 02:00–06:00 的真实采样流回放验证这个补丁", (feed[3] as RoomItem.Line).event.let { it.kind to it.text })
        assertEquals(feed.size, feed.map { it.key }.toSet().size)
    }

    @Test fun whoAnswersWhomAndWhoThinksSoTooComesAlong() {
        val open = KinUiState(studio = StudioState(selectedTaskId = "t"))
        val room = section("work/room", """{"generation":1,"events":[{"seq":1,"specialistId":"claude","message":"是电池"},{"seq":2,"specialistId":"codex","message":"对","source_seq":1,"agrees":["kin","gemini"]}]}""", open, mapOf("id" to "t")).work.room!!
        assertEquals(listOf(null, 1L), room.events.map { it.source })
        assertEquals(listOf("Kin", "Gemini"), room.events.last().agrees.map { it.name })
    }

    @Test fun sealedAnswersKeepTheirWordsUntilOpened() {
        val query = mapOf("id" to "work_lease_review")
        val listed = read("work", from = KinUiState(studio = StudioState(selectedTaskId = "work_lease_review")))
        val shut = listed.withSection("work/room", Fixtures.raw("work-room-sealed"), now, query, zone)
        val answers = shut.openRoom()!!.feed().single() as RoomItem.Answers
        assertTrue(answers.sealed && answers.complete)
        assertEquals(3, answers.answers.size)
        assertTrue(answers.answers.all { it.text == null && it.files.isEmpty() })
        assertFalse(shut.work.room.toString().contains("物业费"))
        val opened = shut.copy(work = shut.work.withOpened("work_lease_review", "batch_lease_sealed"))
        assertFalse((opened.openRoom()!!.feed().single() as RoomItem.Answers).sealed)
        val read = opened.withSection("work/room", Fixtures.raw("work-room-sealed"), now, query, zone)
        val revealed = (read.openRoom()!!.feed().single() as RoomItem.Answers).answers
        assertEquals(3, revealed.size)
        assertTrue(revealed.all { !it.text.isNullOrBlank() })
    }

    @Test fun theRoomGrowsUpwardsAndStartsAfreshWithANewRound() {
        val query = mapOf("id" to "t")
        val open = KinUiState(studio = StudioState(selectedTaskId = "t"))
        val first = section("work/room", """{"generation":1,"hasMore":true,"events":[{"seq":5,"specialistId":"kin","message":"好"},{"seq":6,"specialistId":"owner","message":"嗯"},{"seq":7,"specialistId":"codex","retracted":true,"message":"错"}]}""", open, query)
        assertEquals(listOf(false, true), first.work.room!!.events.map { it.byYou })
        assertTrue(first.work.room!!.hasOlder)
        val older = first.withOlderRoom("t", payload("""{"generation":1,"hasMore":false,"events":[{"seq":4,"specialistId":"claude","message":"早"}]}"""), zone)
        assertEquals(listOf(4L, 5L, 6L), older.work.room!!.events.map { it.seq })
        assertFalse(older.work.room!!.hasOlder)
        val polled = section("work/room", """{"generation":1,"hasMore":true,"events":[{"seq":8,"specialistId":"claude","target":"codex","message":"接着做"}]}""", older, query)
        assertFalse(polled.work.room!!.hasOlder)
        assertEquals("Codex", polled.work.room!!.events.last().to?.name)
        val next = section("work/room", """{"generation":2,"events":[{"seq":9,"specialistId":"kin","message":"再来"}]}""", polled, query)
        assertEquals(listOf(9L), next.work.room!!.events.map { it.seq })
        val decided = section("work/room", """{"generation":2,"events":[{"seq":10,"kind":"status","specialistId":"kin-approver","message":"allow","approval":{"reviewer":"human","decision":"allow","action":"ssh_exec"}}]}""", next, query)
        val decision = decided.work.room!!.events.last().decision!!
        assertEquals("你已批准", Words.verdictSays(decision))
        assertNull(decision.what)
    }

    @Test fun whatLiesBesideTheRoom() {
        val room = read("work", "work-room", "steward-checkpoints", "steward-goal", "skills-recipes", "work-output").openRoom()!!
        assertEquals("应用这个补丁之前", room.checkpoints.single().text)
        assertEquals("改动 1 个文件，新增 8 行，删除 1 行", Words.changeSays(room.change!!))
        assertEquals(Goal("连续 2 小时零丢数且回放测试全绿", GoalState.WORKING, 2, null, atMost = 8), room.goal)
        assertEquals("已检查 2 次，尚未达成", Words.goalSays(room.goal!!))
        assertEquals("先回放，再重启", room.recipes.single().title)
        assertTrue(room.output!!.text.contains("Replaying 14,400 samples"))
        assertEquals("允许读取温室项目目录", read("work").work.tasks.first().rules.single().text)
    }

    @Test fun whatAHelperHasLeft() {
        fun rest(row: String) = section("orchestrator/quota", """{"quotas":[{"specialistId":"a",$row}]}""").work.quotas["a"]?.left
        assertEquals(.6f, rest(""""state":"available","remainingPercent":60,"windows":[{"window":"5h","remainingPercent":60},{"window":"weekly","remainingPercent":20}]"""))
        assertEquals(.2f, rest(""""state":"available","windows":[{"window":"5h","remainingPercent":60},{"window":"weekly","remainingPercent":20}]"""))
        assertEquals(0f, rest(""""state":"limited""""))
        assertNull(rest(""""state":"unknown""""))
        assertNull(rest(""""state":"available","remainingPercent":60,"stale":true"""))
    }

    // 对话

    @Test fun whatStandsBesideTheConversation() {
        val link = ConnectivitySnapshot(isValidatedInternet = true, macOnline = true, lastCheckedMs = 1)
        val broken = listOf(link.copy(isValidatedInternet = false), link.copy(lastCheckedMs = 0), link.copy(macOnline = false))
        assertEquals(listOf(null, "回复中"), listOf(false, true).map { Words.chatSays(it, link) })
        assertEquals(listOf("无网络", "连接中", null), broken.map { Words.chatSays(false, it) })
        assertNull(Words.connection(link))
        assertEquals(listOf("当前无网络，先看缓存内容", "连接中", "家里电脑离线，先看缓存内容"), broken.map { Words.connection(it) })
        assertEquals("12月30日 周三", Words.sayDateLine(now, zone))
    }

    @Test fun whatCameOfThinkingSomebodyOver() {
        fun says(raw: String) = Words.refreshSays(payload(raw).parseImpressionRefresh("a"), "Maya")
        assertEquals("Maya 已更新", says("""{"ok":true,"refreshed":["a"]}"""))
        assertEquals("Maya 已更新", says("""{"ok":true,"refreshed":["a"],"batchesRun":2}"""))
        assertEquals("Maya 整理失败，请重试", says("""{"ok":true,"failed":["a"],"details":{"a":{"reason":"TIMEOUT_42"}}}"""))
        assertEquals("还有未整理完的内容，请继续", says("""{"ok":true,"hasMore":true,"batchesRun":3}"""))
        assertEquals("均已是最新", says("""{"ok":true,"skipped":["a"]}"""))
        assertEquals("正在整理印象", Words.refreshSays(ImpressionRefreshUi(running = true)))
        assertNull(Words.refreshSays(ImpressionRefreshUi()))
    }

    // 设置

    @Test fun theHouse() {
        val house = read("health", "channels", "rhythm").house
        assertEquals("运行正常" to "刚刚检查过", Words.healthSays(house.health!!, now, zone) to Words.checkedSays(house.health!!, now, zone))
        assertEquals("均已连接", Words.channelsSay(house))
        assertEquals(AppLink.CONNECTED to AppLink.CONNECTED, house.wechat to house.feishu)
        assertEquals(Voice(true, true, VoiceTone.STELLA, hasDeepSeekKey = true), house.voice)
        assertEquals(Pace.EVEN, house.pace)
        assertEquals(setOf(Pace.LIVELY, Pace.EVEN, Pace.SPARING), house.rhythms.keys)
        val kept = read("settings", "talk").house
        assertEquals("every switch is known", Feature.entries.toSet(), kept.features.keys)
        assertEquals(AnswerWay.AS_SHE_LIKES to true, kept.answers to kept.tires)
        assertTrue(kept.character!!.text.isNotBlank())
        val crew = read("orchestrator-config").work.crew!!
        assertEquals(listOf("Claude", "Codex", "AGY", "Gemini"), crew.helpers.map { it.helper.name })
        assertEquals(Tier.ASK_YOU, crew.helpers.single { it.helper.name == "Codex" }.tier)
        assertTrue(crew.together && crew.apart && crew.version == 4 && crew.veiled)
        val codexAt = { files: Array<String> -> read(*files).work.tasks.flatMap { it.seats }.filter { it.helper.name == "Codex" }.map { it.tier } }
        assertEquals("who has no rule in a task goes by the general one", listOf(true, true),
            listOf(arrayOf("work", "orchestrator-config"), arrayOf("orchestrator-config", "work")).map { null !in codexAt(it) })
        val asleep = section("health", """{"frozen":{"since":"2026-12-30T01:00:00Z","until":"2026-12-31T00:00:00Z"},"problems":[{"key":"k","title":"手机连不上","todo":"看看网络"}]}""").house.health!!
        assertEquals("已暂停，明天 08:00 恢复", Words.healthSays(asleep, now, zone))
        assertEquals("看看网络", asleep.troubles.single().advice)
        assertNull(section("rhythm", """{"preset":"turbo"}""").house.pace)
        assertEquals(AppLink.OFF, section("channels", """{"feishu":null}""").house.feishu)
    }
}
