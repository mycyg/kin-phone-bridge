package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.Job
import kotlinx.serialization.json.JsonObject

/** 设置, as far as it is about her and the computer at home; what only the phone knows stays with the view model. */
class HouseActions internal constructor(private val desk: Desk) {
    private fun house(state: KinUiState, change: (HouseState) -> HouseState) = state.copy(house = change(state.house))
    private fun save(about: String, ask: Ask, again: Ask, show: (HouseState) -> HouseState) =
        desk.act(Deed(about, ask, listOf(again), Words.Doing.SAVE) { house(it, show) })

    /** [Pace.OWN] is only ever set by hand, on the computer. */
    fun setPace(pace: Pace): Job? {
        if (pace == Pace.OWN) return null
        val rhythm = desk.state.house.rhythms[pace] ?: return null.also { desk.outdated(); desk.read(HouseRequests.rhythm) }
        return save("rhythm", HouseRequests.pace(pace, rhythm), HouseRequests.rhythm) { it.copy(pace = pace) }
    }
    fun setFeature(feature: Feature, on: Boolean) = save("features/$feature", HouseRequests.feature(feature, on), HouseRequests.settings) {
        it.copy(features = (it.features + (feature to on)).toImmutableMap())
    }
    /** How she is asked to be. [onDone] runs once it is kept. */
    fun setCharacter(text: String, onDone: () -> Unit = {}) = desk.act(Deed("character", HouseRequests.character(text), doing = Words.Doing.SAVE, said = Words.saved, done = { onDone() }) { state ->
        house(state) { it.copy(character = Verbatim(text)) }
    })
    /** Whether she answers everything, or as she likes. */
    fun setAnswers(way: AnswerWay) = save("talk", HouseRequests.talk(way, null), HouseRequests.talk) { it.copy(answers = way) }
    fun setTires(tires: Boolean) = save("talk", HouseRequests.talk(null, tires), HouseRequests.talk) { it.copy(tires = tires) }
    /** Null: she falls silent. */
    fun setVoice(tone: VoiceTone?) = desk.act(Deed("voice", HouseRequests.voice(tone), doing = Words.Doing.SAVE, learn = told("channels")) { state ->
        house(state) { it.copy(voice = Voice(speaks = tone != null, listens = it.voice?.listens == true, tone = tone, hasDeepSeekKey = it.voice?.hasDeepSeekKey == true)) }
    })
    /** How Kin looks on the computer; the phone keeps its own place and light, unless one changes both. */
    fun setLook(change: LookChange) = desk.act(Deed("look", HouseRequests.look(change), doing = Words.Doing.SAVE, said = Words.saved))

    fun readHouse() = listOf(HouseRequests.health, HouseRequests.rhythm, HouseRequests.settings, HouseRequests.talk, HouseRequests.channels).forEach { desk.read(it) }
    /** 看看她好不好. Takes a while: [Slow.CHECK_HEALTH]. */
    fun checkHealth() = desk.act(Deed(Slow.CHECK_HEALTH, HouseRequests.check, learn = told("health"), says = { Words.healthSays(desk.state.house.health ?: return@Deed null, desk.now, desk.zone) }))
    /** 歇到…; null until somebody wakes her. */
    fun rest(until: Long?) = desk.act(Deed("rest", HouseRequests.rest(until), learn = told("health")) { state ->
        house(state) { it.copy(health = (it.health ?: Health()).copy(asleep = Asleep(desk.now, until))) }.let { it.copy(settings = it.settings.copy(frozen = true)) }
    })
    fun wake() = desk.act(Deed("rest", HouseRequests.wake, learn = told("health")) { state ->
        house(state) { it.copy(health = it.health?.copy(asleep = null)) }.let { it.copy(settings = it.settings.copy(frozen = false)) }
    })
    private fun told(route: String): (KinUiState, JsonObject) -> KinUiState = { state, answer -> state.withSection(route, answer, desk.now, zone = desk.zone) }
}
