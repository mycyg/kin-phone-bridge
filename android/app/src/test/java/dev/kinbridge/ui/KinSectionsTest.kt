package dev.kinbridge.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import dev.kinbridge.ui.actions.TalkRequests
import dev.kinbridge.ui.actions.StudioRequests
import dev.kinbridge.ui.glass.sheetInsets
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class KinSectionsTest {
    @Test fun hotRoomRetractionAlsoRemovesTheEventUsedForPaging() {
        val old = KinUiState(studio = StudioState(selectedTaskId = "t"))
            .withSection("work/room", payload("""{"events":[{"seq":1,"text":"旧消息"},{"seq":2,"text":"保留"}]}"""), 0, mapOf("id" to "t"))
        assertEquals(2, old.studio.roomEvents.size)
        assertEquals(2, old.openRoom()!!.events.size)
        val fresh = old.withSection("studioRoomTails", payload("""{"t":[{"seq":1,"kind":"status","retracted":true}]}"""), 0)
        assertEquals(listOf(2L), fresh.openRoom()!!.events.map { it.seq })
        assertEquals(listOf(2L), fresh.studio.roomEvents.map { it.seq })
    }

    @Test fun retractedRoomEventDisappearsFromCachedTail() {
        val zone = java.time.ZoneOffset.UTC
        val old = payload("""{"events":[{"seq":1,"text":"旧消息"}]}""").parseRoom(Room(Ref("t")), null, zone)
        assertEquals(1, old.events.size)
        val page = payload("""{"events":[{"payload":{"seq":1,"retracted":true}}]}""")
        assertTrue(page.parseRoom(old, null, zone).events.isEmpty())
    }

    @Test fun sheetClearsGesturesWithoutAddingThemOnTopOfTheKeyboard() {
        val gestures = WindowInsets(bottom = 52)
        val density = Density(1f)
        assertEquals(52, sheetInsets(WindowInsets(bottom = 0), gestures).getBottom(density))
        assertEquals(840, sheetInsets(WindowInsets(bottom = 840), gestures).getBottom(density))
    }

    @Test fun roomRequestsUseWorkIdAndRestoreTree() {
        val asks = listOf(StudioRequests.points(Ref("w1")), StudioRequests.recipes(Ref("w1")))
        assertEquals(listOf("steward/checkpoints", "skills/recipes"), asks.map { it.route })
        for (ask in asks) assertEquals(mapOf("workId" to "w1"), ask.query)
        assertEquals(payload("""{"workId":"w1","tree":"c1"}"""), StudioRequests.goBack("w1", "c1").body)
    }

    @Test fun privateRefreshDropsTheEarlierRoomAndResults() {
        val state = KinUiState(studio = StudioState(selectedTaskId = "w1", roomDraft = "旧内容"))
            .withSection("work", payload("""{"tasks":[{"id":"w1","label":"旧内容","state":"running","generation":7,"result":"旧内容"}]}"""), 0)
        val hidden = state.withSection("studioActive", payload("""[{"id":"w1","state":"running","tainted":true,"needsApproval":true,"generation":7}]"""), 0)
        assertEquals(7, hidden.work.tasks.single().generation)
        assertTrue(hidden.work.tasks.single().needsYou)
        assertFalse(hidden.work.toString().contains("旧内容"))
        assertFalse(hidden.studio.toString().contains("旧内容"))
    }

    @Test fun onlyTodaysLatestSnapshotUpdatesAffect() {
        val state = KinUiState().withSection("day-timeline", payload("""{"snapshots":[
            {"atMs":20,"valence":-0.5,"arousal":0.75},{"atMs":10,"valence":0,"arousal":0}
        ]}"""), 0)
        assertEquals(-0.5f, state.presence.valence, 0f)
        assertEquals(0.75f, state.presence.arousal, 0f)
        val past = state.withSection("day-timeline", payload("""{"snapshots":[{"valence":1}]}"""),
            0, mapOf("date" to java.time.LocalDate.now().minusDays(1).toString()))
        assertEquals(state.presence, past.presence)
    }

    @Test fun routineAndOccurrenceShareOneSlotButLaterRunsRemain() {
        val calendar = payload("""{"calendar":{
            "routines":[{"id":"schedule-a","title":"test","nextAt":"2030-01-01T00:00:00Z"}],
            "items":[{"kind":"routine","id":"schedule-a@2030-01-01T00:00:00Z","title":"test","atMs":1893456000000},
                     {"kind":"routine","id":"schedule-a@2030-01-02T00:00:00Z","title":"test","atMs":1893542400000}]
        }}""").parseCalendar(AlmanacState())
        assertEquals(listOf(1893456000000L, 1893542400000L), calendar.upcoming(emptyList(), 0).map { it.atMs })
    }

    @Test fun weatherConfigReadsIndependentSecretFlagsAndWritesOnlyTheSelectedCredential() {
        val old = WeatherSettingsUi()
        for (jwt in listOf(true, false)) {
            val mode = if (jwt) "jwt" else "apikey"
            val weather = payload("""{"provider":"qweather","qweather":{"apiHost":"weather.example","authMode":"$mode",
                "hasApiKey":${!jwt},"hasPrivateKey":$jwt,"kid":"k","sub":"s"}}""").parseWeatherConfig(old)
            assertEquals("qweather", weather.provider)
            assertEquals("weather.example", weather.apiHost)
            assertEquals(mode, weather.authMode)
            assertTrue(weather.hasSecret)
            val body = weather.weatherBody("示例")
            assertEquals(setOf("provider", "qweather"), body.keys)
            val nested = body.obj("qweather")
            val field = if (jwt) "privateKeyPem" else "apiKey"
            assertEquals("示例", nested.str(field))
            assertEquals(mode, nested.str("authMode"))
            assertEquals(weather.apiHost, nested.str("apiHost"))
            assertEquals(setOf("apiHost", "authMode", field) + if (jwt) setOf("kid", "sub") else emptySet(), nested.keys)
            assertFalse(field in weather.weatherBody(" ").obj("qweather"))
        }
        assertFalse(payload("""{"qweather":{"hasApiKey":false,"hasPrivateKey":false}}""").parseWeatherConfig(old).hasSecret)
        assertTrue(payload("""{"config":{"qweather":{"hasSecret":true}}}""").parseWeatherConfig(old).hasSecret)
        for (provider in listOf("auto", "open-meteo"))
            assertEquals(provider, old.copy(provider = provider, authMode = "jwt").weatherBody("").str("provider"))
    }

    @Test fun weatherKeysAreSpecificToTheSelectedModeAndProvider() {
        val kept = payload("""{"provider":"auto","qweather":{"authMode":"jwt","apiHost":"weather.example","iss":"old",
            "hasApiKey":true,"hasPrivateKey":false,"keySource":"none"}}""").parseWeatherConfig(WeatherSettingsUi())
        assertFalse(kept.hasSecret)
        assertTrue(kept.copy(authMode = "apikey").hasSecret)
        assertEquals(setOf("provider"), kept.copy(provider = "open-meteo").weatherBody("draft", kept).keys)
        assertEquals(setOf("provider"), kept.copy(provider = "qweather").weatherBody("", kept).keys)
        val cleared = kept.copy(iss = "").weatherBody("", kept).obj("qweather")
        assertEquals("", cleared.getValue("iss").jsonPrimitive.content)
    }

    @Test fun whisperIncludesOnlyRecentPriorWireTurns() {
        val ref = "@kin-ref:" + "b".repeat(32)
        val history = (1..21).map { ShutterTurnUi(if (it % 2 == 1) "user" else "assistant", it.toString()) } +
            ShutterTurnUi("assistant", "仅显示", ref)
        val body = TalkRequests.whisper("本次提问", history).body!!
        val turns = body.rows("history")
        assertEquals(setOf("text", "history", "includeMood"), body.keys)
        assertEquals("本次提问", body.str("text"))
        assertEquals(20, turns.size)
        assertEquals("3", turns.first().str("text"))
        assertEquals("assistant", turns.last().str("role"))
        assertEquals(ref, turns.last().str("text"))
        assertTrue(turns.all { it.keys == setOf("role", "text") })
        assertFalse(body.toString().contains("仅显示"))
        assertFalse(turns.any { it.str("text") == "本次提问" })
        assertTrue(TalkRequests.whisper("首次提问", emptyList()).body!!.rows("history").isEmpty())
    }

    @Test fun mixedSnapshotsRetainIndependentPresenceAndOwnerValues() {
        val state = KinUiState()
            .withSection("presence", payload("""{"kin":{"feeling":"平静","energy":120,"mood":{"valence":-2}}}"""), 0)
            .withSection("rhythm", payload("""{"next_thinks":[{"kind":"wander","next_at_ms":9000}]}"""), 0)
            .withSection("owner-state", payload("""{"do_not_read_today":true,"axes":{"load":{"score":80,"band":"高","signals":["示例"]}}}"""), 0)
        assertEquals("平静", state.presence.feeling)
        assertEquals(-1f, state.presence.valence)
        assertEquals(100, state.presence.energy)
        assertTrue(state.presence.owner.doNotReadToday)
        assertNull(state.presence.owner.energy)
        assertEquals(listOf("示例"), state.presence.owner.load?.signals)
        assertEquals("马上", state.presence.nextThinks.single().countdown)
    }

    @Test fun currentRoomRestrictionsOverrideAnOlderApprovalAndSurviveListRefresh() {
        val tasks = payload("""{"tasks":[{"id":"t","approvals":[{"id":"a","canAlwaysAllow":true}]}]}""")
        val state = KinUiState(studio = StudioState(selectedTaskId = "t")).withSection("work", tasks, 0)
        val allowed = state.studio.pendingApprovals.single()
        assertTrue(state.studio.canAlwaysAllow(allowed))
        for (flag in listOf(""""highRisk":true""", """"tainted":true""", """"canAlwaysAllow":false""")) {
            val restricted = state.withSection("work/room", payload("""{"room":{$flag}}"""), 0)
            assertFalse(restricted.studio.canAlwaysAllow(allowed))
            assertFalse(restricted.studio.pendingApprovals.single().canAlwaysAllow)
            assertFalse(restricted.withSection("work", tasks, 0).studio.canAlwaysAllow(allowed))
        }
        val revoked = state.withSection("work/room", payload("""{"approvals":[]}"""), 0)
        assertFalse(revoked.studio.canAlwaysAllow(allowed))
        assertFalse(payload("""{"approvals":[{"id":"a"}]}""").approvals("t").single().canAlwaysAllow)
    }

    @Test fun roomSupportsBlindEvidenceAndGenerationChange() {
        val room = payload("""{"room":{"generation":3,"seat_rev":7,"events":[
            {"seq":1,"type":"blind","batchId":"b"},
            {"seq":2,"weave":{"knots":[{"text":"结论","evidence":[{"quote":"依据"}]}]},"fileRefs":["示例"],"kinNotes":["批注"]}],
            "seats":[{"id":"s","tier":3,"quota":{"used":1,"limit":4},"claudeCnDesensitize":true}],
            "approvals":[{"id":"a","high_risk":true,"canAlwaysAllow":true}]}}""").parseRoom(StudioState(selectedTaskId = "t"))
        assertEquals(7, room.seatRev)
        assertTrue(room.roomEvents.first().blind)
        assertEquals("依据", room.roomEvents.last().knots.single().evidence.single().text)
        assertEquals("示例", room.roomEvents.last().files.single().text)
        assertEquals(.25, room.seats.single().quotaFraction)
        assertTrue(room.seats.single().claudeCnDesensitize)
        val approval = room.pendingApprovals.single()
        assertTrue(approval.highRisk)
        assertFalse(approval.canAlwaysAllow)
        assertEquals("once", approval.answerBody(true, true).str("scope"))
        val opened = payload("""{"unsealedBatches":["b"]}""").parseRoom(room)
        assertFalse(opened.roomEvents.first().blind)
        val fresh = payload("""{"generation":4,"events":[{"seq":1,"type":"blind","batchId":"b"}]}""").parseRoom(opened)
        assertTrue(fresh.roomEvents.single().blind)
        assertTrue(fresh.pendingApprovals.isEmpty())
        assertTrue(fresh.seats.isEmpty())
        assertNull(fresh.seatRev)
        val late = payload("""{"generation":3,"unsealedBatches":["b"],"events":[{"seq":2}]}""")
        assertEquals(fresh, late.parseRoom(fresh, older = true))
    }

    @Test fun calendarAndPeoplePreservePredictionHistoryAndImpressions() {
        val state = KinUiState().withSection("calendar", payload("""{"cycles":{"predictions":[{"probability":0.6}],"history":[{"date":"2026-01-01"}]}}"""), 0)
            .withSection("people", payload("""{"owners":[{"id":"a","calledAs":"示例"}],"contacts":[{"id":"b"}]}"""), 0)
            .withSection("impressions", payload("""{"buckets":{"a":["甲"],"b":["乙"],"c":[],"d":[]}}"""), 0, mapOf("id" to "a"))
        assertEquals("0.6", state.almanac.cycles.single().predictions.single().fields["probability"])
        assertEquals("2026-01-01", state.almanac.cycles.single().history.single().at)
        assertEquals(2, state.almanac.people.size)
        assertEquals("a", state.almanac.people.first().id)
        assertTrue(state.almanac.people.first().isOwner)
        assertEquals(4, state.almanac.people.first().impressions.size)
        assertEquals("b", state.almanac.people.last().id)
        assertTrue(state.almanac.people.last().impressions.isEmpty())
        assertEquals("示例", state.almanac.people.first().calledAs)
        assertFalse(state.almanac.people.last().isOwner)
    }

    @Test fun issuerIsOptionalAndOnlySentWithJwt() {
        val config = payload("""{"config":{"qweather":{"authMode":"jwt","kid":"k","sub":"s","iss":"QExample"}}}""")
            .parseWeatherConfig(WeatherSettingsUi())
        assertEquals("QExample", config.iss)
        val body = config.copy(iss = " QExample ").weatherBody("")
        assertEquals("QExample", body.obj("qweather").str("iss"))
        assertEquals(config, body.parseWeatherConfig(WeatherSettingsUi()))
        assertFalse("iss" in config.copy(iss = " ").weatherBody("").obj("qweather"))
        assertFalse("iss" in config.copy(authMode = "apikey").weatherBody("").obj("qweather"))
    }

    @Test fun refreshFailuresOverrideSuccessAndRemainingWork() {
        for (raw in listOf(
            """{"ok":true,"refreshed":["a"],"failed":["出错"]}""",
            """{"ok":true,"message":"整理完成","failed":["出错"]}""",
            """{"failed":[{"personId":"b","error":"其他"},{"person_id":"a","reason":"出错"}]}""",
            """{"failed":[{"personId":"b","message":"出错"}]}""",
            """{"details":[{"person_id":"a","outcome":"failed","message":"出错"}]}""",
            """{"details":{"a":{"error":"出错"}}}""",
            """{"ok":false,"reason":"出错"}""",
            """{"failed":["a"],"details":{"a":{"reason":"出错"}}}""",
            """{"failed":{"a":{"error":{"message":"出错"}}}}""",
            """{"failed":["a"],"message":"出错"}""",
            """{"error":{"message":"出错"}}""",
            """{"ok":true,"error":"出错"}""",
        )) {
            val result = payload(raw).parseImpressionRefresh("a")
            assertFalse(result.running)
            assertEquals(raw, "出错", result.failedReason)
            assertEquals("整理失败：出错", result.message)
            assertFalse(result.message!!.contains("整理完成"))
        }
        val partial = payload("""{"failed":["a"],"details":{"a":{"outcome":"failed","error":"中断",
            "has_more":true,"batches_run":2}}}""").parseImpressionRefresh("a")
        assertEquals(ImpressionRefreshUi(false, true, 2, "中断", "整理失败：中断"), partial)
    }

    @Test fun partialFailureReloadsCompletedBatchesAndPreservesTheError() = runTest {
        val response = payload("""{"failed":[{"error":"中断"}],"hasMore":true,"batchesRun":2}""")
        var status = ImpressionRefreshUi()
        var loads = 0
        response.applyImpressionRefresh("a", { status = it }) { loads++ }
        assertEquals(1, loads)
        assertEquals(ImpressionRefreshUi(false, true, 2, "中断", "整理失败：中断"), status)
        response.applyImpressionRefresh("a", { status = it }) { loads++; error("离线") }
        assertEquals(2, loads)
        assertEquals("中断", status.failedReason)
        assertEquals("整理失败：中断\n读取失败，请重试", status.message)
    }

    @Test fun progressCompletionAndSkippedRefreshRemainDistinct() {
        assertEquals("已整理 0 批，还有剩余记忆待继续整理",
            payload("""{"hasMore":true,"batchesRun":0}""").parseImpressionRefresh().message)
        for (raw in listOf("""{"hasMore":true,"batchesRun":3}""",
            """{"details":[{"personId":"b","error":"其他"},{"personId":"a","has_more":true,"batches_run":3}]}""",
            """{"details":{"a":{"hasMore":true,"batchesRun":3}}}""")) {
            assertEquals(ImpressionRefreshUi(false, true, 3, null, "已整理 3 批，还有剩余记忆待继续整理"),
                payload(raw).parseImpressionRefresh("a"))
        }
        assertEquals(1, payload("""{"has_more":true}""").parseImpressionRefresh().batchesRun)
        assertEquals("整理完成", payload("""{"refreshed":["a"]}""").parseImpressionRefresh().message)
        assertEquals("已整理 2 批，整理完成", payload("""{"batches_run":2}""").parseImpressionRefresh().message)
        assertEquals(ImpressionRefreshUi(message = "暂无新增记忆需要整理"),
            payload("""{"skipped":["a"]}""").parseImpressionRefresh())
    }

    @Test fun suggestionsFollowTheRightPersonAndEditsReplaceOnlyThatPerson() {
        val initial = KinUiState().withSection("people", payload("""{"owners":[{"id":"a","name":"示例甲"}]}"""), 0)
        val state = initial.withSection("impressions", payload("""{"people":[
            {"personId":"a","items":[{"id":"x","bucket":"习惯","owner_edited":true,
              "pendingSuggestion":{"suggestionId":"s","suggestedText":"早起","suggestedBucket":"作息","reason":"变化","createdAt":"今天"}}]},
            {"person_id":"b","name":"示例乙","items":[{"id":"y","bucket":"喜好","owner_edited":true,
              "pending_suggestions":[{"id":"q","action":"retire","reason":"过期"},
              {"id":"r","suggested_text":"阅读","suggested_bucket":"兴趣","created_at":"昨天"}]}]}]}"""), 0)
        val (owner, contact) = state.almanac.people
        assertEquals("示例甲", owner.name)
        assertTrue(owner.isOwner)
        val item = owner.impressions.getValue("习惯").single()
        assertEquals("true", item.fields["owner_edited"])
        assertEquals(ImpressionSuggestionUi("s", "update", "早起", "作息", "变化", "今天"), item.pendingSuggestions.single())
        assertEquals("b", contact.id)
        assertEquals(listOf(ImpressionSuggestionUi("q", "retire", reason = "过期"),
            ImpressionSuggestionUi("r", "update", "阅读", "兴趣", createdAt = "昨天")),
            contact.impressions.getValue("喜好").single().pendingSuggestions)
        for (key in listOf("pending_suggestion", "pendingSuggestions")) {
            val suggestion = """{"text":"更新","bucket":"作息"}"""
            val value = if (key == "pendingSuggestions") "[$suggestion]" else suggestion
            assertEquals(ImpressionSuggestionUi(suggestedText = "更新", suggestedBucket = "作息"),
                payload("""{"owner_edited":true,"$key":$value}""").entry().pendingSuggestions.single())
        }
        val edited = state.withSection("impressions", payload("""{"person":{"personId":"a","items":[
            {"id":"x","bucket":"作息","text":"早起"}]}}"""), 0)
        val changed = edited.almanac.people.first().impressions.getValue("作息").single()
        assertEquals("早起", changed.text)
        assertTrue(changed.pendingSuggestions.isEmpty())
        assertEquals(contact, edited.almanac.people.last())
    }
}
