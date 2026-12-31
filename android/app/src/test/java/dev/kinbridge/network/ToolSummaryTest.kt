package dev.kinbridge.network

import dev.kinbridge.data.local.ChatMessageEntity
import dev.kinbridge.ui.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ToolSummaryTest {
    private val ref = "@kin-ref:" + "a".repeat(32)

    @Test fun resultsUpdateTheOriginalStepsEvenWhenTheyArriveOutOfOrder() {
        val stream = ReplyStream()
        stream.accept("""{"type":"tool","id":"a","name":"web_search","arguments":{"query":"云"},"status":"running","summary":"正在查资料"}""")
        stream.accept("""{"type":"tool","id":"b","name":"web_fetch","status":"running"}""")
        stream.accept("""{"type":"tool","id":"b","status":"done","summary":"打开网页","count":1}""")
        assertEquals("正在查资料 · 已完成 1 步", Words.toolHeadline(stream.toolSteps.toToolSteps(), null))
        stream.accept("""{"type":"tool","id":"a","status":"error","detail":"连接中断"}""")
        stream.accept("""{"type":"done","toolSummary":"查阅结束","text":"示例"}""")
        assertEquals("示例", stream.finish())
        assertEquals(listOf("web_search", "web_fetch"), stream.tools.map { it.first })
        assertEquals("云", stream.tools.first().second["query"].toString().trim('"'))
        val steps = stream.toolSteps.toToolSteps()
        assertEquals(listOf("✕", "✓"), steps.map { Words.toolStepGlyph(it.status) })
        assertFalse(steps.first().summary.contains("正在"))
        assertEquals("已完成 1 步 · 1 步失败", Words.toolHeadline(steps, null))
        assertEquals("查阅结束", Words.toolHeadline(steps, stream.toolSummary))
    }

    @Test fun fromHistoryToRoomAndBackWithMaskedDetails() {
        val rows = Json.parseToJsonElement("""[{"sessionSeq":9,"role":"assistant","text":"示例","toolSummary":"核对了两项",
            "tools":[{"id":"a","name":"web_search","arguments":{"query":"$ref"},"summary":"检查资料","count":2,
            "status":"done","detail":"结果 $ref"},{"name":"kin_recall"}]}]""")
        val turn = parseTurns(rows).single()
        assertEquals(turn, parseTurns(payload("""{"turns":$rows}""")).single())
        assertEquals(listOf("web_search", "kin_recall"), turn.tools)
        val history = ToolHistory(turn.toolSteps, turn.toolSummary)
        val stored = history.encode()
        assertEquals(history, decodeTools(stored))
        val ui = ChatMessageEntity("local", 9, null, "assistant", turn.text, "CONFIRMED", 0, 0, tools = stored).turn(turn.text)
        assertEquals("核对了两项", ui.did)
        assertEquals(2, ui.toolSteps.first().count)
        assertEquals("检查资料", ui.toolSteps.first().summary)
        assertTrue(ui.toolSteps.first().detail!!.text.contains("query"))
        assertTrue(ui.toolSteps.first().detail!!.text.contains("结果 〔私密内容〕"))
        assertFalse(ui.toString().contains("@kin-ref"))
    }

    @Test fun legacyAndUntrustedText() {
        val old = "web_search\nkin_recall"
        assertEquals(old, decodeTools(old).encode())
        assertEquals(decodeTools(old), decodeTools("""[{"name":"web_search"},{"name":"kin_recall"}]"""))
        assertTrue(decodeTools("{broken").tools.isEmpty())
        val steps = listOf(ToolCallRecord("web_search", summary = """{"x":1}""", status = "running")).toToolSteps()
        assertEquals("◌", Words.toolStepGlyph(steps.single().status))
        assertEquals("正在搜索网页", Words.toolHeadline(steps, "结束"))
        val done = decodeTools("web_search").tools.toToolSteps()
        assertEquals(Words.toolWord("web_search"), Words.toolHeadline(done, """{"x":1}"""))
        assertFalse(Words.toolHeadline(done, "核对\n$ref")!!.contains("@kin-ref"))
        assertEquals(1, Words.toolHeadline(done, "核对\n完成")!!.lines().size)
    }

    @Test fun studioKeepsTheOriginalWordsAndOnlyExpandsMaskedDetail() {
        fun read(extra: String) = KinUiState(studio = StudioState(selectedTaskId = "t"))
            .withSection("work/room", payload("""{"events":[{"seq":1,"kind":"status","message":"正在检查资料"$extra}]}"""), 0, mapOf("id" to "t"))
            .openRoom()!!.events.single()
        val step = read(""","status":"running","toolDetail":"结果 $ref"""")
        assertEquals(read("").text, step.text)
        assertEquals(ToolStepStatus.RUNNING, step.stepStatus)
        assertEquals(Verbatim("结果 〔私密内容〕"), step.rawDetail)
    }

    @Test fun stringifiedArgumentsFromHostWireFormatAreParsedCleanly() {
        val stream = ReplyStream()
        stream.accept("""{"type":"tool","id":"c1","name":"web_search","arguments":"{\"query\":\"弹簧阻尼\"}","status":"running","summary":"正在搜索网页"}""")
        stream.accept("""{"type":"tool","id":"c1","name":"web_search","arguments":"{\"query\":\"弹簧阻尼\"}","status":"done","summary":"查了查「弹簧阻尼」","count":3,"detail":"弹簧阻尼"}""")
        stream.accept("""{"type":"done","text":"好了"}""")
        assertEquals("好了", stream.finish())
        assertEquals(1, stream.toolSteps.size)
        assertEquals("弹簧阻尼", stream.tools.single().second["query"].toString().trim('"'))
        val steps = stream.toolSteps.toToolSteps()
        assertEquals("查了查「弹簧阻尼」", steps.single().summary)
        assertEquals(3, steps.single().count)
        assertTrue(steps.single().detail!!.text.contains("弹簧阻尼"))
    }
}
