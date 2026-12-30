package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.FileKind
import dev.kinbridge.ui.Words
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How a file can be shown on a phone. */
internal enum class FileView { PATCH, TABLE, PROSE, PAGE, PICTURE, PLAIN, NONE }

private val elsewhere = Regex("\\.(?:pdf|docx?|pages|rtf|epub|xlsx?|numbers|sqlite3?|db|parquet)$", RegexOption.IGNORE_CASE)

/** Some documents only open elsewhere. */
internal fun viewOf(name: String, mime: String): FileView {
    val kind = mime.substringBefore(';').trim()
    return when {
        kind == "text/html" || kind == "image/svg+xml" || name.endsWith(".svg", ignoreCase = true) -> FileView.PAGE
        kind.startsWith("image/") -> FileView.PICTURE
        elsewhere.containsMatchIn(name) -> FileView.NONE
        else -> when (Words.fileKind(name)) {
            FileKind.PATCH -> FileView.PATCH
            FileKind.DOCUMENT -> FileView.PROSE
            FileKind.SHEET, FileKind.DATA -> FileView.TABLE
            FileKind.PICTURE -> FileView.PICTURE
            FileKind.PAGE -> FileView.PAGE
            FileKind.CODE, FileKind.LOG -> FileView.PLAIN
            FileKind.SLIDES, FileKind.SOUND, FileKind.VIDEO, FileKind.ARCHIVE -> FileView.NONE
            FileKind.OTHER -> if (kind.startsWith("text/")) FileView.PLAIN else FileView.NONE
        }
    }
}

@Immutable internal data class PatchLine(val sign: Char, val text: String)
@Immutable internal data class PatchPart(val where: String, val lines: List<PatchLine>)
@Immutable internal data class PatchedFile(val name: String, val more: Int, val less: Int, val parts: List<PatchPart>)

private val patchHead = Regex("^(?:diff --git |--- \\S)", RegexOption.MULTILINE)
private val patchPart = Regex("^@@ .* @@", RegexOption.MULTILINE)
internal fun isPatch(text: String) = patchHead.containsMatchIn(text) && patchPart.containsMatchIn(text)

private val patchNoise = Regex("^(?:diff --git|index|new file|deleted file|similarity|rename|old mode|new mode|\\\\ No newline)")
private val hunk = Regex("^@@ .*? @@\\s?(.*)$")
private val anotherFile = Regex("^--- (?:a/|/dev/null|\\S+\\t)")

/** A patch, file by file. Its own signs (---, +++, @@) are taken as what they mean and never shown. */
internal fun changesOf(patch: String): List<PatchedFile> {
    class Part(val where: String, val lines: MutableList<PatchLine> = mutableListOf())
    class File(val name: String, var more: Int = 0, var less: Int = 0, val parts: MutableList<Part> = mutableListOf())
    val files = mutableListOf<File>()
    var old = ""
    for (line in patch.lines()) {
        val file = files.lastOrNull()
        val part = file?.parts?.lastOrNull()
        val place = hunk.find(line)
        when {
            patchNoise.containsMatchIn(line) -> Unit
            line.startsWith("--- ") && (part == null || part.lines.isEmpty() || anotherFile.containsMatchIn(line)) -> old = line.drop(4)
            line.startsWith("+++ ") && (part == null || old.isNotEmpty()) -> {
                val path = if ("/dev/null" in line) old else line.drop(4)
                files += File(path.substringBefore('\t').substringAfterLast('/'))
                old = ""
            }
            place != null -> file?.parts?.add(Part(place.groupValues[1]))
            part != null -> {
                val sign = line.firstOrNull()?.takeIf { it == '+' || it == '-' } ?: ' '
                if (sign == '+') file.more++
                if (sign == '-') file.less++
                part.lines += PatchLine(sign, line.drop(1))
            }
        }
    }
    return files.map { file ->
        PatchedFile(file.name, file.more, file.less, file.parts.map { part ->
            val lines = part.lines.dropLastWhile { it.sign == ' ' && it.text.isBlank() }
            // What all lines are set in by says nothing here and costs width.
            val inset = lines.filter { it.text.isNotBlank() }.minOfOrNull { line -> line.text.indexOfFirst { !it.isWhitespace() } } ?: 0
            PatchPart(part.where, lines.map { it.copy(text = it.text.drop(inset)) })
        }.filter { it.lines.isNotEmpty() })
    }.filter { it.parts.isNotEmpty() }
}

/** Rows under a [head], or named values where there is none. [left] is how many more there are. */
@Immutable internal data class Table(val head: List<String>, val rows: List<List<String>>, val left: Int)

/** More rows than this nobody reads on a phone. */
private const val MostRows = 60

private fun cellsOf(line: String, mark: Char): List<String> {
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var isQuoted = false
    var at = 0
    while (at < line.length) {
        val sign = line[at]
        when {
            sign == '"' && isQuoted && line.getOrNull(at + 1) == '"' -> {
                cell.append('"')
                at++
            }
            sign == '"' -> isQuoted = !isQuoted
            sign == mark && !isQuoted -> {
                cells += cell.trim().toString()
                cell.clear()
            }
            else -> cell.append(sign)
        }
        at++
    }
    return cells + cell.trim().toString()
}

private fun wordOf(value: JsonElement?): String = when (value) {
    null, JsonNull, is JsonObject -> ""
    is JsonArray -> value.joinToString("、", transform = ::wordOf)
    is JsonPrimitive -> if (value.isString) value.content else when (value.content) {
        "true" -> "是"
        "false" -> "不是"
        else -> value.content
    }
}

/** A comma list, or data that is a list of alike things or a handful of named values. Null: it is neither. */
internal fun tableOf(name: String, text: String): Table? {
    fun cut(head: List<String>, rows: List<List<String>>) = if (rows.isEmpty()) null else Table(head, rows.take(MostRows), (rows.size - MostRows).coerceAtLeast(0))
    val end = name.substringAfterLast('.').lowercase()
    if (end == "csv" || end == "tsv") {
        val lines = text.lines().filter { it.isNotBlank() }
        val head = lines.firstOrNull() ?: return null
        val mark = if (end == "tsv" || ',' !in head && '\t' in head) '\t' else ','
        return cut(cellsOf(head, mark), lines.drop(1).map { cellsOf(it, mark) })
    }
    if (end != "json" && end != "jsonl") return null
    return runCatching {
        val data = if (end == "jsonl") JsonArray(text.lines().filter { it.isNotBlank() }.map(Json::parseToJsonElement)) else Json.parseToJsonElement(text)
        when {
            data is JsonArray && data.isNotEmpty() && data.all { it is JsonObject } -> {
                val rows = data.map { it as JsonObject }
                val head = rows.flatMap { it.keys }.distinct().take(8)
                cut(head, rows.map { row -> head.map { wordOf(row[it]) } })
            }
            data is JsonObject && data.values.none { it is JsonObject } -> cut(emptyList(), data.map { (key, value) -> listOf(key, wordOf(value)) })
            else -> null
        }
    }.getOrNull()
}
