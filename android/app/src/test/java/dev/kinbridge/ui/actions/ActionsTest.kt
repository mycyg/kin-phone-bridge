package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.Fixtures.read
import dev.kinbridge.ui.Fixtures.today
import dev.kinbridge.ui.Fixtures.zone
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.*
import kotlin.coroutines.EmptyCoroutineContext

/** The pages' actions on the state the fixtures make, without a view model and without a network. */
@OptIn(ExperimentalCoroutinesApi::class)
class ActionsTest {
    private class Phone(private val scope: TestScope, start: KinUiState) : StudioDesk, TalkDesk {
        val layers = LayeredState(start)
        val sent = mutableListOf<Ask>()
        val asked = mutableListOf<Ask>()
        val said = mutableListOf<String>()
        val reread = mutableListOf<Ask>()
        private val host = object : Host {
            override suspend fun send(ask: Ask): JsonObject { sent += ask; trouble?.let { throw it }; return payload(answer) }
            override suspend fun read(ask: Ask): (KinUiState) -> KinUiState { reread += ask; return { it } }
        }
        private val keep = object : Keep {
            private val saved = mutableMapOf<String, Ask>()
            override suspend fun put(id: String, ask: Ask, until: Long) { saved[id] = ask }
            override suspend fun deliver(id: String, anew: (suspend () -> Ask)?) = host.send(anew?.invoke() ?: saved.remove(id)!!)
            override suspend fun take(id: String) = true
        }
        val deeds = Deeds(scope.backgroundScope, layers, host, keep, EmptyCoroutineContext, { scope.testScheduler.currentTime }) { said += it }
        val opened = mutableListOf<String?>()
        val told = mutableListOf<Triple<String, Ref?, Boolean>>()
        var answer = "{}"
        var trouble: Throwable? = null
        override val state get() = layers.value
        override val now = Fixtures.now
        override val zone: ZoneId = Fixtures.zone
        override fun act(deed: Deed) = deeds.act(deed)
        override fun later(deed: Deed, say: String, onTheSpot: Boolean) = deeds.later(deed, say, onTheSpot)
        override fun read(ask: Ask): Job = scope.backgroundScope.launch { asked += ask }
        override suspend fun ask(ask: Ask): JsonObject = payload(answer).also { asked += ask }
        override fun change(change: (KinUiState) -> KinUiState) = layers.update(change)
        override fun write(kind: String, ask: Ask, done: suspend () -> Unit): Job = scope.backgroundScope.launch { sent += ask; done() }
        override fun refuse(text: String) = layers.update { it.copy(error = text) }
        override fun openTask(id: String?) { opened += id }
        override fun lookAgain(id: String) = Unit
        override fun tell(id: String, text: String, to: Ref?, nod: Boolean): Job? { told += Triple(text, to, nod); return null }
        override suspend fun locate(turn: ChatTurnUi) = turn.message?.let { TurnAddress(turn.session!!, it) }
        override fun launch(doing: Words.Doing, block: suspend () -> Unit): Job = scope.backgroundScope.launch { block() }
    }
    private fun with(vararg files: String, test: suspend TestScope.(Phone) -> Unit) = runTest(UnconfinedTestDispatcher()) { test(Phone(this, read(*files))) }

    @Test fun restorationRequiresAnActualMemory() = with { phone ->
        val one = TidyItem(Ref("m"), "雨天", null, Ref("a"))
        val night = TidyUp(1, persistentListOf(one), persistentListOf(), true)
        phone.change { it.copy(memory = MemoryState(tidyUp = night)) }
        var removed = false
        for (response in listOf("""{"restored":null}""", """{"ok":false,"restored":{}}""")) {
            phone.answer = response
            MemoryActions(phone).bringBack(one) { removed = true }!!.join()
            assertFalse(removed)
            assertEquals(one, phone.state.memory.tidyUp!!.letGo.single())
            assertNotEquals("已恢复", phone.said.last())
        }
        phone.answer = """{"restored":{"id":"m"}}"""
        MemoryActions(phone).bringBack(one) { removed = true }!!.join()
        assertTrue(removed)
        assertTrue(phone.state.memory.tidyUp!!.letGo.isEmpty())
        assertEquals("已恢复", phone.said.last())
    }

    @Test fun herTroublesAreReadWhenSomebodyLooks() = with("home") { phone ->
        NowActions(phone).readHealth()
        assertEquals(listOf(HouseRequests.health), phone.asked)
        assertTrue(phone.sent.isEmpty())
    }

    @Test fun sheSaysItCameAndTakesItBack() = with("calendar") { phone ->
        val days = DayActions(phone)
        fun period() = phone.state.days.cycles.single { it.isPeriod }
        val before = period()
        days.log(before)
        assertEquals("已保存", phone.state.offers.single().text)
        assertEquals(1, period().day(today))
        assertEquals("来的第 1 天", Words.cycleUnder(period(), today))
        assertEquals("the sentence tells how long it stays", "大概到${Words.sayDay(today.plusDays(4), today)}。", Words.cycleSays(period(), today))
        assertEquals("the next one is worked out from today", today.plusDays(before.length.toLong()), period().next)
        assertTrue(phone.deeds.takeBack(phone.state.offers.single().id))
        assertEquals(before, period())
        advanceTimeBy(60_000)
        assertTrue(phone.sent.isEmpty())

        days.log(before, today.minusDays(2))
        assertEquals(3, period().day(today))
        phone.deeds.pageLeft()
        advanceTimeBy(6001)
        assertEquals(today.minusDays(2).toString(), phone.sent.single().told["date"])
        days.log(period(), today.plusDays(1))
        assertEquals("what is still to come has not come", 1, phone.sent.size)
    }

    @Test fun aRemovedCycleTakesItsReminderAlong() = with("calendar") { phone ->
        val period = phone.state.days.cycles.single { it.isPeriod }
        assertTrue(phone.state.days.items.any { it.handles.cycle == period.ref })
        DayActions(phone).removeCycle(period)
        assertTrue(phone.state.days.items.none { it.handles.cycle == period.ref } && phone.state.days.cycles.none { it.ref == period.ref })
        phone.deeds.takeBack(phone.state.offers.single().id)
        assertTrue(phone.state.days.items.any { it.handles.cycle == period.ref })
    }

    @Test fun daysAreWrittenChangedMovedAndFinished() = with("calendar") { phone ->
        val days = DayActions(phone)
        val count = phone.state.days.items.size
        days.add(DayDraft.Daily("寄信", today.plusDays(1), LocalTime.of(9, 30)))
        assertEquals(count + 1, phone.state.days.items.size)
        val battery = phone.state.days.items.first { it.handles.daily != null && it.start != null }
        assertTrue(days.move(battery, today.plusDays(2), LocalTime.of(8, 0)))
        val moved = phone.state.days.items.single { it.ref == battery.ref && it.handles == battery.handles }
        assertEquals(today.plusDays(2).atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), moved.start)
        assertEquals("the words stay with the host", null, phone.sent.last().told["title"])
        days.finish(battery)
        assertEquals((!battery.done).toString(), phone.sent.last().told["done"])
        assertEquals(!battery.done, phone.state.days.items.single { it.ref == battery.ref && it.handles == battery.handles }.done)
        assertNull("over is over", days.add(DayDraft.Reminder("喝水", today, LocalTime.of(9, 0))))
        assertEquals("请选择未来的时间", phone.state.error)
        assertFalse("a plan does not become a span", days.change(battery, DayDraft.Span("x", today, today)))
        assertEquals("内容刚有更新，请刷新后重试", phone.state.error)
    }

    @Test fun aReminderKeepsItsLength() = with("calendar") { phone ->
        val days = DayActions(phone)
        fun at(day: Long, hour: Int, minute: Int = 0) = today.plusDays(day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val show = DayItem(Ref("reminder:r"), DayKind.REMINDER, "看展", at(1, 18), at(1, 21), allDay = false, remindBefore = 30, handles = DayHandles(reminder = Ref("r")))
        val trip = show.copy(ref = Ref("reminder:t"), title = "出差", end = at(3, 0), handles = DayHandles(reminder = Ref("t")))
        phone.layers.update { it.copy(days = it.days.copy(items = (it.days.items + show + trip).toImmutableList())) }
        fun known(one: DayItem) = phone.state.days.items.single { it.ref == one.ref }
        fun until() = (phone.sent.last().body as JsonObject)["until"]
        days.change(show, DayDraft.Reminder("看画展", today.plusDays(1), LocalTime.of(18, 0)))
        assertEquals("of an end nobody touched nothing is said", null to show.end, until() to known(show).end)
        days.move(known(show), today.plusDays(2), LocalTime.of(19, 30))
        assertEquals(at(2, 22, 30), known(show).end)
        assertEquals(at(2, 22, 30), java.time.Instant.parse(until()!!.jsonPrimitive.content).toEpochMilli())
        days.move(known(trip), today.plusDays(2), LocalTime.of(18, 0))
        assertEquals(today.plusDays(4).toString() to at(4, 0), until()!!.jsonPrimitive.content to known(trip).end)
        days.change(known(trip), DayDraft.Reminder("出差", today.plusDays(2), LocalTime.of(18, 0)))
        assertEquals("the end was taken away by hand", JsonNull to null, until() to known(trip).end)
    }

    @Test fun aFixedThingIsRemovedAsAWhole() = with("calendar") { phone ->
        val days = DayActions(phone)
        val routine = phone.state.days.routines.first()
        days.skip(routine)
        assertEquals(!routine.skipped, phone.state.days.routines.first { it.ref == routine.ref }.skipped)
        days.removeRoutine(routine)
        assertTrue(phone.state.days.routines.none { it.ref == routine.ref })
        phone.deeds.pageLeft()
        advanceTimeBy(6001)
        assertEquals("delete" to routine.ref.raw, phone.sent.last().told.let { it["action"] to it["id"] })
    }

    @Test fun aHelperThatAsksForEveryStepNeedsANodFirst() = with("work") { phone ->
        val studio = StudioActions(phone)
        val task = phone.state.work.tasks.first { it.together && !it.confidential && it.seats.any { seat -> !seat.leads } }
        val seat = task.seats.first { !it.leads }
        val strict = task.copy(seats = persistentListOf(seat.copy(tier = Tier.ASK_YOU)))
        val free = task.copy(seats = persistentListOf(seat.copy(tier = Tier.FREE)))
        assertTrue(studio.needsNod(strict, seat.helper.ref) && !studio.needsNod(free, seat.helper.ref) && !studio.needsNod(strict, null))
        studio.tell(strict, "看日志", seat.helper.ref)
        assertTrue(phone.told.isEmpty())
        assertEquals("此帮手需要逐项审批，请先批准本次操作", phone.state.error)
        studio.tell(strict, "看日志", seat.helper.ref, nod = true)
        studio.tell(strict, "看日志")
        studio.tell(strict, "看日志", Ref("nobody"))
        studio.tell(strict.copy(confidential = true), "看日志")
        assertEquals(listOf(Triple("看日志", seat.helper.ref, true), Triple("看日志", null, false)), phone.told)
    }

    @Test fun aNodAnswersOnlyWhatIsStillAsked() = with("work") { phone ->
        val studio = StudioActions(phone)
        val asked = phone.state.work.tasks.first { it.approvals.isNotEmpty() }.approvals.first()
        assertNull("only where the host offers it", studio.answer(asked.copy(mayAllowForTask = true), allow = true, forTask = !asked.mayAllowForTask))
        studio.answer(asked, allow = true)
        assertEquals("once", phone.sent.single().told["scope"])
        assertTrue(phone.state.work.tasks.none { task -> task.approvals.any { it.ref == asked.ref } })
        assertNull("it has been answered", studio.answer(asked, allow = false))
        assertEquals(1, phone.sent.size)
    }

    @Test fun whatIsConfidentialIsNeitherRenamedNorTurnedBack() = with("work") { phone ->
        val studio = StudioActions(phone)
        val secret = phone.state.work.tasks.first().copy(confidential = true)
        assertNull(studio.rename(secret, "x"))
        assertNull(studio.goBack(secret, Checkpoint(Ref("t"), "", null)))
        assertNull(studio.setGoal(secret, "x"))
        assertNull(studio.keepRecipe(secret, Recipe(Ref("r"), "", null, true)))
        assertTrue(phone.sent.isEmpty())
    }

    @Test fun aNewTaskIsOpenedByItsOwnNumber() = with("work") { phone ->
        phone.answer = """{"ok":true,"work":{"id":"work_new","label":"x"}}"""
        var got: Ref? = null
        StudioActions(phone).launch(NewTask(" 整理相册 ")) { got = it }
        assertEquals(Ref("work_new"), got)
        assertEquals(listOf<String?>("work_new"), phone.opened)
        assertEquals("整理相册", phone.sent.single().told["task"])
        assertNull("nobody to do it", StudioActions(phone).launch(NewTask("x", helpers = emptyList())))
    }

    @Test fun theSameThingTriedAgainKeepsItsNumber() = with("work") { phone ->
        val studio = StudioActions(phone)
        phone.trouble = java.io.IOException("the answer was lost")
        repeat(2) { studio.launch(NewTask("整理相册")) }
        phone.trouble = null
        phone.answer = """{"ok":true,"work":{"id":"work_new"}}"""
        studio.launch(NewTask("整理相册"))
        assertEquals("one task, however often it was tried", 1, phone.sent.map { it.told["requestId"] }.toSet().size)
        studio.launch(NewTask("整理相册"))
        studio.launch(NewTask("整理照片"))
        assertEquals("and once it has begun, another one is another", 3, phone.sent.map { it.told["requestId"] }.toSet().size)
    }

    @Test fun theRoomKnowsFirstThatATaskWasStartedAgain() = with("work", "work-room") { phone ->
        val before = phone.state.openTask()!!
        phone.change { it.withSection("work/room", payload("""{"generation":${before.generation + 1},"events":[]}"""), now, mapOf("id" to before.ref.raw), zone) }
        assertEquals(before.generation + 1, phone.state.openTask()!!.generation)
        StudioActions(phone).stop(phone.state.openTask()!!)
        assertEquals("${before.generation + 1}", phone.sent.single().told["expectedGeneration"])
    }

    @Test fun aWishThatIsStillNeededIsHeld() = with("home") { phone ->
        phone.answer = """{"ok":true,"state":"deferred","moved":[]}"""
        DayActions(phone).letGo(phone.state.days.wishes.first().ref)
        assertEquals("已放下", phone.state.offers.single().text)
        phone.deeds.pageLeft()
        advanceTimeBy(6001)
        assertEquals(listOf("还有关联事项，完成后再放下"), phone.said)
    }

    @Test fun goingBackHasAWayOut() = with("work", "work-room", "steward-checkpoints") { phone ->
        phone.answer = """{"before":{"tree":"tree_now"},"changes":{"files":1}}"""
        val studio = StudioActions(phone)
        val task = phone.state.openTask()!!
        studio.goBack(task, phone.state.work.room!!.checkpoints.first())
        assertEquals(Ref("tree_now"), phone.state.work.room!!.before)
        studio.undoGoBack(task)
        assertEquals("tree_now", phone.sent.last().told["tree"])
    }

    @Test fun theSetupIsReadAfreshBeforeItIsSentBack() = with("orchestrator-config") { phone ->
        phone.answer = """{"swarmEnabled":true,"claudeCnDesensitize":true,"extra":1,"configVersion":9}"""
        StudioActions(phone).veil(false)
        assertFalse(phone.state.work.crew!!.veiled)
        assertEquals(payload("""{"swarmEnabled":true,"claudeCnDesensitize":false,"extra":1,"expectedConfigVersion":9}"""), phone.sent.single().body)
    }

    @Test fun peopleAreReadAfreshBeforeTheyAreSaved() = with("people") { phone ->
        val people = PeopleActions(phone)
        val maya = phone.state.people.people.first { !it.isYou }
        phone.answer = """{"people":[{"id":"${maya.ref.raw}","name":"换过的名字","proactive":true,"extra":1}],"groups":[]}"""
        people.mayReachOut(maya, false)
        assertFalse(phone.state.people.people.first { it.ref == maya.ref }.mayReachOut)
        assertEquals(payload("""{"people":[{"id":"${maya.ref.raw}","name":"换过的名字","proactive":false,"extra":1}],"groups":[]}"""), phone.sent.single().body)
        people.removePerson(maya)
        assertTrue(phone.state.people.people.none { it.ref == maya.ref })
        assertEquals("已删除", phone.state.offers.single().text)
    }

    @Test fun memoriesGoFromBothPlacesTheyAreSeen() = with("provenance", "recall") { phone ->
        val memories = MemoryActions(phone)
        val one = phone.state.memory.found.first()
        memories.treasure(one)
        assertTrue(phone.state.memory.found.first { it.ref == one.ref }.treasured)
        val seen = phone.state.dialogue.recalled!!.memories.first().memory
        memories.forget(seen)
        assertTrue(phone.state.dialogue.recalled!!.memories.none { it.memory.ref == seen.ref })
        phone.deeds.takeBack(phone.state.offers.single().id)
        assertTrue(phone.state.dialogue.recalled!!.memories.any { it.memory.ref == seen.ref })
        assertNull("the same words correct nothing", memories.correct(one, " ${one.text} "))
    }

    @Test fun aSearchIsOverWhenItsAnswerIsThere() = with("recall") { phone ->
        val memories = MemoryActions(phone)
        val search = memories.search("温室")!!
        assertTrue(search.isCompleted)
        assertEquals("温室", phone.asked.single().told["query"])
        assertTrue("what was found before belongs to another question", phone.state.memory.found.isEmpty())
        assertNull("nothing to look for", memories.search(""))
        assertEquals(1, phone.asked.size)
    }

    @Test fun pageCursorsFollowTheResponseAndFiltersStayWithTheRequest() = with { phone ->
        val actions = MemoryActions(phone)
        actions.previewTidyUp()
        fun answer(json: String) {
            val ask = phone.asked.last()
            phone.change { it.withSection(ask.route, payload(json), now, ask.told) }
        }
        answer("""{"examined":9,"archive_total":4,"offset":0,"has_more":true,"archive_proposed":[{"original_id":"a","content":"rain…","truncated":true}]}""")
        assertTrue(phone.state.memory.tidyUp!!.letGo.single().truncated)
        actions.loadMoreTidyUp()
        assertEquals(mapOf("limit" to "30", "offset" to "1", "max_chars" to "280"), phone.asked.last().query)
        answer("""{"examined":9,"archive_total":4,"offset":1,"has_more":true,"archive_proposed":[{"original_id":"a","content":"rain…"},{"original_id":"b","content":"wind"}]}""")
        actions.loadMoreTidyUp()
        assertEquals("3", phone.asked.last().query["offset"])
        answer("""{"examined":9,"archive_total":4,"offset":3,"has_more":false,"archive_proposed":[{"original_id":"c","content":"sun"}]}""")
        assertEquals(listOf("a","b","c"), phone.state.memory.tidyUp!!.letGo.map { it.ref.raw })
        assertNull(actions.loadMoreTidyUp())

        actions.readWeChat(WeChatState.WAITING, "rain")
        val old = phone.asked.last()
        answer("""{"events":[{"event_id":"e1","title":"rain"}],"has_more":true,"next_offset":7}""")
        assertEquals(listOf("e1"), phone.state.memory.wechat.map { it.ref.raw })
        actions.moreWeChat()
        assertEquals(old.query + ("offset" to "7"), phone.asked.last().query)
        answer("""{"events":[{"event_id":"e2","title":"rain two"}]}""")
        actions.readWeChatEvent(Ref("e1"))
        answer("""{"event":{"event_id":"e1","title":"rain","timeline":[{"note":"one"},{"note":"two"},{"note":"three"},{"note":"four"}]}}""")
        assertEquals(listOf("e1","e2"), phone.state.memory.wechat.map { it.ref.raw })
        assertEquals(4, phone.state.memory.wechat.first().notes.size)
        actions.readWeChat(WeChatState.SETTLED, "rain")
        assertFalse(actions.matchesList(old.route, old.told))
        val filtered = phone.asked.last()
        actions.refreshWeChat()
        assertEquals(filtered, phone.asked.last())
        actions.readThreads("rain")
        val thread = phone.asked.last()
        answer("""{"events":[{"id":"s1","title":"rain"}],"next_offset":21,"has_more":true}""")
        actions.olderThreads()
        assertEquals(thread.query + ("offset" to "21"), phone.asked.last().query)
        answer("""{"events":[{"id":"s1","title":"rain"},{"id":"s2","title":"more rain"}]}""")
        assertEquals(listOf("s1","s2"), phone.state.memory.threads.map { it.ref.raw })
        actions.readThreads("sun")
        assertFalse(actions.matchesList(thread.route, thread.told))
        actions.readElsewhere()
        answer("""{"turns":[{"id":"a","text":"rain"}]}""")
        assertEquals("rain", phone.state.memory.elsewhere.single().text)
    }

    @Test fun afterAChangeTheSameListIsReadAgain() = with("wechat-archive-events", "memories-events") { phone ->
        val memories = MemoryActions(phone)
        memories.readWeChat()
        assertEquals("what is settled counts too", mapOf("status" to "all", "offset" to "0", "limit" to "20", "compact" to "1"), phone.asked.last().query)
        memories.readWeChat(WeChatState.WAITING, "温室")
        val asked = phone.asked.last()
        assertEquals(mapOf("status" to "pending", "query" to "温室", "offset" to "0", "limit" to "20", "compact" to "1"), asked.query)
        phone.reread.clear()
        memories.changeWeChat(phone.state.memory.wechat.first(), state = WeChatState.SETTLED)
        assertEquals(WeChatState.SETTLED, phone.state.memory.wechat.first().state)
        assertEquals("the list one looks at, not the one it began with", listOf(asked), phone.reread)
        memories.readThreads("温室")
        phone.reread.clear()
        memories.correctThread(phone.state.memory.threads.first(), title = "温室里丢的数")
        assertEquals(mapOf("query" to "温室", "limit" to "20", "offset" to "0"), phone.reread.first().query)
    }

    @Test fun aTurnIsFoundByItsAddress() = with("provenance") { phone ->
        val talk = TalkActions(phone)
        val turn = ChatTurnUi("l", "assistant", "在", "CONFIRMED", 42, message = Ref("msg_42"), session = Ref("app"))
        talk.recalled(turn)
        assertEquals(mapOf("sessionId" to "app", "messageId" to "msg_42", "align" to "lexical"), phone.asked.single().query)
        val seen = phone.state.dialogue.recalled!!
        assertEquals(Ref("app") to Ref("msg_42"), seen.session to seen.message)
        talk.leaveOut(seen.memories.first())
        assertEquals(!seen.memories.first().leftOut, phone.state.dialogue.recalled!!.memories.first().leftOut)
        talk.recalled(turn.copy(message = null))
        assertEquals("消息尚未送达，请稍后查看", phone.state.error)
    }

    @Test fun aLineCountsAsKeptOnlyOnceTheHostHasIt() = with { phone ->
        val talk = TalkActions(phone)
        val turn = ChatTurnUi("l", "assistant", "在", "CONFIRMED", 42, message = Ref("msg_42"), session = Ref("app"))
        var kept = 0
        phone.trouble = IOException()
        talk.remember(turn, SaidAct.TREASURE) { kept++ }
        assertEquals(1, phone.sent.size)
        assertTrue(kept == 0 && Words.treasured !in phone.said)
        phone.trouble = null
        talk.remember(turn, SaidAct.TREASURE) { kept++ }
        assertEquals(1, kept)
        assertEquals(Words.treasured, phone.said.last())
    }

    @Test fun whatMayGoAlongIsReadWithoutAWord() = with { phone ->
        TalkActions(phone).readAround()
        assertEquals(listOf("elsewhere", "diary", "creations"), phone.asked.map { it.route })
        assertTrue(phone.asked.all { it.body == null } && phone.sent.isEmpty() && phone.said.isEmpty())
    }

    @Test fun aPaceIsSentWithEverythingInIt() = with("rhythm") { phone ->
        val house = HouseActions(phone)
        house.setPace(Pace.SPARING)
        assertEquals(Pace.SPARING, phone.state.house.pace)
        assertEquals(setOf("interactionSettleSeconds", "idleMinMinutes", "idleMaxMinutes", "idleQuietMinutes", "coalesceDelivery", "enrichmentSettleMinutes", "concernStaleDays", "preset"),
            phone.sent.single().body!!.keys)
        assertNull("she sets her own", house.setPace(Pace.OWN))
    }

    @Test fun aLetterNeedsADayToCome() = with("letters") { phone ->
        val shelf = ShelfActions(phone)
        for (day in listOf(today, today.plusDays(366))) assertNull(shelf.seal("亲爱的", day))
        assertNull(shelf.seal("  ", today.plusDays(1)))
        assertTrue(phone.sent.isEmpty())
        shelf.seal(" 亲爱的 ", today.plusDays(1))
        assertEquals("亲爱的", phone.sent.single().told["text"])
        assertEquals(listOf("已封存"), phone.said)
    }

    @Test fun whatTheHostToldAfterwardsIsPutIntoWords() {
        assertEquals("已整理，合并 1 条，淡化 2 条", Words.traitsTidied(payload("""{"state":"complete","merged":1,"faded_stale":1,"faded_merged":1}""")))
        assertEquals("已检查，暂无需要调整的内容", Words.traitsTidied(payload("""{"state":"complete"}""")))
        assertEquals("稍后整理", Words.traitsTidied(payload("""{"state":"waiting"}""")))
        assertEquals("归档 3 条，合并 2 条", Words.nightTidied(payload("""{"archived":3,"synthesized":2}""")))
        assertEquals("新增 12 条消息，新建 1 个事件", Words.chatsRead(payload("""{"report":{"messages_added":12,"events_created":1}}""")))
        val night = KinUiState().withSection("memory/sleep/run", payload("""{"examined":9,"archived":1,"synthesized":0,"archive_proposed":[{"original_id":"m","archive_id":"arch","content":"旧的","reason":"expired"}]}"""), now, zone = zone).memory.tidyUp!!
        assertTrue(night.ran)
        assertEquals(Ref("arch"), night.letGo.single().back)
        assertEquals("归档 1 条", Words.nightSays(night))
    }

    @Test fun aConfidentialTaskTellsNotEvenItsFolder() {
        val state = KinUiState().withSection("work", payload("""{"work":[
            {"id":"a","label":"x","state":"running","started":"2026-12-30T10:00:00Z","folder":"/workspace/greenhouse-pi","generation":3,"configVersion":4,"swarm":true},
            {"id":"b","label":"y","state":"done","started":"2026-12-30T11:00:00Z","folder":"/workspace/divorce-papers","tainted":true},
            {"id":"c","label":"z","state":"done","started":"2026-12-30T09:00:00Z","folder":"/workspace/greenhouse-pi"}]}"""), now, zone = zone)
        assertEquals(listOf("greenhouse-pi"), state.work.places.map { it.name })
        assertEquals(listOf(null, "目录「greenhouse-pi」"), listOf("b", "a").map { id -> state.work.tasks.single { it.ref.raw == id }.where })
        assertEquals(3 to 4, state.work.tasks.single { it.ref.raw == "a" }.let { it.generation to it.configVersion })
    }
}
