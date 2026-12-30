package dev.kinbridge.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastLineTest {
    private val joiner = '\u2060'
    private fun plain(text: String) = text.replace(joiner.toString(), "")

    /** The last place at which a line of [text] may still end. */
    private fun breaks(text: String): String {
        var at = text.length - 1
        while (at > 0 && (text[at] == joiner || text[at - 1] == joiner || !Character.isIdeographic(text[at].code))) at--
        return plain(text.take(at)) + "|" + plain(text.drop(at))
    }

    @Test fun theEndHoldsTogether() {
        assertEquals("她把昨天的照片收进|了书页里。", breaks(keepLastLine("她把昨天的照片收进了书页里。")))
    }

    @Test fun nothingAPersonReadsIsChanged() {
        for (text in listOf("温室的传感器夜里会断线，她让 Codex 写了一个补丁", "明天 09:00", "一家人👨‍👩‍👧‍👦都在", "第一行很长很长很长\n第二行也很长很长")) {
            assertEquals(text, plain(keepLastLine(text)))
        }
    }

    @Test fun shortWordsStayAsTheyAre() {
        assertEquals("今天来了", keepLastLine("今天来了"))
        assertEquals("", keepLastLine(""))
    }

    @Test fun everyParagraphHasItsOwnLastLine() {
        val lines = keepLastLine("第一行很长很长很长\n第二行也很长很长").split('\n')
        assertTrue(lines.all { joiner in it })
    }

    @Test fun wordsInLatinLettersAreLeftToTheSpaces() {
        assertFalse(joiner in keepLastLine("The sensor dies in the cold at night"))
    }

    /** Cut as the phone's own dictionary cuts them, put together as on the web (ui/Phrases.tsx). */
    @Test fun aLineEndsBetweenTwoWords() {
        fun pieces(vararg words: String) = phrasesOf(words.toList()).joinToString("|")
        assertEquals("傍晚|转小雨，|出门|带深绿|折叠伞", pieces("傍晚", "转", "小雨", "，", "出门", "带", "深", "绿", "折叠", "伞"))
        assertEquals("里斯本|慢节奏|长周末|行程单", pieces("里斯本", "慢", "节奏", "长", "周末", "行程", "单"))
        assertEquals("接上|以后，|她做事时|就能用。", pieces("接", "上", "以后", "，", "她", "做事", "时", "就", "能", "用", "。"))
        assertEquals("说说|「温室|自动化」", pieces("说", "说", "「", "温室", "自动", "化", "」"))
    }

    @Test fun aTitleReadsAsItWasWritten() {
        for (text in listOf("给温室传感器换一颗新 CR2032 低温电池", "一家人👨‍👩‍👧‍👦都在", "", "好", "她眼里的你")) assertEquals(text, plain(keepWords(text)))
    }

    @Test fun aLineEndsAfterAComma() {
        val set = keepClauses("傍晚转小雨，出门带深绿折叠伞")!!
        assertEquals("傍晚转小雨，出门带深绿折叠伞", plain(set))
        assertEquals("傍晚转小雨，", plain(set.split(Regex("(?<=，)(?!$joiner)")).first()))
        assertTrue(endsAClause(set, set.indexOf('，') + 1))
        assertFalse(endsAClause(set, 3))
        assertEquals(null, keepClauses("里斯本慢节奏长周末行程单"))
    }

    @Test fun aNumberStaysWithWhatItCounts() {
        assertEquals("合同|第 14 条|调价|上限", phrasesOf(listOf("合同", "第 14 ", "条", "调价", "上限")).joinToString("|"))
        val set = keepWords("合同第 14 条调价上限")
        assertTrue(" ${joiner}14" in set && " ${joiner}条" in set)
        assertTrue("CR2032 低" in plain(keepWords("给温室传感器换一颗新 CR2032 低温电池")))
        assertFalse("CR2032 $joiner" in keepWords("给温室传感器换一颗新 CR2032 低温电池"))
    }
}
