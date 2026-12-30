package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.ElsewhereTurn
import dev.kinbridge.ui.Fixtures.read
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.MemoryState
import dev.kinbridge.ui.Ref
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkMenusTest {
    private val said = persistentListOf(
        ElsewhereTurn(Ref("1"), "今晚降温，记得关窗", 1, byKin = true, app = "微信", arrived = true),
        ElsewhereTurn(Ref("2"), "收到", 2, byKin = false, app = null, arrived = true),
        ElsewhereTurn(Ref("3"), "还没送到的一句", 3, byKin = true, app = "飞书", arrived = false),
    )
    private val state = KinUiState(memory = MemoryState(elsewhere = said))

    @Test fun whatThereIsNothingOfIsNotOffered() {
        assertTrue(linesToBring(KinUiState(), {}, null).isEmpty())
        assertEquals(listOf("找任何东西"), linesToBring(KinUiState(), {}, {}).map { it.label })
        assertEquals(listOf("别处说过的一句"), linesToBring(state, {}, null).map { it.label })
    }

    @Test fun oneSeesWhoSaidItAndSheReadsThatItWasHer() {
        val brought = mutableListOf<Along>()
        val lines = linesFromElsewhere(said) { brought += it }
        assertEquals("what never arrived was not said", listOf("微信，她", "对方"), lines.map { it.detail })
        lines.forEach { it.act() }
        assertEquals(listOf("微信上你说的「今晚降温，记得关窗」", "别处有人说的「收到」"), brought.map { it.line })
        for (one in brought) assertEquals(Origin.ELSEWHERE, apart(together(one, ""))!!.origin)
    }

    @Test fun aTaskThatIsPrivateStaysWhereItIs() {
        val all = read("work")
        val offered = linesToBring(all, {}, null).firstOrNull { it.label == "工作室里的一件事" }?.within.orEmpty().map { it.label }
        assertTrue(offered.isNotEmpty())
        assertTrue(all.work.tasks.filter { it.confidential || it.away || it.takenBack }.none { it.title in offered })
    }

    @Test fun theTalkOffersWhatItCanDoNow() {
        fun labels(talk: DialogueState) = linesOfTheTalk(state.copy(dialogue = talk), {}, {}, {}).map { it.label }
        assertEquals(listOf("悄悄话", "别处说过的", "放大"), labels(DialogueState(detent = DialogueDetent.HALF)))
        assertEquals(listOf("缩小"), labels(DialogueState(detent = DialogueDetent.FULL, shutterActive = true)))
        assertFalse("别处说过的" in linesOfTheTalk(KinUiState(), {}, {}, {}).map { it.label })
    }
}
