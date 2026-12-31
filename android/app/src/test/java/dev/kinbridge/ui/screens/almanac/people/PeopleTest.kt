package dev.kinbridge.ui.screens.almanac.people

import dev.kinbridge.ui.Delivery
import dev.kinbridge.ui.DeliveryKind
import dev.kinbridge.ui.DeliveryState
import dev.kinbridge.ui.Fixtures
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.DeliveryAct
import dev.kinbridge.ui.screens.isForPeople
import dev.kinbridge.ui.withSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    @Test fun suggestedChangesExplainTheConflictInChinese() {
        val data = dev.kinbridge.ui.payload("""{"personId":"p","items":[
            {"text":"喜欢茶","pendingSuggestion":{"reason":"owner-edited-conflict","text":"喜欢咖啡"}},
            {"text":"常散步","pendingSuggestion":{"reason":"inferred-conflict","text":"常跑步"}},
            {"text":"在学琴","pendingSuggestion":{"reason":"owner-edited-retire-suggested","action":"retire"}}
        ],"updatedOwnerEdited":2,"retiredOwnerEdited":1,"rejectedUpserts":[{}]}""")
        val card = KinUiState().withSection("impressions", data, 0).people.impressions.getValue("p")
        assertTrue(card.items[0].change!!.because!!.contains("手动编辑"))
        assertTrue(card.items[1].change!!.because!!.contains("猜测"))
        assertTrue(card.items[2].change!!.because!!.contains("归档"))
        assertEquals("更新了 2 条你编辑过的印象，归档了 1 条你编辑过的印象，有 1 条未保存", card.summary)
    }

    private val people = listOf("people", "contact", "impressions").fold(KinUiState()) { state, route ->
        val reading = Fixtures.asked.first { it.route == route }
        state.withSection(reading.route, reading.data(), Fixtures.now, reading.query, Fixtures.zone)
    }.people

    private fun sent(state: DeliveryState, checkAt: Long? = null) =
        Delivery(Ref("d"), DeliveryKind.RELAY, "Maya", "明天降温", "微信", Fixtures.now, state, null, checkAt)

    @Test fun everybodyInTheBookHasAPage() {
        assertTrue(people.people.any { it.isYou })
        for (one in people.people) assertEquals(one.name, people.someone(one.ref)?.name)
        for (one in people.groups) assertTrue(people.someone(one.ref)!!.isGroup)
        assertEquals(Words.you, Someone.One(people.people.first { it.isYou }).who)
    }

    @Test fun onlyWhatIsNotSettledCanStillBeAnswered() {
        assertEquals(listOf(DeliveryAct.CANCEL, DeliveryAct.RETRY), sent(DeliveryState.WAITING).acts)
        // Kin looks once more by herself: until then it can go out again. Afterwards somebody has to say what became of it.
        assertTrue(DeliveryAct.RETRY in sent(DeliveryState.UNSURE, Fixtures.now + 60_000).acts)
        assertFalse(DeliveryAct.RETRY in sent(DeliveryState.UNSURE).acts)
        assertEquals(sent(DeliveryState.UNSURE).acts, sent(DeliveryState.REVIEW).acts)
        for (state in listOf(DeliveryState.ARRIVED, DeliveryState.CALLED_OFF, DeliveryState.TAKEN_BACK)) assertTrue(sent(state).acts.isEmpty())
    }

    @Test fun whatWasSentIsToldInWords() {
        val now = Fixtures.now
        for (delivery in people.deliveries + DeliveryState.entries.map(::sent)) assertTrue(deliveryLine(delivery, now), deliveryLine(delivery, now).isForPeople())
        assertTrue(deliveryLine(sent(DeliveryState.UNSURE), now).endsWith("送达状态未知"))
    }

    @Test fun whatIsTypedBackToWhatWasKnownIsNoChange() {
        val changes = Changes()
        changes.set("name", "Lia", "Liam")
        assertEquals("Lia", changes["name"])
        assertEquals("name", changes.latest)
        assertTrue(changes.goesOut)
        changes.set("name", "Liam", "Liam")
        assertTrue(changes.isEmpty)
        // What one notes for oneself is nothing the host has to be told.
        changes.set("remark", "左撇子", "")
        assertFalse(changes.isEmpty)
        assertFalse(changes.goesOut)
        changes.forget()
        assertTrue(changes.isEmpty)
        assertNull(changes.latest)
    }
}
