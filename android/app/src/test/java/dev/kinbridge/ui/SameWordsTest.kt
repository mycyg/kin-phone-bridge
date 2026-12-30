package dev.kinbridge.ui

import dev.kinbridge.network.RelayException
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.Fixtures.today
import dev.kinbridge.ui.Fixtures.zone
import dev.kinbridge.ui.scene.MoonPhaseSlug
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * The phone and the web speak with one voice. web-sentences.json holds data as the host sends it, and what the web's lg/words
 * makes of it; the phone reads the same data through its own readers and has to come to the same sentences.
 * same-words/refresh.mjs lets the web say them again after its words have changed.
 */
class SameWordsTest {
    private class Told(val given: JsonObject, val says: JsonObject)
    private val told = hostJson.parseToJsonElement(javaClass.getResource("/web-sentences.json")!!.readText()).jsonArray
        .map { Told(it.jsonObject.getValue("given").jsonObject, it.jsonObject.getValue("says").jsonObject) }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.ms(key: String) = millis(text(key), zone)!!
    private fun JsonObject.date(key: String) = LocalDate.parse(text(key))
    private fun JsonObject.list(key: String) = getValue(key).jsonArray
    private fun JsonObject.texts(key: String) = list(key).map { it.jsonPrimitive.content }
    private fun wrap(key: String, value: JsonElement) = buildJsonObject { put(key, value) }
    private fun listOfOne(key: String, value: JsonElement) = wrap(key, JsonArray(listOf(value)))
    private fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun read(route: String, data: JsonObject, query: Map<String, String> = emptyMap()) = KinUiState().withSection(route, data, now, query, zone)

    private fun JsonObject.cycle() = read("calendar", listOfOne("cycles", obj("cycle"))).days.cycles.single()
    private fun JsonObject.item() = read("calendar", buildJsonObject { put("items", JsonArray(listOf(obj("item")))); put("cycles", list("cycles")) }).days.items.single()
    private fun JsonObject.task() = read("work", listOfOne("work", obj("work"))).work.tasks.single()
    private fun JsonObject.ask() = task().approvals.first()
    private fun JsonObject.quota() = (get("quota") as? JsonObject)?.let { listOfOne("quotas", buildJsonObject { put("specialistId", "gemini") } + it).parseQuotas(zone)["gemini"] }
    private operator fun JsonObject.plus(other: JsonObject) = JsonObject(toMap() + other.toMap())
    private fun JsonObject.home() = read("home", obj("home")).now
    private fun JsonObject.health() = (get("health") as? JsonObject)?.parseHealth(zone)
    private fun JsonObject.event() = read("work/room", listOfOne("events", buildJsonObject { put("seq", 1) } + this), mapOf("id" to "w")).work.room!!.events.firstOrNull()
    private fun calls(list: JsonArray) = list.map { it.jsonObject.text("name")!! to it.jsonObject.getValue("arguments").jsonObject }

    private val phone: Map<String, (JsonObject) -> String?> = mapOf(
        "sayWhen" to { Words.sayWhen(it.ms("at"), now, zone = zone) }, "sayAgo" to { Words.sayAgo(it.ms("at"), now, zone = zone) }, "sayIn" to { Words.sayIn(it.ms("at"), now, zone = zone) },
        "saySpan" to { Words.saySpan(it.num("ms")!!.toLong()) }, "sayShift" to { Words.sayShift(it.num("ms")!!.toLong()) }, "countdown" to { Words.countdown(it.num("ms")!!.toLong()).run { "$n|$unit" } },
        "sayDay" to { Words.sayDay(it.date("day"), today) }, "sayPage" to { Words.sayPage(it.date("day"), today) }, "sayDate" to { Words.sayDate(it.date("day")) }, "sayWeekday" to { Words.sayWeekday(it.date("day")) },
        "sayWhenDay" to { Words.sayWhen(it.ms("day"), now, wholeDay = true, zone) }, "sayAgoDay" to { Words.sayAgo(it.ms("day"), now, wholeDay = true, zone) }, "sayInDay" to { Words.sayIn(it.ms("day"), now, wholeDay = true, zone) },
        "sayHour" to { Words.sayHour(it.num("hour")!!.toFloat()) }, "sayClock" to { Words.sayTime(it.text("clock")) },
        "sayRange" to { Words.sayRange(it.ms("from"), it.ms("until"), now, zone = zone) }, "sayRangeDays" to { Words.sayRange(it.ms("from"), it.ms("until"), now, wholeDay = true, zone) },

        "human" to { Words.human(it.text("text"), now, zone) }, "plainly" to { Words.plainly(it.text("text"), now, zone) }, "asWritten" to { Words.asWritten(it.text("text"), now, zone) },
        "progressSays" to { Words.progressSays(it.text("text")) }, "taskGist" to { Words.taskGist(it.text("text")) }, "codes" to { Words.codes.sorted().joinToString(" ") },
        "sayError" to { given -> Words.sayError(RelayException.HttpError(given.int("status")!!, wrap("error", given.getValue("error")).toString()), Words.Doing.valueOf(given.text("doing")!!.uppercase())) },
        "testSays" to { given -> given.obj("result").let { Words.testSays(it.flag("ok"), it.num("ms")?.toLong(), it.str("error")) } },

        "helperName" to { Words.helperName(it.text("id")) }, "helperLetter" to { Words.helperLetter(it.text("id")) }, "inARow" to { Words.inARow(it.texts("names")) }, "howMany" to { Words.howMany(it.int("n")!!, "件事") },
        "beside" to { Words.beside(*it.texts("pieces").toTypedArray()) }, "fileWord" to { Words.fileKind(it.text("name")).word }, "thisFile" to { Words.thisFile(it.text("name")) },

        "moodLine" to { read("home", wrap("state", it)).now.moodSentence },
        "strongest" to { given -> read("home", wrap("state", given)).now.strongest().joinToString("，") { "${it.name} ${it.value}/${it.usual ?: ""}" } },
        "dimWord" to { Words.dimWord(it.text("key")) },
        "beatSays" to { given -> Words.beatSays(read("home", wrap("heartbeat", wrap(given.text("lane")!!, given.getValue("beat")))).now.beats.single(), now, zone) },
        "mindLines" to { given -> Words.mindLines(given.home(), now, zone).joinToString("；") { (what, at) -> "$what $at" } },
        "nowSays" to { Words.nowSays(it.home(), it.health()) }, "healthSays" to { Words.healthSays(it.health()!!, now, zone) }, "checkedSays" to { Words.checkedSays(it.parseHealth(zone), now, zone) },
        "heartSays" to { given -> Words.heartSays(read("home", wrap("state", given.obj("state"))).now) }, "folderSays" to { Words.folderSays(it.text("folder")) },
        "channelsSay" to { Words.channelsSay(JsonObject(it.obj("channels").filterValues { app -> app !is JsonNull }).parseChannels(HouseState())) },
        "paceWord" to { Words.paceWord(it.num("ms")!!.toLong()) }, "modelWord" to { Words.modelWord(it.text("id")) },
        "ownerLine" to { Words.ownerLine(it.obj("state").parseReading(zone)!!) },
        "ownerBasis" to { Words.ownerBasis((wrap("status", JsonPrimitive("ready")) + it.obj("owner")).parseReading(zone)!!, now, zone) },
        "ownerAxes" to { given -> given.obj("state").parseReading(zone)!!.axes.joinToString("；") { "${it.axis.word} ${it.value ?: ""} ${it.band?.word.orEmpty()} ${Words.whySays(it).orEmpty()}" } },

        "saySky" to { given -> wrap("now", given.obj("sky")).parseSky(zone).let { Words.saySky(it.weatherName, it.temp) } }, "sayPlace" to { Words.sayPlace(it.obj("ambient").parseSky(zone)) },
        "sayDaylight" to { given ->
            val light = given.num("light")!!
            // Whether the sun stays up or down is known from the sky, not from the minutes.
            if (light == 1440.0) "太阳整天都不落" else if (light == 0.0) "太阳整天都不出来" else Words.sayDaylight(light, given.num("before"))
        },
        "sayDaylightThan" to { Words.sayDaylight(it.num("light")!!, it.num("before"), "前一天") },
        "sayMoon" to { given -> Words.sayMoon(MoonPhaseSlug.entries.first { it.slug == given.text("slug") }, given.text("rise"), given.text("set"), given.flag("visible")) },
        "sayWarning" to { listOfOne("warnings", it.obj("warning")).parseSky(zone).warnings.single().text },
        "warningUntil" to { Words.warningUntil(listOfOne("warnings", it.obj("warning")).parseSky(zone).warnings.single(), now, zone) },
        "sayHeld" to { given -> given.obj("held").let { Words.sayHeld(it.str("place"), it.num("hour")?.toFloat(), it.str("weather")) } },
        "rainAndWind" to { given -> Words.rainAndWind(listOfOne("hourly24", buildJsonObject { put("fxTime", "2026-12-30T12:00:00+08:00") } + given.obj("hour")).parseSky(zone).hours.single()) },
        "sayNextRain" to { Words.sayNextRain(wrap("hourly24", it.list("hours")).parseSky(zone).hours, now, zone) },
        "hourSays" to { Words.hourSays(it.obj("story").parseStory(today, zone), it.num("hour")!!.toFloat(), it.num("nowHour")!!.toFloat()) },

        "cycleName" to { it.cycle().name },
        "cycleRing" to { given -> given.cycle().run {
            val days = expected?.takeIf { day(today) != null }?.let { "${it.first}-${it.last}" }.orEmpty()
            "${day(today) ?: ""}|${hereDay(today) != null}|${daysLate(today) != null}|${isNear(today)}|$length|$stays|$days"
        } },
        "cycleUnder" to { Words.cycleUnder(it.cycle(), today) }, "cycleSays" to { Words.cycleSays(it.cycle(), today) }, "cycleAct" to { Words.cycleAct(it.cycle()) },
        "cycleGuess" to { Words.cycleGuess(it.cycle(), it.date("day"), today) }, "cycleHabit" to { Words.cycleHabit(it.cycle()) }, "cycleLead" to { Words.cycleLead(it.cycle()) },
        "cycleTurns" to { given -> given.cycle().rounds.take(6).joinToString("；") { round -> Words.cycleTurn(round).let { (day, long) -> "$day $long" } } },
        "cycleNews" to { given -> given.cycle().let { Words.cycleNews(CycleNote(it.name, it.isPeriod, it.next), given.date("from")) } },

        "itemName" to { given -> given.item().let { it.titleOn(dayOf(it.start!!)) } }, "itemNameToday" to { it.item().titleOn(today) }, "itemSays" to { Words.itemSays(it.item(), now, zone) },
        "itemDiscreet" to { given -> given.item().let { Words.itemDiscreet(it, dayOf(it.start!!)) } },
        "ruleSays" to { Words.ruleSays(it.text("rule")) }, "routineSays" to { Words.routineSays(read("calendar", listOfOne("routines", it.obj("routine"))).days.routines.single()) },
        "letterSays" to { given -> Words.letterSays(listOfOne("letters", buildJsonObject { put("id", "l") } + given.obj("letter")).parseLetters(emptyList(), zone).single(), now, zone) },
        "wishName" to { it.wish().title }, "wishSays" to { Words.wishSays(it.wish()) }, "planSays" to { Words.planSays(listOfOne("plans", it.obj("plan")).parsePlans(zone).single(), now, zone) },
        "outingSays" to { given -> given.obj("outing").parseOutings(ShelfState(), zone).outNow.firstOrNull()?.let(Words::outingSays) },
        "cadenceSays" to { given -> Words.cadenceSays((wrap("controls", wrap("paused", JsonPrimitive(false))) + given).parseOutings(ShelfState(), zone).exploring!!, now, zone) },
        "archiveSays" to { Words.archiveSays(it.obj("status").parseWeChatLink(zone), now, zone) }, "nightSays" to { Words.nightSays(it.obj("plan").parseTidyUp(zone)!!) },

        "reachSays" to { Words.reachSays(it.obj("contact").parseContact(PeopleState(), now, zone).reach.getValue("p"), now) },
        "quietSays" to { Words.quietSays(wrap("rules", wrap("enabled", JsonPrimitive(true)).plus(it.obj("rules"))).parseContact(PeopleState(), now, zone).rules!!) },
        "deliverySays" to { Words.deliverySays(listOfOne("deliveries", it.obj("delivery")).parseContact(PeopleState(), now, zone).deliveries.single(), now, zone) },
        "suggestionSays" to { given ->
            val item = buildJsonObject { put("id", "i"); put("text", "甲"); put("pendingSuggestion", given.getValue("suggestion")) }
            Words.suggestionSays(listOfOne("items", item).parseImpressions(zone).single().change!!)
        },

        "taskName" to { it.task().title }, "taskSays" to { it.task().line }, "taskGroup" to { it.task().group.name }, "taskTone" to { it.task().tone.name }, "taskGistOf" to { it.task().gist },
        "taskTime" to { Words.taskTime(it.task(), now, zone) }, "measureOf" to { given -> given.task().measure?.let(Words::percent) }, "gateSays" to { Words.gateSays(it.task()) },
        "askWhat" to { it.ask().text }, "askThen" to { it.ask().consequence }, "askCommand" to { it.ask().command?.text }, "askLetter" to { it.ask().by?.letter },
        "askOpen" to { given -> given.ask().let { if (it.command != null && !it.isTold) "open" else null } }, "askForTask" to { given -> if (given.ask().mayAllowForTask) "yes" else null },
        "leftWord" to { Words.leftWord(it.quota(), now, zone) }, "leftLines" to { Words.leftLines(it.quota()!!, now, zone).joinToString("；") },
        "helperSays" to { given -> Words.helperSays(Seat(helper("gemini")!!, tier = given.tier(), quota = given.quota()), now, zone) },
        "helperSaysKin" to { Words.helperSays(Seat(kinHelper, leads = true), now, zone) }, "tierWord" to { it.tier()!!.word },
        "stanceSays" to { given -> Words.stanceSays(wrap("weave", listOfOne("claims", wrap("summary", JsonPrimitive("甲")) + given.obj("claim"))).event()!!.weave!!.claims.single()) },
        "verdictSays" to { given -> given.event()?.decision?.let(Words::verdictSays) }, "pointSays" to { Words.pointSays(it.text("label")) }, "changeSays" to { Words.changeSays(wrap("diff", it.obj("change")).parseChange()!!) },
        "goalSays" to { Words.goalSays(it.parseGoal()!!) }, "allowSays" to { given -> given.obj("rule").let { Words.allowSays(it.str("summary"), it.str("toolName", "tool")) } }, "folderWord" to { Words.folderWord(it.text("path")) },

        "toolWord" to { Words.toolWord(it.text("name"), it.obj("args")) }, "toolsSay" to { Words.toolsSay(calls(it.list("calls"))) }, "toolDoes" to { Words.toolDoes(it.text("tool")) },
    )
    private fun JsonObject.wish() = listOfOne("wishes", buildJsonObject { put("id", "w") } + obj("wish")).parseWishes("wishes").single()
    private fun JsonObject.tier() = when (text("mode")) { "human-approve" -> Tier.ASK_YOU; "kin-approve" -> Tier.ASK_KIN; "auto" -> Tier.FREE_HERE; "yolo" -> Tier.FREE; else -> null }

    @Test fun thePhoneSaysWhatTheWebSays() {
        val apart = mutableListOf<String>()
        var count = 0
        for (one in told) for ((what, web) in one.says) {
            val mine = runCatching { phone.getValue(what)(one.given)?.ifEmpty { null } }.getOrElse { "!! $it" }
            val theirs = web.jsonPrimitive.contentOrNull
            count++
            if (mine != theirs) apart += "$what ${one.given.toString().take(260)}\n    web:   $theirs\n    phone: $mine"
        }
        assertTrue("the table is there", count > 1500)
        assertEquals("${apart.size} of $count sentences differ:\n${apart.joinToString("\n")}", 0, apart.size)
    }

    @Test fun everyFunctionInTheTableIsAskedFor() = assertEquals(emptySet<String>(), phone.keys - told.flatMap { it.says.keys }.toSet())
}
