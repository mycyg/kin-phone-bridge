package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.Job
import kotlinx.serialization.json.JsonObject

/** 日历册 › 人物: whom she knows, what she knows of them, and when she may speak first. */
class PeopleActions internal constructor(private val desk: Desk) {
    private fun people(state: KinUiState, change: (PeopleState) -> PeopleState) = state.copy(people = change(state.people))

    /** What is null stays as it is. */
    fun setRules(change: RulesChange) = desk.act(Deed("contact", PeopleRequests.rules(change), listOf(PeopleRequests.contact), Words.Doing.SAVE) { state ->
        people(state) { known ->
            known.copy(rules = known.rules?.let {
                it.copy(on = change.on ?: it.on, quietFrom = change.quietFrom ?: it.quietFrom, quietTo = change.quietTo ?: it.quietTo, perDay = change.perDay ?: it.perDay,
                    gapMinutes = change.gapMinutes ?: it.gapMinutes, waitsForReply = change.waitsForReply ?: it.waitsForReply, clock = change.clock ?: it.clock)
            })
        }
    })
    fun deliver(one: Delivery, act: DeliveryAct) = desk.act(Deed("delivery/${one.ref.raw}", PeopleRequests.delivery(one.ref, act), listOf(PeopleRequests.contact)) { state ->
        people(state) { known ->
            val become = when (act) {
                DeliveryAct.RETRY -> DeliveryState.WAITING
                DeliveryAct.CANCEL -> DeliveryState.CALLED_OFF
                DeliveryAct.ARRIVED -> DeliveryState.ARRIVED
                DeliveryAct.NOT_ARRIVED -> DeliveryState.FAILED
                DeliveryAct.DISMISS -> null
            }
            known.copy(deliveries = known.deliveries.mapNotNull { old -> if (old.ref != one.ref) old else become?.let { old.copy(state = it, checkAt = null) } }.toImmutableList())
        }
    })
    /** She had been asked to wait with this person; now she need not any longer. */
    fun clearWait(who: Ref) = desk.act(Deed("wait/${who.raw}", PeopleRequests.clearWait(who), listOf(PeopleRequests.contact)) { state ->
        people(state) { known ->
            val reach = known.reach[who.raw]
            if (reach?.why != ReachReason.ASKED_TO_WAIT) known
            else known.copy(reach = (known.reach + (who.raw to reach.copy(why = null, waitsUntil = null))).toImmutableMap())
        }
    })

    // What she knows of somebody

    fun addImpression(person: Ref, draft: ImpressionDraft, onDone: () -> Unit = {}) = keep(person, draft, null, onDone) { it }
    fun changeImpression(person: Ref, one: Impression, draft: ImpressionDraft, onDone: () -> Unit = {}) = keep(person, draft, one.ref, onDone) { items ->
        items.map { if (it.ref == one.ref) it.copy(group = draft.group, text = draft.text.trim(), on = draft.on ?: it.on, until = draft.until ?: it.until) else it }
    }
    private fun keep(person: Ref, draft: ImpressionDraft, id: Ref?, onDone: () -> Unit, show: (List<Impression>) -> List<Impression>): Job? {
        if (draft.text.isBlank()) return null
        return desk.act(Deed("impressions/${person.raw}", PeopleRequests.impression(person, draft.copy(text = draft.text.trim(), hint = draft.hint?.ifBlank { null }), id),
            doing = Words.Doing.SAVE, learn = card(person), done = { onDone() }) { it.withImpressions(person, show) })
    }
    fun forget(person: Ref, one: Impression) {
        desk.later(Deed("impressions/${person.raw}", PeopleRequests.forget(person, one), learn = card(person)) { state ->
            state.withImpressions(person) { items -> items.filterNot { it.ref == one.ref } }
        }, Words.deleted)
    }
    /** 改成这样, or 先不改: what she would like to change. */
    fun answerSuggestion(person: Ref, one: Impression, accept: Boolean) =
        desk.act(Deed("impressions/${person.raw}", PeopleRequests.suggestion(person, one.ref, accept), learn = card(person)) { state ->
            state.withImpressions(person) { items -> items.mapNotNull { it.answered(one.ref, accept) } }
        })
    private fun Impression.answered(ref: Ref, accept: Boolean): Impression? {
        val told = change.takeIf { this.ref == ref } ?: return this
        return if (!accept) copy(change = null) else if (told.retires) null else copy(change = null, text = told.text ?: text, group = told.group ?: group)
    }
    private fun card(person: Ref): (KinUiState, JsonObject) -> KinUiState =
        { state, answer -> if (answer.obj("person").isEmpty()) state else state.withSection("impressions", answer, desk.now, mapOf("id" to person.raw), desk.zone) }

    // The book of people. The host takes it as a whole, so it is read afresh before anything is changed in it.

    private fun book(ask: (Directory) -> Ask, doing: Words.Doing = Words.Doing.SAVE, onDone: () -> Unit = {}, show: (PeopleState) -> PeopleState): Deed? {
        val known = desk.state.people.directory ?: return null.also { desk.outdated() }
        return Deed("people", ask(known), listOf(PeopleRequests.people, PeopleRequests.contact), doing, done = { onDone() },
            anew = { ask(desk.ask(PeopleRequests.people).let { Directory(it.rows("people"), it.rows("groups")) }) }) { state -> people(state, show) }
    }
    private fun people(change: (List<Person>) -> List<Person>): (PeopleState) -> PeopleState = { it.copy(people = change(it.people).toImmutableList()) }
    private fun groups(change: (List<PeopleGroup>) -> List<PeopleGroup>): (PeopleState) -> PeopleState = { it.copy(groups = change(it.groups).toImmutableList()) }

    fun addPerson(change: PersonChange, onDone: () -> Unit = {}): Job? = book({ PeopleRequests.person(it, null, change) }, onDone = onDone) { it }?.let(desk::act)
    /** What is null stays as it is. */
    fun changePerson(one: Person, change: PersonChange, onDone: () -> Unit = {}): Job? =
        book({ PeopleRequests.person(it, one.ref, change) }, onDone = onDone, show = people { known ->
            known.map { old ->
                if (old.ref != one.ref) old else old.copy(name = change.name ?: old.name, nicknames = change.nicknames?.toImmutableList() ?: old.nicknames,
                    calls = change.calls?.toImmutableList() ?: old.calls, mayReachOut = change.mayReachOut ?: old.mayReachOut)
            }
        })?.let(desk::act)
    /** 她可以先开口, for one person. */
    fun mayReachOut(one: Person, may: Boolean): Job? = changePerson(one, PersonChange(mayReachOut = may))
    fun removePerson(one: Person) = remove(one.ref, people { known -> known.filterNot { it.ref == one.ref } })
    private fun remove(ref: Ref, show: (PeopleState) -> PeopleState) {
        // Either the screen or the worker can send this later. Keep only the intended deletion.
        val removal = PeopleRequests.remove(ref)
        desk.later(Deed("people", removal, listOf(PeopleRequests.people, PeopleRequests.contact)) { state ->
            people(state, show)
        }, Words.deleted)
    }
    /** Somebody who wrote to her becomes somebody she knows. */
    fun welcome(one: Stranger, name: String = one.name.orEmpty(), onDone: () -> Unit = {}): Job? {
        val address = one.appRef?.let { mapOf(it.raw to one.ref.raw) } ?: return null.also { desk.outdated() }
        return if (one.isGroup) addGroup(GroupChange(name, chats = address), onDone) else addPerson(PersonChange(name, accounts = address), onDone)
    }

    fun addGroup(change: GroupChange, onDone: () -> Unit = {}): Job? = book({ PeopleRequests.group(it, null, change) }, onDone = onDone) { it }?.let(desk::act)
    fun changeGroup(one: PeopleGroup, change: GroupChange, onDone: () -> Unit = {}): Job? =
        book({ PeopleRequests.group(it, one.ref, change) }, onDone = onDone, show = groups { known ->
            known.map { if (it.ref == one.ref) it.copy(name = change.name ?: it.name, mayJoinIn = change.mayJoinIn ?: it.mayJoinIn) else it }
        })?.let(desk::act)
    fun mayJoinIn(one: PeopleGroup, may: Boolean): Job? = changeGroup(one, GroupChange(mayJoinIn = may))
    fun removeGroup(one: PeopleGroup) = remove(one.ref, groups { known -> known.filterNot { it.ref == one.ref } })
}

private fun KinUiState.withImpressions(person: Ref, change: (List<Impression>) -> List<Impression>): KinUiState {
    val card = people.impressions[person.raw] ?: return this
    return copy(people = people.copy(impressions = (people.impressions + (person.raw to card.copy(items = change(card.items).toImmutableList()))).toImmutableMap()))
}
