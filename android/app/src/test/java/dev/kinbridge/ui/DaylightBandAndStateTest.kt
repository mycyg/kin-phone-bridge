package dev.kinbridge.ui

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class DaylightBandAndStateTest {
    @Test fun skyAndMoonAcrossMidnight() {
        val m = DaylightBandMath
        assertEquals(listOf(0f, .5f, 1f), listOf(0f, 12f, 24f).map(m::fraction))
        assertEquals(listOf(DaylightBandMath.Span(.25f, .75f)), m.spans(6f, 18f))
        assertEquals(listOf(DaylightBandMath.Span(0f, .25f), DaylightBandMath.Span(.75f, 1f)), m.spans(18f, 6f))
        assertTrue(m.spans(null, null).isEmpty())
        assertEquals(1f, m.spans(null, null, true).single().right)
        assertEquals(23f, m.scrub(-10f, 240f))
        assertEquals(1f, m.scrub(250f, 240f))
        assertEquals(0f, m.scrub(240f, 240f))
        assertEquals(listOf(2, 1), m.cluster(listOf(17f, 6.05f, 6f), .02f).map { it.count })
    }

    @Test fun hourlyWeatherUsesLocalDay() {
        val day = LocalDate.of(2026, 1, 1)
        val zone = ZoneOffset.ofHours(8)
        val hourly = payload("""{"hourly24":[{"fxTime":"2026-01-01T04:00:00Z","text":"小雨","temp":17}]}""")
            .parseAmbient().hourly24.single()
        assertEquals(.5f, DaylightBandMath.fraction(DaylightBandMath.hourAt(hourly.at, day, zone)!!))
        assertNull(DaylightBandMath.hourAt(hourly.at, day.plusDays(1), zone))
        assertEquals(17.0, hourly.tempC)
    }

    @Test fun approvalScopeCannotBeEscalated() {
        fun approval(flags: String) = payload("""{"approvals":[{"id":"a",$flags}]}""").approvals("t").single()
        for (flag in listOf(
            """"canAlwaysAllow":true,"tainted":true""",
            """"canAlwaysAllow":true,"highRisk":true""",
            """"canAlwaysAllow":true,"high_risk":true""",
            """"canAlwaysAllow":false""",
        )) {
            val approval = approval(flag)
            assertFalse(approval.canAlwaysAllow)
            assertEquals("once", approval.answerBody(true, true).str("scope"))
        }
        val normal = approval(""""tainted":false,"highRisk":false,"canAlwaysAllow":true""")
        assertTrue(normal.canAlwaysAllow)
        assertEquals("task", normal.answerBody(true, true).str("scope"))
        assertEquals("once", normal.answerBody(false, true).str("scope"))
    }

    @Test fun ownerStateAndIndependentClocks() {
        val s = KinUiState().withSection("owner-state", payload("""{"optOutToday":true,"axes":{"energy":null,"company":30}}"""), 0)
            .withSection("home", payload("""{"nextThink":{"review":1000,"daily":2000,"enrichment":3000}}"""), 0)
            .withSection("rhythm", payload("""{"nextThink":{"preparation":4000,"contact":5000,"wander":6000}}"""), 1000)
        assertTrue(s.presence.owner.doNotReadToday)
        assertNull(s.presence.owner.energy)
        assertNull(s.presence.owner.load)
        assertEquals(30, s.presence.owner.company?.value)
        assertEquals(listOf("review","daily","enrichment","preparation","contact","wander"), s.presence.nextThinks.map { it.kind })
        assertEquals("马上", s.presence.nextThinks.first().countdown)
        assertEquals("马上", s.presence.nextThinks.last().countdown)
        assertFalse(s.withSection("owner-state", payload("""{"doNotReadToday":false}"""), 0).presence.owner.doNotReadToday)
    }

    @Test fun readerAndCalendarRemainIndependent() {
        val s = KinUiState().withSection("creations", payload("""{"files":[{"path":"a.md"}]}"""), 0)
            .withSection("creations/file", payload("""{"content":"正文"}"""), 0, mapOf("path" to "a.md"))
            .withSection("letters", payload("""{"letters":[{"sealed":true}]}"""), 0)
            .withSection("calendar", payload("""{"cycles":{"phase":"初期","predictions":["明天"],"history":["昨天"]}}"""), 0).almanac
        assertEquals(s.creations.single().id, s.activeCreation?.path)
        assertEquals("正文", s.activeCreation?.content)
        assertEquals("true", s.letters.single().fields["sealed"])
        val cycle = s.cycles.single()
        assertEquals("初期", cycle.summary.fields["phase"])
        assertEquals("明天", cycle.predictions.single().text)
        assertEquals("昨天", cycle.history.single().text)
    }

    @Test fun privateTaskCanWaitForApprovalWithoutExposingAnAsk() {
        val bundle = payload("""[{"id":"t","tainted":true,"state":"running","needsApproval":true,"generation":4}]""")
        val task = KinUiState().withSection("studioActive", bundle, 0).studio.tasks.single()
        assertEquals(StudioGroup.WAITING, task.group)
        assertTrue(task.tainted && task.approvals.isEmpty())
        assertEquals(4, task.generation)
    }

    @Test fun relayConfigRequiresServerTokenLength() {
        val config = SettingsState(baseUrl = "https://example.org", phoneToken = "x".repeat(23))
        assertFalse(config.validRelayConfig())
        assertTrue(config.copy(phoneToken = "x".repeat(24)).validRelayConfig())
    }

    @Test fun roomRefreshCannotDropScopeRestrictions() {
        for (flag in listOf("highRisk", "tainted")) {
            val initial = KinUiState(studio = StudioState(selectedTaskId = "t")).withSection("work",
                payload("""{"tasks":[{"id":"t","$flag":true}],
                    "pendingApprovals":[{"taskId":"t","id":"a","canAlwaysAllow":true}]}"""), 0)
            assertEquals(StudioGroup.WAITING, initial.studio.tasks.single().group)
            val room = initial.withSection("work/room",
                payload("""{"approvals":[{"id":"a","canAlwaysAllow":true}],"generation":2}"""), 0)
            for (state in listOf(initial, room)) {
                val approval = state.studio.pendingApprovals.single()
                assertFalse(approval.canAlwaysAllow)
                assertEquals("once", approval.answerBody(true, true).str("scope"))
            }
            assertEquals(2, room.studio.generation)
        }
    }

    @Test fun selectedCalendarDayAndPagedOutput() {
        val day = LocalDate.of(2026, 2, 1)
        val initial = KinUiState(almanac = AlmanacState(selectedDate = day))
        val today = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s = initial.withSection("calendar7d", payload("""{"days":[
            {"date":"2026-02-01","marks":["今天"]},{"date":"2026-02-02","marks":["明天"]}]}"""), today)
            .withSection("work/output", payload("""{"runId":"r","text":"前半","codePoints":4,"nextOffset":2}"""), 0, mapOf("runId" to "r", "offset" to "0"))
        assertEquals("今天", s.almanac.marks.single().text)
        assertEquals(listOf("今天", "2月2日 · 明天"), s.presence.nextUp.map { it.title })
        assertEquals("2", s.studio.outputCursor)
        val end = s.withSection("work/output", payload("""{"runId":"r","text":"后半","codePoints":4}"""), 0, mapOf("runId" to "r", "offset" to "2"))
        assertEquals(listOf("前半", "后半"), end.studio.outputPages.map { it.text })
        assertNull(end.studio.outputCursor)
    }

    @Test fun maskedUntilResolved() {
        val ref = "@kin-ref:" + "a".repeat(32)
        assertEquals("〔私密内容〕", displayText(ref, emptyMap()))
        assertEquals("〔私密内容〕", displayText(ref.dropLast(2), emptyMap()))
        assertEquals("样例", displayText(ref, mapOf(ref to "样例")))
    }
}
