package dev.kinbridge.ui.screens.dialogue

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.Recalled
import dev.kinbridge.ui.RecalledMemory
import dev.kinbridge.ui.RecalledSpan
import dev.kinbridge.ui.Ref
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProseTest {
    private fun shown(text: String) = written(text, isWhole = false)

    @Test fun emphasisIsSeenAndItsSignsAreNot() {
        val set = shown("今天**很冷**，记得`热水`")
        assertEquals("今天很冷，记得热水", set.text.text)
        assertEquals(listOf(2 to 4, 7 to 9), set.text.spanStyles.map { it.start to it.end })
        assertEquals(FontWeight.Bold, set.text.spanStyles.first().item.fontWeight)
        assertEquals(FontFamily.Monospace, set.text.spanStyles.last().item.fontFamily)
    }

    @Test fun headingsAndPointsLoseTheirSigns() = assertEquals("今天\n·  买菜\n·  浇水", shown("## 今天\n- 买菜\n* 浇水").text.text)

    @Test fun everyLetterIsFoundAgain() {
        val text = "## 早\n**雪**停了"
        val set = written(text)
        for (letter in listOf('早', '雪', '停', '了')) assertEquals(letter, set.text.text[set.placeOf(text.indexOf(letter))])
        assertEquals(set.text.length, set.placeOf(text.length))
    }

    @Test fun wholeClausesLightUp() {
        val text = "你说过不喝咖啡，所以泡了茶。\n晚点再聊"
        assertEquals("你说过不喝咖啡", text.substring(tidyLit(text, 1, 6)!!))
        assertEquals("the one clause that is mostly meant", "所以泡了茶", text.substring(tidyLit(text, 6, 13)!!))
        assertEquals("one paragraph", "所以泡了茶", text.substring(tidyLit(text, 8, 17)!!))
        assertNull(tidyLit(text, 7, 8))
        assertNull(tidyLit(text, 5, 5))
    }

    @Test fun whatTheHostCountsElsewhereIsLeftAlone() {
        fun one(id: String, out: Boolean = false) = RecalledMemory(Memory(Ref(id), "不喝咖啡", null, null, false, false, null), null, out, true, true, true, true)
        fun recalled(vararg spans: RecalledSpan, out: Boolean = false) = Recalled(1, persistentListOf(one("a", out), one("b")), persistentListOf(*spans))
        val text = "不喝咖啡，那就喝茶"
        assertEquals(listOf(Lit(0, 4, Ref("a"))), recalled(RecalledSpan(0, 4, Ref("a")), RecalledSpan(120, 140, Ref("b"))).litIn(text, text))
        assertEquals("nothing lights up that was left out", emptyList<Lit>(), recalled(RecalledSpan(0, 4, Ref("a")), out = true).litIn(text, text))
        assertEquals("the words have moved", listOf(Lit(5, 9, Ref("b"))), recalled(RecalledSpan(8, 12, Ref("b"))).litIn("〔x〕不喝咖啡，那就喝茶", text))
    }
}
