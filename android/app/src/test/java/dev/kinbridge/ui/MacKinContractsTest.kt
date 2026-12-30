package dev.kinbridge.ui

import dev.kinbridge.ui.actions.ShelfRequests
import dev.kinbridge.ui.actions.StudioRequests
import dev.kinbridge.ui.scene.platePath
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MacKinContractsTest {
    @Test fun relayRequestsUseMobileTierAndMacFieldNames() {
        assertEquals("scene/plate/lake/sky.webp?tier=m", platePath("lake", "sky.webp"))
        assertEquals("scene/shared/seeds.webp", platePath(null, "seeds.webp"))
        assertEquals(payload("""{"reflection_id":"d","text":"reply"}"""), ShelfRequests.answerDiary(Ref("d"), "reply").body)
        val query = StudioRequests.file("t", "lake/card.md").query
        assertEquals(mapOf("id" to "t", "file" to "lake/card.md"), query)
        for (params in listOf(query, mapOf("path" to "lake/card.md"))) {
            val file = KinUiState().withSection("work/file", payload("""{"text":"card"}"""), 0, params)
            assertEquals("lake/card.md", file.studio.filePreview?.path)
        }
    }

    @Test fun homeAndHotScreenReadLayersDrivesAndHeartbeat() {
        val layers = """{"feeling":{"text":"calm"},"undertone":{"text":"soft"},"lingering":{"text":"rain"}}"""
        val drives = """{"boredom":{"value":22},"intimacy":{"value":63}}"""
        val home = KinUiState().withSection("home", payload("""{"state":{"affect_layers":$layers,
            "energy_context":{"value":72},"desires":[{"id":"w"}]},"drives":$drives,
            "nextReview":9000,"heartbeat":{"nextWanderAt":12000}}"""), 0)
        assertEquals("w", home.almanac.desires.single().id)
        assertEquals(72, home.presence.energy)
        assertEquals(listOf(9000L, 12000L), home.presence.nextThinks.map { it.targetMs })
        val hot = KinUiState().withSection("presence", payload("""{"presence":{"affect":$layers,
            "drives":$drives,"heartbeat":{"nextReview":9000}}}"""), 0)
        for (p in listOf(home.presence, hot.presence)) {
            assertEquals(listOf("calm", "soft", "rain"), listOf(p.feeling, p.undertone, p.lingering))
            assertEquals(22, p.boredom)
            assertEquals(63, p.intimacy)
            assertEquals("review", p.nextThinks.first().kind)
        }
    }

    @Test fun signalsWarningsAndMomentsKeepTheirDisplayText() {
        val p = KinUiState()
            .withSection("owner-state", payload("""{"axes":{"energy":{"signals":[{"key":"a","label":"rest"}]}}}"""), 0)
            .withSection("ambient", payload("""{"warnings":[{"headline":"storm","typeName":"rain"}]}"""), 0)
            .withSection("day-timeline", payload("""{"moments":["walk"],"snapshots":["sun"]}"""), 0).presence
        assertEquals(listOf("rest"), p.owner.energy?.signals)
        assertEquals(listOf("storm"), p.ambient.warnings)
        assertEquals(setOf("walk", "sun"), p.dayTimeline.events.map { it.text }.toSet())
    }

    @Test fun calendarKeepsPredictionsAndUsesWishesOnlyWithoutExplicitDesires() {
        val data = payload("""{"items":[{"kind":"daily","id":"m"},{"kind":"wish","id":"w"}],
            "routines":["tea"],"cycles":[{"nextPredicted":"2030-02-02","windowStart":"2030-02-01",
            "windowEnd":"2030-02-03","history":["2030-01-05"]}]}""")
        val a = data.parseCalendar(AlmanacState())
        assertEquals("m", a.marks.single().id)
        assertEquals("w", a.desires.single().id)
        assertEquals("tea", a.routines.single().text)
        val c = a.cycles.single()
        assertEquals("2030-02-02", c.nextPredicted)
        assertEquals("2030-02-01", c.windowStart)
        assertEquals("2030-02-03", c.windowEnd)
        assertEquals("2030-01-05", c.history.single().text)
        assertTrue((data + payload("""{"desires":[]}""")).parseCalendar(a).desires.isEmpty())
    }

    @Test fun flatCalendarUsesLocalDayAndDoesNotDuplicateTomorrow() {
        val date = LocalDate.of(2030, 2, 1)
        val today = date.atStartOfDay(ZoneId.systemDefault())
        val tomorrow = today.plusDays(1).toInstant()
        val state = KinUiState(almanac = AlmanacState(selectedDate = date)).withSection("calendar7d",
            payload("""[{"kind":"daily","title":"tea","at":"${today.toInstant()}"},
                {"kind":"wish","title":"walk","at":"$tomorrow"}]"""), today.toInstant().toEpochMilli())
        assertTrue(state.almanac.desires.isEmpty())
        assertEquals("2月2日 · walk", state.presence.laterDays.single().title)
        assertEquals(listOf("tea", "2月2日 · walk"), state.presence.nextUp.map { it.title })
    }

    @Test fun outingsAndCreationArtifacts() {
        fun outings(route: String, json: String) =
            KinUiState().withSection(route, payload(json), 0).almanac.outings.map { it.text }
        assertEquals(listOf("a", "b", "c"), outings("explore",
            """{"explorations":["a"],"findings":["b"],"wishes":["c"]}"""))
        assertEquals(listOf("a", "b"), outings("outing",
            """{"outing":{"exploration":{"current":null,"last":{"text":"a"}},"creation":{"current":{"text":"b"}}}}"""))
        val row = KinUiState().withSection("creations", payload("""{"creations":[{"id":"lake-run","title":"明信片","summary":"card",
            "artifacts":[{"path":"lake/postcard.md","name":"postcard","bytes":42}]}]}"""), 0).shelf.creations.single()
        assertEquals("lake/postcard.md", row.files.single().ref.raw)
        assertEquals("card", row.text)
    }

    @Test fun readLetterBodySurvivesMetadataRefreshById() {
        val list = payload("""{"letters":[{"id":"a","opened":true},{"id":"b","sealed":true}]}""")
        val read = KinUiState().withSection("letters", list, 0)
        assertEquals(listOf(false, true), read.shelf.letters.map { it.sealedUntil != null })
        val initial = read.almanac
        for (key in listOf("text", "content", "body")) {
            val letters = initial.letters.withReadLetter("a", payload("""{"$key":"note"}"""))
            val refreshed = KinUiState(almanac = initial.copy(letters = letters))
                .withSection("letters", list, 0).withSection("pagesPreview", list, 0)
            assertEquals(listOf("note", ""), refreshed.almanac.letters.map { it.text })
        }
    }

    @Test fun studioTracksSealedSeatEventsAndBothWeaveFormats() {
        val work = KinUiState().withSection("work", payload("""{"tasks":[{"id":"t","label":"lake","generation":4,
            "blindBatches":[{"batchId":"b","sealed":true},{"batchId":"c","sealed":false}],
            "files":[{"path":"lake/card.md"}]}],"specialists":[{"specialistId":"s","mode":"ask"}]}"""), 0).studio
        assertEquals("ask", work.seats.single().permission)
        assertEquals(4, work.generationFor("t"))
        assertEquals(1, work.generationFor("other"))
        val task = work.tasks.single()
        assertEquals("lake", task.title)
        assertEquals(setOf("b"), task.sealedBatches)
        assertEquals("lake/card.md", task.results.single().id)
        val room = payload("""{"seatStates":[{"specialistId":"s","approvalMode":"once"}],"events":[
            {"seq":1,"specialistId":"s","message":"draft","batchId":"b","seatIndex":0},
            {"seq":2,"batchId":"b","weave":{"knots":[{"text":"old"}],"claims":[{"summary":"new","ev":["quote"]}]}},
            {"seq":3,"batchId":"c","seatTotal":2,"weave":{"consensus":"agreed"}}]}""")
        val state = room.parseRoom(work.copy(selectedTaskId = "t"))
        assertEquals("once", state.seats.single().permission)
        assertEquals("s", state.seats.single().name)
        assertEquals(listOf(true, false, false), state.roomEvents.map { it.blind })
        assertEquals("s", state.roomEvents.first().actor)
        assertEquals("draft", state.roomEvents.first().text)
        val knots = state.roomEvents[1].knots
        assertEquals(listOf("old", "new"), knots.map { it.text })
        assertEquals("quote", knots.last().evidence.single().text)
        assertEquals("agreed", state.roomEvents.last().knots.single().text)
        assertSame(state, state.withUnsealedBatch("t", "b", 3))
        val opened = state.withUnsealedBatch("t", "b", 4)
        assertTrue("b" in opened.unsealedBatches)
        assertFalse(room.parseRoom(opened).roomEvents.first().blind)
    }
}
