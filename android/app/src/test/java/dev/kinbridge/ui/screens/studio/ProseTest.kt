package dev.kinbridge.ui.screens.studio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val code = SpanStyle(background = Color.Gray)
private val strong = SpanStyle(fontWeight = FontWeight.Medium)
private val light = SpanStyle(background = Color.Green)

class ProseTest {
    @Test fun `what a helper wrote is taken apart`() {
        val all = stretchesOf("# 找到了\n\n第一段，\n还是第一段。\n\n- 一\n* 二\n1. 三\n\n---\n```kotlin\nval a = 1\n\nval b = 2\n```\n完")
        assertEquals(
            listOf(
                Stretch.Title("找到了"), Stretch.Words("第一段，\n还是第一段。"), Stretch.Point("·", "一"), Stretch.Point("·", "二"), Stretch.Point("1.", "三"),
                Stretch.Code("val a = 1\n\nval b = 2"), Stretch.Words("完"),
            ),
            all,
        )
    }

    @Test fun `code that never ends is shown all the same`() = assertEquals(listOf(Stretch.Words("看"), Stretch.Code("a\nb")), stretchesOf("看\n```\na\nb"))

    @Test fun `signs for writing become what they mean`() {
        val set = set("已输出 `poller.patch`，**很重要**，见[这里](https://example.org/a)。", code, strong)
        assertEquals("已输出 poller.patch，很重要，见这里。", set.text)
        assertEquals(listOf("poller.patch", "很重要"), set.spanStyles.map { set.text.substring(it.start, it.end) })
    }

    @Test fun `a quote lights up where it stands`() {
        val lit = AnnotatedString("读不到就马上再试，太急了。").lit(listOf("马上再试，太急了。", "没有的话"), light)
        assertEquals(listOf("马上再试，太急了"), lit.spanStyles.map { lit.text.substring(it.start, it.end) })
    }

    @Test fun `keeping the last line together moves no style`() {
        val plain = "这是一段足够长的话，结尾要在一起的字"
        val at = plain.indexOf("结尾")
        val kept = AnnotatedString(plain, listOf(AnnotatedString.Range(light, at, plain.length))).keepingItsEnd()
        val span = kept.spanStyles.single()
        assertEquals("结尾要在一起的字", kept.text.substring(span.start, span.end).replace("\u2060", ""))
        assertEquals(plain, kept.text.replace("\u2060", ""))
    }
}

class FileTextTest {
    @Test fun largeLogsKeepEveryLineAndWholeSurrogatePairs() {
        val text = "a".repeat(3999) + "🌧" + "b".repeat(4001) + "\n".repeat(4000) + "last"
        val parts = dev.kinbridge.ui.screens.textChunks(text)
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 4000 && it.count { c -> c == '\n' } <= 60 })
        assertTrue(parts.none { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
    }

    private val patch = """
        diff --git a/src/poller.py b/src/poller.py
        index 1..2 100644
        --- a/src/poller.py
        +++ b/src/poller.py
        @@ -10,4 +10,5 @@ def read():
             value = ask()
        -    retry()
        +    wait(5)
        +    retry()
             return value
        --- a/notes.md
        +++ b/notes.md
        @@ -1 +1 @@
        -old
        +new
    """.trimIndent()

    @Test fun `a patch is told file by file, without its own signs`() {
        assertTrue(isPatch(patch))
        val (first, second) = changesOf(patch)
        assertEquals(listOf("poller.py", "notes.md"), listOf(first.name, second.name))
        assertEquals(2 to 1, first.more to first.less)
        assertEquals("def read():", first.parts.single().where)
        assertEquals(listOf(' ' to "value = ask()", '-' to "retry()", '+' to "wait(5)", '+' to "retry()", ' ' to "return value"), first.parts.single().lines.map { it.sign to it.text })
        assertEquals(1 to 1, second.more to second.less)
    }

    @Test fun `a line that begins like a head is still a line`() {
        val lines = changesOf("--- a/x.md\n+++ b/x.md\n@@ -1,2 +1,2 @@\n a\n--- eine Liste\n+++ zwei\n").single().parts.single().lines
        assertEquals(listOf(' ', '-', '+'), lines.map { it.sign })
    }

    @Test fun `lists and named values become tables`() {
        assertEquals(Table(listOf("天", "电压"), listOf(listOf("周一", "3,2"), listOf("周二", "2.9")), 0), tableOf("a.csv", "天,电压\n周一,\"3,2\"\n周二,2.9\n"))
        assertEquals(Table(emptyList(), listOf(listOf("读到", "1200"), listOf("好了", "是")), 0), tableOf("a.json", """{"读到":1200,"好了":true}"""))
        assertEquals(Table(listOf("天", "电压"), listOf(listOf("一", ""), listOf("", "3")), 0), tableOf("a.json", """[{"天":"一"},{"电压":3}]"""))
        assertNull(tableOf("a.json", """{"a":{"b":1}}"""))
        assertNull(tableOf("a.json", "{"))
        assertNull(tableOf("a.md", "a,b"))
        assertEquals(5, tableOf("a.csv", "n\n" + (1..65).joinToString("\n"))!!.left)
    }

    @Test fun `every kind of file has its own look`() {
        assertEquals(FileView.PATCH, viewOf("poller.patch", "text/plain"))
        assertEquals(FileView.PROSE, viewOf("report.md", "text/markdown"))
        assertEquals(FileView.TABLE, viewOf("night.csv", "text/csv"))
        assertEquals(FileView.PAGE, viewOf("a.svg", "image/svg+xml"))
        assertEquals(FileView.PICTURE, viewOf("a.png", "image/png"))
        assertEquals(FileView.NONE, viewOf("a.pdf", "application/pdf"))
        assertEquals(FileView.PLAIN, viewOf("README", "text/plain"))
    }
}
