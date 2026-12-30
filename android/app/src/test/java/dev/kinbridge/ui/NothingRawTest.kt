package dev.kinbridge.ui

import dev.kinbridge.ui.Fixtures.read
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Modifier
import java.time.LocalDate

/** The fault this guards against: the host's own data, printed on the screen. */
class NothingRawTest {
    private val raw = mapOf(
        "a brace" to Regex("[{}]"), "JSON in brackets" to Regex("""\[\s*(?:["{\[]|-?\d+\s*[,\]])"""), "an ISO time" to Regex("""\d{4}-\d{2}-\d{2}"""),
        "a code word" to Regex("""\b\w+_\w+\b"""), "an absolute path" to Regex("""(?<![\w/:.])~?/[\w.-]+/"""), "a word for nothing" to Regex("""\b(?:null|undefined|NaN)\b"""),
        "a reference" to Regex("@kin-ref"), "a state of the host" to Regex("""^[a-z]+(?:-[a-z]+)+$"""),
    )

    /** Every text in a model with the way to it. Addresses and what was asked for verbatim are not words, and files and folders have names of their own. */
    private fun texts(model: Any?, way: String = ""): List<Pair<String, String>> = when (model) {
        null, is Number, is Boolean, is Enum<*>, is LocalDate, is Ref, is Verbatim -> emptyList()
        is String -> listOf(way to model)
        is Map<*, *> -> model.values.flatMap { texts(it, "$way{}") }
        is Iterable<*> -> model.flatMap { texts(it, "$way[]") }
        else -> model.javaClass.takeIf { it.name.startsWith("dev.kinbridge.ui.") }?.declaredFields.orEmpty()
            .filter { !Modifier.isStatic(it.modifiers) && !((model is WorkFile || model is Place) && it.name == "name") }
            .flatMap { it.isAccessible = true; texts(it.get(model), "$way.${it.name}") }
    }
    /** Every sentence the words make of a state, the way a screen would ask for it. */
    private fun sentences(state: KinUiState): Map<String, List<String?>> {
        val now = Fixtures.now
        val zone = Fixtures.zone
        val today = Fixtures.today
        return with(Words) { mapOf(
            "mind" to mindLines(state.now, now, zone).map { it.second } + state.now.beats.map { beatSays(it, now, zone) } + nowSays(state.now, state.house.health) + state.now.moodSentence,
            "you" to state.now.you?.let { you -> you.axes.map(::whySays) + ownerLine(you) }.orEmpty(),
            "sky" to state.now.sky?.let { sky -> sky.warnings.map { warningUntil(it, now, zone) } + sayPlace(sky) + sayNextRain(sky.hours, now, zone) }.orEmpty(),
            "stories" to state.days.stories.values.flatMap { story -> (0..23).map { hourSays(story, it.toFloat()) } },
            "days" to state.days.items.flatMap { listOf(it.titleOn(today), itemSays(it, now, zone), itemDiscreet(it, today)) } + state.days.routines.map(::routineSays),
            "cycles" to state.days.cycles.flatMap { listOf(cycleUnder(it, today), cycleSays(it, today), cycleHabit(it), cycleLead(it)) },
            "plans" to state.days.plans.map { planSays(it, now, zone) } + state.days.wishes.map(::wishSays),
            "shelf" to state.shelf.letters.map { letterSays(it, now, zone) } + state.shelf.outNow.map(::outingSays) + state.shelf.exploring?.let { cadenceSays(it, now, zone) },
            "memory" to listOf(state.memory.wechatLink?.let { archiveSays(it, now, zone) }, state.memory.tidyUp?.let(::nightSays)),
            "people" to state.people.people.map(::personName) + state.people.reach.values.map { reachSays(it, now) } + state.people.deliveries.map { deliverySays(it, now, zone) } +
                state.people.impressions.values.flatMap { card -> card.items.map { it.change?.let(::suggestionSays) } } + state.people.rules?.let(::quietSays),
            "tasks" to state.work.tasks.flatMap { task -> listOf(task.line, taskTime(task, now, zone), gateSays(task)) + task.seats.map { helperSays(it, now, zone) } },
            "quotas" to state.work.quotas.values.flatMap { leftLines(it, now, zone) },
            "room" to state.work.room?.let { room -> room.events.flatMap { event -> event.weave?.claims.orEmpty().map(::stanceSays) + event.decision?.let(::verdictSays) } +
                room.change?.let(::changeSays) + room.goal?.let(::goalSays) }.orEmpty(),
            "house" to listOf(state.house.health?.let { healthSays(it, now, zone) }, state.house.health?.let { checkedSays(it, now, zone) }, channelsSay(state.house)),
        ) }
    }

    private fun texts(state: KinUiState) = listOf("now" to state.now, "days" to state.days, "shelf" to state.shelf, "memory" to state.memory,
        "people" to state.people, "work" to state.work, "house" to state.house, "recalled" to state.dialogue.recalled,
        "feed" to state.work.room?.feed(), "papers" to state.shelf.papers(), "coming" to state.days.comingUp(Fixtures.now, Fixtures.zone),
        "ring" to state.days.ring(Fixtures.now, Fixtures.zone), "said" to sentences(state)).flatMap { (name, model) -> texts(model, name) }

    private fun assertReadable(state: KinUiState, from: String) {
        for ((way, text) in texts(state)) for ((what, sign) in raw)
            assertFalse("$from: $way holds $what: $text", sign.containsMatchIn(text))
    }

    @Test fun everyAnswerBecomesWords() {
        val state = Fixtures.everything()
        assertReadable(state, "fixtures")
        assertTrue("the walk reaches the models", texts(state).size > 400)
        assertEquals("and every kind of sentence", emptyList<String>(), sentences(state).filterValues { it.filterNotNull().isEmpty() }.keys.toList())
    }

    @Test fun junkInAnyTextFieldNeverReachesAModel() {
        val junk = listOf("""{"value":0.72,"band":"steady"}""", """[{"id":"a"}]""", "2026-12-30T02:32:37.141Z", "in_progress", "quiet-hours",
            "/Users/kin/work/secret.txt", "null", "running", "推算：2026-12-31（/var/lib/kin/state）", "@kin-ref:" + "a".repeat(32))
        val base = Fixtures.everything()
        for (reading in Fixtures.hot + Fixtures.asked) for ((index, text) in junk.withIndex()) {
            val data = reading.data()
            // The likeliest kinds of junk go into every place by itself; the others into every seventh at once.
            val apart = if (index in alone) data.leaves() else 7
            for (at in 0 until apart) {
                val spoiled = data.withLeaves(JsonPrimitive(text)) { it % apart == at } as JsonObject
                assertReadable(Fixtures.start.read(reading, spoiled), "${reading.file} ${reading.route} with $text at $at of $apart")
            }
            assertReadable(base.read(reading, data.withLeaves(JsonPrimitive(text)) { true } as JsonObject), "${reading.file} all $text")
        }
    }

    private val alone = setOf(0, 2, 3)

    @Test fun theOldCardsHaveNoJsonToPrintEither() {
        val card = Json.parseToJsonElement("""{"id":"a","title":"散步手账","tags":["春","海"],"window":{"start":"09:00"},"parts":[{"a":1}],"none":null,"count":3,
            "artifacts":[{"path":"walk.pdf"}]}""").jsonObject.entry()
        assertEquals(mapOf("id" to "a", "title" to "散步手账", "tags" to "春、海", "count" to "3", "artifacts" to """[{"path":"walk.pdf"}]"""), card.fields.toMap())
    }

    @Test fun aMissingOrOddAnswerLeavesTheModelsStanding() {
        for (reading in Fixtures.hot + Fixtures.asked) for (odd in listOf("{}", "[]", "null", "\"text\"", "3", "broken", """{"items":null}""", """{"error":"Unhandled"}"""))
            assertReadable(Fixtures.everything().read(reading, payload(odd)), "${reading.route} with $odd")
    }

    @Test fun fileNamesAreOnlyTheLastPartOfAPath() {
        val models = generateSequence(listOf<Any?>(Fixtures.everything())) { level -> level.flatMap(::inside).ifEmpty { null } }.flatten().toList()
        val names = models.filterIsInstance<WorkFile>()
        val places = models.filterIsInstance<Place>().map { it.name }
        assertTrue("greenhouse-pi" in places)
        for (place in places) assertTrue(place, place.isNotBlank() && place.none { it in "/{}[]\"" })
        assertTrue(names.isNotEmpty())
        for (file in names) assertTrue(file.name, file.name.isNotBlank() && file.name.none { it in "/{}[]\"" })
        assertEquals("poller.py", workFile("/workspace/greenhouse-pi/poller.py").name)
        assertEquals("night_report.md", workFile("logs/night_report.md").name)
        assertEquals("文件", workFile("""{"path":"x"}""").name)
        assertEquals("报告.pdf" to FileKind.DOCUMENT, workFile("报告.pdf").let { it.name to it.kind })
    }

    private fun inside(model: Any?): List<Any?> = when (model) {
        null, is String, is Number, is Boolean, is Enum<*>, is LocalDate, is WorkFile, is Place -> emptyList()
        is Map<*, *> -> model.values.toList()
        is Iterable<*> -> model.toList()
        else -> if (!model.javaClass.name.startsWith("dev.kinbridge.ui.")) emptyList() else model.javaClass.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }.map { it.isAccessible = true; it.get(model) }
    }

    private fun JsonElement.leaves(): Int = when (this) {
        is JsonObject -> values.sumOf { it.leaves() }
        is JsonArray -> sumOf { it.leaves() }
        else -> 1
    }
    /** The same answer with some of its values replaced, counted in reading order. */
    private fun JsonElement.withLeaves(value: JsonElement, which: (Int) -> Boolean): JsonElement {
        var next = 0
        fun JsonElement.walk(): JsonElement = when (this) {
            is JsonObject -> JsonObject(mapValues { it.value.walk() })
            is JsonArray -> JsonArray(map { it.walk() })
            else -> if (which(next++)) value else this
        }
        return walk()
    }
}
