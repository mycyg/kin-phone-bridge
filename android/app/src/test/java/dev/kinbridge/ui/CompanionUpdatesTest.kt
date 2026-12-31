package dev.kinbridge.ui

import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.inMemoryPreferences
import dev.kinbridge.ui.actions.ShelfRequests
import dev.kinbridge.ui.actions.StudioRequests
import dev.kinbridge.ui.actions.TalkRequests
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.*
import org.junit.Test

class CompanionUpdatesTest {
    private val initial = KinUiState(studio = StudioState(selectedTaskId = "w"))
        .withSection("work", payload("""{"work":[{"id":"w","state":"running","generation":1,"label":"整理相册"}]}"""), 0)

    private fun KinUiState.poll(json: String) = withSection("work/room", payload(json), 0, work.roomRequest("w").query)

    @Test fun pollTracksRawCursorAndUpdatesTheTaskWithoutAnotherListRead() {
        assertEquals(mapOf("id" to "w"), initial.work.roomRequest("w").query)
        val first = initial.poll("""{"events":[{"seq":5,"text":"开始了"},{"seq":6,"retracted":true}]}""")
        assertEquals(mapOf("id" to "w","sinceSeq" to "6","limit" to "50"), first.work.roomRequest("w").query)
        val next = first.poll("""{"task":{"state":"running","configVersion":4,"generation":1,
            "approvals":[{"id":"a","summary":"看看文件"}],"questions":[{"id":"q","specialistId":"claude","text":"可以吗"}],
            "seats":[{"specialistId":"claude","mode":"auto"}]},"events":[{"seq":7,"text":"等你回复"}]}""")
        val live = next.work.tasks.single()
        assertEquals(listOf(5L,7L), next.work.room!!.events.map { it.seq })
        assertEquals(4, live.configVersion)
        assertEquals(Tier.FREE_HERE, live.seats.single().tier)
        assertEquals("a", live.approvals.single().ref.raw)
        assertEquals("a", next.studio.pendingApprovals.single().id)
        val ask = StudioRequests.reply(live.questions.single(), 1, "好", "r", live.seats.single() to Tier.ASK_KIN, live.configVersion)
        assertEquals(payload("""{"specialistId":"claude","mode":"kin-approve","expectedConfigVersion":4}"""), ask.body!!.obj("seat"))
        val empty = next.poll("""{"task":{"approvals":[],"questions":[]},"events":[]}""")
        assertTrue(empty.work.tasks.single().approvals.isEmpty())
        assertTrue(empty.work.tasks.single().questions.isEmpty())
        assertEquals("7", empty.work.roomRequest("w").query["sinceSeq"])
        val restarted = empty.poll("""{"task":{"generation":2},"events":[]}""")
        assertEquals(2, restarted.work.tasks.single().generation)
        assertTrue(restarted.work.room!!.events.isEmpty())
        assertEquals(mapOf("id" to "w"), restarted.work.roomRequest("w").query)
        assertNull(empty.poll("""{"reset":true}""").work.roomRequest("w").query["sinceSeq"])
    }

    @Test fun terminalRoomsStopPolling() {
        assertTrue(initial.work.tasks.single().pollRoom())
        for (state in listOf("completed","done","failed","stopped","cancelled","interrupted","archived")) {
            assertFalse(state, initial.poll("""{"task":{"state":"$state"}}""").work.tasks.single().pollRoom())
        }
        assertFalse(initial.poll("""{"task":{"archived":true}}""").work.tasks.single().pollRoom())
    }

    @Test fun lastNightAndArchiveKeepTheHostsDate() {
        val run = """{"examined":7,"archived":3,"synthesized":1,"summary":"整理好了"}"""
        assertEquals("上次看过 7 条记忆，收起 3 条，合成 1 条，整理好了", payload("""{"run":$run}""").sleepSummary())
        assertEquals(payload(run).sleepSummary(), payload("""{"run":$run}""").sleepSummary())
        val archive = payload("""{"items":[{"archive_id":"a","archived_at":"2026-01-01T00:00:00Z","restorable":true,"content":"初雪"}]}""")
        assertEquals(1767225600000L, archive.sleepArchive(Fixtures.zone).single().archivedAt)
    }

    @Test fun whisperOnlyClearsOnRequestAndTrimsOnlyTheOutgoingHistory() {
        val turns = persistentListOf(ShutterTurnUi("user", "好".repeat(4100)), ShutterTurnUi("assistant", "嗯"))
        val peek = DialogueState(shutterActive = true, shutterMessages = turns).atDetent(DialogueDetent.PEEK)
        assertTrue(peek.shutterActive)
        assertEquals(turns, peek.leaveWhisper(false).shutterMessages)
        val rows = TalkRequests.whisper("再聊聊", peek.shutterMessages).body!!.rows("history")
        assertEquals(4000, rows.first().str("text")!!.length)
        assertEquals("嗯", rows.last().str("text"))
        assertEquals(4100, peek.shutterMessages.first().wire.length)
        assertTrue(peek.leaveWhisper(true).shutterMessages.isEmpty())
    }

    @Test fun diaryKeepsEarlierPagesAndDropsOverlap() {
        val first = initial.withSection("diary", payload("""{"entries":[{"id":"a","text":"今天"}],"nextCursor":"older","replies":"enabled"}"""), 0)
        val ask = ShelfRequests.diary(30, first.shelf.diaryCursor)
        assertEquals(mapOf("limit" to "30","cursor" to "older"), ask.query)
        val more = first.withSection("diary", payload("""{"entries":[{"id":"a","text":"今天"},{"id":"b","text":"昨天"}],"hasMore":true}"""), 0, ask.query)
        assertEquals(listOf("今天","昨天"), more.shelf.diary.map { it.text })
        assertTrue(more.shelf.diaryTakesReplies)
        assertEquals("b", more.shelf.diaryCursor)
        assertNull(more.withSection("diary", payload("""{"entries":[]}"""), 0, mapOf("cursor" to "b")).shelf.diaryCursor)
    }

    @Test fun companionChoiceMigratesOnlyAtFirstOpen() {
        val clean = inMemoryPreferences()
        assertFalse(AppPrefs(clean).companionFeatureEnabled)
        clean.edit().putString("saved_toy_name", "设备").apply()
        assertFalse(AppPrefs(clean).companionFeatureEnabled)
        for (key in listOf("saved_toy_mac", "base_url", "viotec_drive_style")) {
            val existing = inMemoryPreferences()
            existing.edit().putString(key, "saved").apply()
            val prefs = AppPrefs(existing)
            assertTrue(prefs.companionFeatureEnabled)
            prefs.companionFeatureEnabled = false
            assertFalse(AppPrefs(existing).companionFeatureEnabled)
        }
        assertNull(AppPrefs(clean).keystoreError)
        clean.edit().putString("phone_token_enc", "!invalid").apply()
        assertTrue(AppPrefs(clean).keystoreError!!.contains("重新配对"))
    }

    @Test fun retiredTraitsStayReadableAndMoodNumbersAreOptional() {
        val traits = payload("""{"traits":[{"status":"revoked","text":"曾经爱熬夜"},{"status":"retired","text":"喜欢冬天"}]}""").parseTraits(Fixtures.zone)
        assertEquals(2, traits.count { it.retired })
        val mood = initial.withSection("home",payload("""{"state":{"valence":-0.4,"arousal":0.2},"drives":{"boredom":{"threshold":60}}}"""),0)
        assertEquals(listOf("愉悦度 -0.4","唤醒度 0.2","无聊感 · 阈值 60"), mood.now.moodDetails)
    }
}
