package dev.kinbridge.ui.actions

import dev.kinbridge.data.local.OutboxItemEntity
import dev.kinbridge.network.requestBody
import dev.kinbridge.network.relayFixture
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okio.Buffer
import dev.kinbridge.ui.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

/** The relay hands every request on unchanged, so the phone has to send what the web sends: web-asks.json, written by same-asks/record.mjs. */
class SameAsksTest {
    @Test fun unlogSendsCycleAndDate() {
        val ask = DayRequests.unlogCycle("period", day(12, 28))
        assertEquals("calendar", ask.route)
        assertEquals(Json.parseToJsonElement("""{"kind":"cycle","action":"unlog","id":"period","date":"2026-12-28"}"""), ask.body)
    }

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 30)
    private val request = "request-1"
    private fun day(month: Int, day: Int, year: Int = 2026) = LocalDate.of(year, month, day)

    private val task = WorkTask(Ref("work_1"), "温室", TaskState.RUNNING, generation = 2, configVersion = 4, together = true)
    private val codex = Seat(Helper(Ref("codex"), "Codex", "X"), tier = Tier.ASK_YOU, rev = 3)
    private val approval = Approval(Ref("appr_1"), task.ref, null, "重启", null, null, mayAllowForTask = true)
    private val memory = Memory(Ref("mem_1"), "住在多伦多", null, null, treasured = false, quiet = false, kind = Ref("fact"))
    private fun story(id: String, revision: Int) = EventThread(Ref(id), "丢数", null, null, null, persistentListOf(), persistentListOf(), persistentListOf(), revision)
    private fun wechat(id: String, revision: Int) = WeChatEvent(Ref(id), "合同", null, null, persistentListOf(), persistentListOf(), persistentListOf(), persistentListOf(),
        null, null, persistentListOf(), revision)
    private val daily = DayHandles(daily = Ref("daily_1"))
    private val reminder = DayHandles(reminder = Ref("rem_1"))
    private val span = DayHandles(span = Ref("mark_1"))
    private val routine = Ref("sch_1")
    private val cycle = Ref("cyc_1")
    private val maya = Ref("person:maya")
    private val owner = Ref("person:person_a")
    private val impression = Impression(Ref("imp_1"), ImpressionGroup.KNOWN, "", null, null, null, null)
    private val book = payload("""{"people":[
        {"id":"person:person_a","name":"Alex","role":"owner","proactive":true,"accounts":{"wechat":"@alex"},"calledAs":{"person:maya":"玛雅"}},
        {"id":"person:maya","name":"Maya","role":"contact","proactive":true,"accounts":{"feishu":"U1"},"nicknames":["小玛"]}],
        "groups":[{"id":"group:g","name":"温室","chats":{"wechat":"g1"},"chime":true}],"strangers":[]}""").parsePeoplePage(PeopleState(), zone).directory!!
    private val rhythm = payload("""{"presets":{"active":{"interactionSettleSeconds":10,"idleMinMinutes":15,"idleMaxMinutes":45,"idleQuietMinutes":120,"coalesceDelivery":true,
        "enrichmentSettleMinutes":10,"concernStaleDays":5}}}""").parseRhythm(HouseState()).rhythms.getValue(Pace.LIVELY)

    /** Words for a room leave through the outbox, which knows the start of the task and the number of the request. */
    private fun told(ask: Ask, rev: Int? = null) =
        ask.copy(body = OutboxItemEntity(request, "WORK_TELL", ask.route, ask.body.toString(), 2, rev, 0, null, "QUEUED", 0, 0).requestBody())

    private val asks: Map<String, Ask> = mapOf(
        "reading" to NowRequests.reading,
        "correct" to NowRequests.correct(OwnerAxisName.ENERGY, OwnerBand.LOW, "没睡好"),
        "correct without a note" to NowRequests.correct(OwnerAxisName.LOAD, OwnerBand.HIGH, null),
        "take one back" to NowRequests.takeBack(OwnerAxisName.COMPANY),
        "take all back" to NowRequests.takeBack(null),
        "not today" to NowRequests.notToday(true),

        "a month" to DayRequests.month(YearMonth.of(2026, 12), zone),
        "the week to come" to DayRequests.ahead(today, zone),
        "the story of a day" to DayRequests.story(today),
        "add a plan" to DayRequests.add(DayDraft.Daily("寄信", day(12, 31), LocalTime.of(9, 30), early = 15), zone),
        "add a plan without an hour" to DayRequests.add(DayDraft.Daily("寄信", day(12, 31)), zone),
        "add a reminder" to DayRequests.add(DayDraft.Reminder("喝水", day(12, 31), LocalTime.of(15, 0)), zone),
        "add a span" to DayRequests.add(DayDraft.Span("去海边", day(1, 2, 2027), day(1, 5, 2027)), zone),
        "change a plan" to DayRequests.change(daily, DayDraft.Daily("寄两封信", day(12, 31), LocalTime.of(10, 0), Ref("own"), 5), zone)!!,
        "take the hour from a plan" to DayRequests.change(daily, DayDraft.Daily("寄信", day(12, 31), null, Ref("own"), 0), zone)!!,
        "change a reminder" to DayRequests.change(reminder, DayDraft.Reminder("喝茶", day(12, 31), LocalTime.of(16, 0), day(1, 2, 2027), maya, 10), zone)!!,
        "change a span" to DayRequests.change(span, DayDraft.Span("去山里", day(1, 3, 2027), day(1, 6, 2027), owner, 0), zone)!!,
        "move a plan" to DayRequests.move(daily, day(1, 1, 2027), LocalTime.of(8, 0), null, zone)!!,
        "move a reminder" to DayRequests.move(reminder, day(1, 1, 2027), LocalTime.of(8, 0), null, zone)!!,
        "move a span" to DayRequests.move(span, day(1, 4, 2027), null, "2027-01-07", zone)!!,
        "finish a plan" to DayRequests.finish(Ref("daily_1"), true),
        "remove a plan" to DayRequests.remove(daily)!!,
        "remove a reminder" to DayRequests.remove(reminder)!!,
        "remove a span" to DayRequests.remove(span)!!,
        "remove something scheduled" to DayRequests.remove(DayHandles(schedule = routine))!!,
        "add a routine" to DayRequests.addRoutine("晨跑", Beats(LocalTime.of(7, 30)), null),
        "change a routine" to DayRequests.changeRoutine(routine, "夜跑", Beats(LocalTime.of(20, 0), persistentSetOf(DayOfWeek.THURSDAY, DayOfWeek.MONDAY)), maya),
        "pause a routine" to DayRequests.runRoutine(routine, false),
        "skip a routine" to DayRequests.skipRoutine(routine, true),
        "skip it after all not" to DayRequests.skipRoutine(routine, false),
        "remove a routine" to DayRequests.removeRoutine(routine),
        "add a cycle" to DayRequests.addCycle(CycleChange("生理期", null, 28, 5, Lead.Hers, LocalTime.of(9, 30), "备好热水袋"), day(12, 7)),
        "log a day" to DayRequests.logCycle(cycle, day(12, 28)),
        "change a cycle" to DayRequests.changeCycle(cycle, CycleChange("生理期", maya, 30, 6, Lead.Days(2), LocalTime.of(8, 0), "")),
        "change only its length" to DayRequests.changeCycle(cycle, CycleChange(length = 27)),
        "leave the time to her" to DayRequests.changeCycle(cycle, CycleChange(lead = Lead.Hers)),
        "pause a cycle" to DayRequests.restCycle(cycle, true),
        "remove a cycle" to DayRequests.removeCycle(cycle),
        "let a wish go" to DayRequests.letGo(Ref("wish_1")),

        "take an outing back" to ShelfRequests.stop(OutingKind.WANDER),
        "stop making" to ShelfRequests.stop(OutingKind.MAKE),
        "the way she goes out" to ShelfRequests.explore(ExploreChange(false, listOf("植物", "老唱片"), OutingPace.SOMETIMES, 90)),
        "let her stay in" to ShelfRequests.explore(ExploreChange(resting = true)),
        "answer a diary page" to ShelfRequests.answerDiary(Ref("ref_1"), "我也喜欢那天"),
        "seal a letter" to ShelfRequests.seal("给一年后的你", day(6, 1, 2027)),
        "open a letter" to ShelfRequests.open(Ref("letter_1")),
        "add a sticker" to ShelfRequests.addSticker("data:image/png;base64,iVBORw0KGgo=", "困了", listOf("猫", "晚安"), "cat.png"),
        "change a sticker" to ShelfRequests.changeSticker(Ref("meme_1"), "醒了", listOf("猫")),
        "remove a sticker" to ShelfRequests.removeSticker(Ref("meme_1")),
        "take a trait back" to ShelfRequests.takeBackTrait(Ref("trait_1"), 3, "其实喜欢早起", "说反了"),
        "take a trait back without words" to ShelfRequests.takeBackTrait(Ref("trait_1"), 3, null, null),
        "tidy the traits" to ShelfRequests.tidyTraits,

        "search" to MemoryRequests.search("温室"),
        "correct a memory" to MemoryRequests.correct(memory, "住在温哥华"),
        "topics" to MemoryRequests.topics,
        "stories" to MemoryRequests.threads(),
        "some stories" to MemoryRequests.threads("温室", 20),
        "a story" to MemoryRequests.thread(Ref("ev_1")),
        "correct a story" to MemoryRequests.correctThread(story("ev_1", 3), "温室丢数", "凌晨两点开始", "时间不对"),
        "join stories" to MemoryRequests.joinThread(story("ev_1", 3), story("ev_2", 2), "同一件事"),
        "treasure a memory" to MemoryRequests.act(memory, MemoryRequests.Act.TREASURE),
        "hush a memory" to MemoryRequests.act(memory, MemoryRequests.Act.HUSH),
        "unhush a memory" to MemoryRequests.act(memory, MemoryRequests.Act.UNHUSH),
        "forget a memory" to MemoryRequests.act(memory, MemoryRequests.Act.FORGET),
        "what the night would do" to MemoryRequests.tidyPreview(),
        "tidy up" to MemoryRequests.tidyUp,
        "bring one back" to MemoryRequests.bringBack(Ref("arch_1")),
        "wechat stories" to MemoryRequests.wechat(everything = true),
        "wechat stories put away" to MemoryRequests.wechat(WeChatState.AWAY, "合同"),
        "a wechat story" to MemoryRequests.wechatEvent(Ref("tg_1")),
        "correct a wechat story" to MemoryRequests.changeWeChat(wechat("tg_1", 4), "续租", "等房东回话"),
        "put a wechat story away" to MemoryRequests.changeWeChat(wechat("tg_1", 4), state = WeChatState.AWAY),
        "join wechat stories" to MemoryRequests.joinWeChat(wechat("tg_2", 2), listOf(wechat("tg_1", 4)), "同一份合同"),
        "how the old chats are" to MemoryRequests.wechatStatus,
        "look into the chats" to MemoryRequests.syncWeChat,

        "people" to PeopleRequests.people,
        "save people" to PeopleRequests.person(book, maya, PersonChange(mayReachOut = false)),
        "add a person" to PeopleRequests.person(book, null, PersonChange("Liam", accounts = mapOf("feishu" to "U2"))),
        "contact" to PeopleRequests.contact,
        "rules" to PeopleRequests.rules(RulesChange(true, 23f, 7.5f, 3, 60, true, zone)),
        "one rule" to PeopleRequests.rules(RulesChange(perDay = 2)),
        "try a delivery again" to PeopleRequests.delivery(Ref("del_1"), DeliveryAct.RETRY),
        "cancel a delivery" to PeopleRequests.delivery(Ref("del_1"), DeliveryAct.CANCEL),
        "it arrived" to PeopleRequests.delivery(Ref("del_1"), DeliveryAct.ARRIVED),
        "it did not arrive" to PeopleRequests.delivery(Ref("del_1"), DeliveryAct.NOT_ARRIVED),
        "clear a wait" to PeopleRequests.clearWait(maya),
        "impressions" to PeopleRequests.impressions,
        "add an impression" to PeopleRequests.impression(maya, ImpressionDraft(ImpressionGroup.LATELY, "在搬家", day(12, 28), day(1, 15, 2027), "问起房子"), null),
        "change an impression" to PeopleRequests.impression(maya, ImpressionDraft(ImpressionGroup.LIKES, "喜欢早起"), Ref("imp_1")),
        "remove an impression" to PeopleRequests.forget(maya, impression),
        "take a suggestion" to PeopleRequests.suggestion(maya, impression.ref, true),
        "leave a suggestion" to PeopleRequests.suggestion(maya, impression.ref, false),
        "think again of somebody" to PeopleRequests.refresh(maya),

        "tasks" to StudioRequests.list,
        "a room" to StudioRequests.room("work_1"),
        "the crew" to StudioRequests.crew,
        "send it as it is" to StudioRequests.veil(payload("""{"swarmEnabled":true,"claudeCnDesensitize":true,"specialists":[{"id":"codex","enabled":true}],"configVersion":4}"""), on = false),
        "what is left" to StudioRequests.quotas,
        "stop" to StudioRequests.stop(task),
        "put away" to StudioRequests.away(task, true),
        "take out" to StudioRequests.away(task, false),
        "rename" to StudioRequests.rename(task, "温室"),
        "stop one run" to StudioRequests.stopRun(task, Ref("run_1")),
        "clear the rules" to StudioRequests.clearRules(task),
        "open what was sealed" to StudioRequests.unseal("work_1", "batch_1", 2),
        "the output of a run" to StudioRequests.output(task, Ref("run_1"), 0),
        "more of the output" to StudioRequests.output(task, Ref("run_1"), 4000),
        "how far a helper may go" to StudioRequests.seat(task, codex, Tier.ASK_KIN, 4, request),
        "allow once" to StudioRequests.answer(approval, 2, allow = true, forTask = false),
        "allow for the task" to StudioRequests.answer(approval, 2, allow = true, forTask = true),
        "say no" to StudioRequests.answer(approval, 2, allow = false, forTask = true),
        "answer a question" to StudioRequests.reply(Question(Ref("ask_1"), task.ref, kinHelper, null, null), 2, "好", request),
        "tell everybody" to told(StudioRequests.tell("work_1", "先看日志", together = true, to = Ref("all"), nod = false)),
        "tell one helper" to told(StudioRequests.tell("work_1", "先看日志", together = true, to = Ref("codex"), nod = true), rev = 3),
        "tell the only helper" to told(StudioRequests.tell("work_1", "先看日志", together = false, to = null, nod = false)),
        "launch" to StudioRequests.launch(NewTask("整理相册"), request),
        "launch in a folder" to StudioRequests.launch(NewTask("修好轮询", "轮询", Ref("/workspace/greenhouse-pi"), listOf(Ref("codex"), Ref("gemini")), apart = true, independent = true, tier = Tier.ASK_KIN, configVersion = 9), request),
        "points in time" to StudioRequests.points(task.ref),
        "what going back would change" to StudioRequests.points(task.ref, Ref("tree_1")),
        "go back" to StudioRequests.goBack("work_1", "tree_1"),
        "the goal" to StudioRequests.goal(task.ref),
        "set a goal" to StudioRequests.setGoal(task.ref, "测试全绿", 12),
        "rest the goal" to StudioRequests.goal(task.ref, StudioRequests.GoalAct.PAUSE),
        "go on with the goal" to StudioRequests.goal(task.ref, StudioRequests.GoalAct.RESUME),
        "drop the goal" to StudioRequests.goal(task.ref, StudioRequests.GoalAct.CLEAR),
        "recipes" to StudioRequests.recipes(task.ref),
        "keep a recipe" to StudioRequests.keepRecipe(task.ref, Ref("recipe_1")),

        "what came to mind" to TalkRequests.recalled(Ref("app"), Ref("msg_1"), 42),
        "leave a memory out" to TalkRequests.leaveOut(Ref("app"), Ref("mem_1"), true),
        "treasure what was said" to TalkRequests.remember(Ref("app"), Ref("msg_1"), SaidAct.TREASURE),
        "hush what was said" to TalkRequests.remember(Ref("app"), Ref("msg_1"), SaidAct.HUSH),
        "unhush what was said" to TalkRequests.remember(Ref("app"), Ref("msg_1"), SaidAct.UNHUSH),
        "forget what was said" to TalkRequests.remember(Ref("app"), Ref("msg_1"), SaidAct.FORGET),
        "correct what was said" to TalkRequests.correct(Ref("app"), Ref("msg_1"), "是周四"),
        "whisper" to TalkRequests.whisper("睡不着", listOf(ShutterTurnUi("user", "在吗"), ShutterTurnUi("assistant", "在"))),
        "read out" to TalkRequests.speak("晚安", null),
        "try a voice" to TalkRequests.speak("晚安", HouseRequests.tone(VoiceTone.TIDE)),

        "rhythm" to HouseRequests.rhythm,
        "a livelier pace" to HouseRequests.pace(Pace.LIVELY, rhythm),
        "settings" to HouseRequests.settings,
        "no more dreams" to HouseRequests.feature(Feature.DREAMS, false),
        "cards of people" to HouseRequests.feature(Feature.IMPRESSIONS, true),
        "her character" to HouseRequests.character("温柔一点"),
        "talk" to HouseRequests.talk,
        "answer as she likes" to HouseRequests.talk(AnswerWay.AS_SHE_LIKES, null),
        "she gets tired" to HouseRequests.talk(null, true),
        "channels" to HouseRequests.channels,
        "a voice" to HouseRequests.voice(VoiceTone.STELLA),
        "no voice" to HouseRequests.voice(null),
        "another place" to HouseRequests.look(LookChange(scene = "winter-1", followDate = false)),
        "hold the hour" to HouseRequests.look(LookChange(hour = Held(18.5f))),
        "let the hour go" to HouseRequests.look(LookChange(hour = Held(null))),
        "hold the weather" to HouseRequests.look(LookChange(weather = Held("snow"))),
        "frosted glass" to HouseRequests.look(LookChange(surface = "frosted")),
        "still" to HouseRequests.look(LookChange(motion = "still")),
        "health" to HouseRequests.health,
        "look after her" to HouseRequests.check,
        "rest until" to HouseRequests.rest(day(12, 31).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()),
        "rest" to HouseRequests.rest(null),
        "wake her" to HouseRequests.wake,
    )

    private val web = Json.parseToJsonElement(javaClass.getResource("/web-asks.json")!!.readText()).jsonObject
    /** 23 and 23.0 are one number, and the order of the fields is nobody's concern. */
    private fun JsonElement.plainly(): JsonElement = when (this) {
        is JsonObject -> JsonObject(mapValues { it.value.plainly() })
        is JsonArray -> JsonArray(map { it.plainly() })
        is JsonPrimitive -> if (isString) this else doubleOrNull?.let(::JsonPrimitive) ?: this
    }

    @Test fun thePhoneSendsWhatTheWebSends() = runTest {
        assertEquals(160, web.size)
        val requests = mutableListOf<Request>()
        val relay = relayFixture { requests += it; 200 to "{}" }
        for ((name, row) in web) {
            val sent = row.jsonObject
            val ask = asks.getValue(name)
            if (ask.body == null) relay.getJson(ask.route, ask.query)
            else relay.postJson(ask.route, ask.body.toString(), request)
            val actual = requests.single()
            requests.clear()
            assertEquals("$name: the path", "/api/v1/app/kin/" + sent.getValue("path").jsonPrimitive.content, actual.url.encodedPath)
            assertEquals("$name: the query", sent.getValue("query").jsonObject.mapValues { it.value.jsonPrimitive.content },
                actual.url.queryParameterNames.associateWith { actual.url.queryParameterValues(it).single() })
            assertEquals("$name: the method", sent.getValue("method").jsonPrimitive.content, actual.method)
            val body = actual.body?.let { Json.parseToJsonElement(Buffer().apply { it.writeTo(this) }.readUtf8()) } ?: JsonNull
            assertEquals("$name: the body", sent.getValue("body").plainly(), body.plainly())
        }
    }

    @Test fun noRequestIsLeftOutOnEitherSide() = assertEquals(web.keys, asks.keys)

    @Test fun whatIsOnlyForThePhoneStaysHere() {
        val ask = TalkRequests.recalled(Ref("app"), Ref("m"), 42)
        assertFalse("sessionSeq" in ask.query)
        assertEquals("42", ask.told["sessionSeq"])
        assertEquals("温室", MemoryRequests.search("温室").told["query"])
    }
    @Test fun addingProgressKeepsTheRevisionAndBulkRefreshOmitsPersonId() {
        val change = MemoryRequests.progress(wechat("e", 7), "已签好")
        assertEquals("wechat-archive/event/update", change.route)
        assertEquals(payload("""{"eventId":"e","expectedRevision":7,"addProgress":{"note":"已签好"}}"""), change.body)
        assertEquals(emptyObject, PeopleRequests.refresh().body)
    }

    @Test fun talkingIsThePhonesOwnWay() {
        assertEquals(payload("""{"text":"在吗"}"""), TalkRequests.say("在吗", null).body)
        assertEquals(payload("""{"text":"好","replyToSeq":42}"""), TalkRequests.say("好", 42).body)
        assertEquals("app/chat/send", TalkRequests.say("好", 42).route)
    }
    @Test fun aLoneNodIsNeverWidened() {
        val once = approval.copy(mayAllowForTask = false)
        assertEquals("once", StudioRequests.answer(once, 2, allow = true, forTask = true).body!!.str("scope"))
        assertEquals("false", StudioRequests.tell("w", "x", together = true, to = null, nod = true).body!!.str("approveHuman"))
    }
    @Test fun aBookOfPeopleLosesNothingThePhoneDoesNotKnow() {
        val odd = Directory(listOf(payload("""{"id":"a","name":"甲","secret":{"x":1},"accounts":{"wechat":"@a","fax":"7"}}""")), listOf(payload("""{"id":"g","name":"群","old":true}""")))
        val body = PeopleRequests.person(odd, Ref("a"), PersonChange(name = "乙", accounts = mapOf("wechat" to " ", "feishu" to "U"))).body!!
        assertEquals(payload("""{"id":"a","name":"乙","secret":{"x":1},"accounts":{"fax":"7","feishu":"U"}}"""), body.rows("people").single())
        assertEquals(odd.groups, body.rows("groups"))
        assertEquals(emptyList<JsonObject>(), PeopleRequests.without(odd, Ref("a")).body!!.rows("people"))
        assertEquals(payload("""{"id":"g","name":"群","old":true,"chime":true}"""), PeopleRequests.group(odd, Ref("g"), GroupChange(mayJoinIn = true)).body!!.rows("groups").single())
    }
    @Test fun everyBeatThatCanBeSetCanBeRead() {
        val daily = Beats(LocalTime.of(7, 5))
        val some = Beats(LocalTime.of(20, 0), persistentSetOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY))
        for (beat in listOf(daily, some)) assertEquals(beat, beatsOf(DayRequests.rule(beat)))
        assertEquals(daily, beatsOf("daily 07:05"))
        assertEquals(some, beatsOf("weekly 1,7 20:00"))
        assertEquals(some, beatsOf("RRULE:FREQ=WEEKLY;INTERVAL=1;BYDAY=SU,MO;BYHOUR=20"))
        for (rule in listOf(null, "", "weekly 20:00", "FREQ=MONTHLY;BYHOUR=9", "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO;BYHOUR=9", "FREQ=DAILY;BYHOUR=25", "FREQ=DAILY;COUNT=1;BYHOUR=9", "每天 08:30"))
            assertNull("$rule stays as she wrote it", beatsOf(rule))
        assertEquals("每周一、日 20:00", Words.ruleSays(DayRequests.rule(some)))
    }

    @Test fun launchCarriesTheRoundAndAllSeatModesInOneRequest() {
        val ask = StudioRequests.launch(NewTask("一起看", helpers = listOf(Ref("a"), Ref("b")),
            independent = true, tier = Tier.ASK_YOU, configVersion = 4), "launch")
        assertEquals("work/launch", ask.route)
        assertEquals("apart", ask.told["round"])
        assertEquals("4", ask.told["expectedConfigVersion"])
        assertEquals(payload("""{"a":"human-approve","b":"human-approve"}"""), ask.body!!["seatModes"])
        val all = StudioRequests.tell("room", "一起看", true, Ref("all"), true)
        assertEquals("all", all.told["target"])
        assertEquals("true", all.told["structuredTarget"])
        assertEquals("false", all.told["approveHuman"])
    }

    @Test fun onlyTheSameMessageToTheSameRecipientResolvesAConflict() {
        val ask = StudioRequests.tell("r", "明天见", true, Ref("all"), false)
        val old = OutboxItemEntity("id", "WORK_TELL", ask.route, ask.body.toString(), 4, null, 1, null, "CONFLICT", 0, 0)
        assertTrue(old.matchesConflict("r", "明天见", Ref("all")))
        assertFalse(old.matchesConflict("r", "新内容", Ref("all")))
        assertFalse(old.matchesConflict("r", "明天见", null))
        assertFalse(old.matchesConflict("other", "明天见", Ref("all")))
    }

    @Test fun deferredRemovalKeepsOtherDirectoryChanges() {
        val later = PeopleRequests.remove(Ref("a"))
        val fresh = payload("""{"people":[{"id":"a"},{"id":"b","name":"新名字"}],"groups":[{"id":"g"}]}""")
        val body = PeopleRequests.removalBody(fresh, later.told.getValue("removeId"))
        assertEquals("新名字", body.rows("people").single().str("name"))
        assertEquals(fresh["groups"], body["groups"])
        assertThrows(java.io.IOException::class.java) { PeopleRequests.removalBody(emptyObject, "a") }
    }
}
