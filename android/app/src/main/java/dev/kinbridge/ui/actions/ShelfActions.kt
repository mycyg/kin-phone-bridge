package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import java.time.LocalDate

/** A picture that was picked, ready to go: a data URL and what the file was called. */
class PickedPicture(val dataUrl: String, val name: String?)

/** 日历册 › 书页: her outings and makings, the diary, letters, stickers and traits. */
class ShelfActions internal constructor(private val desk: Desk) {
    private fun shelf(state: KinUiState, change: (ShelfState) -> ShelfState) = state.copy(shelf = change(state.shelf))

    /** 叫她回来, or 先别做了. */
    fun stop(kind: OutingKind) = desk.act(Deed("outing/$kind", ShelfRequests.stop(kind), listOf(ShelfRequests.outing)) { state ->
        shelf(state) { it.copy(outNow = it.outNow.filterNot { now -> now.kind == kind }.toImmutableList()) }
    })
    fun explore(change: ExploreChange) = desk.act(Deed("explore", ShelfRequests.explore(change), listOf(ShelfRequests.explore), Words.Doing.SAVE) { state ->
        shelf(state) { shelf ->
            shelf.copy(exploring = shelf.exploring?.let {
                it.copy(resting = change.resting ?: it.resting, directions = change.directions?.toImmutableList() ?: it.directions, pace = change.pace ?: it.pace,
                    gapMinutes = change.gapMinutes ?: it.gapMinutes)
            })
        }
    })

    /** Without a network the answer waits and is sent later. [onDone] runs once it has arrived. */
    fun answerDiary(page: Ref, text: String, onDone: () -> Unit = {}): Job? = text.trim().ifEmpty { null }?.let { said ->
        desk.write("DIARY_REPLY", ShelfRequests.answerDiary(page, said)) {
            onDone()
            desk.read(ShelfRequests.diary)
        }
    }

    /** 写信并封好. Between tomorrow and a year from now. */
    fun seal(text: String, until: LocalDate, onDone: () -> Unit = {}): Job? {
        val said = text.trim().ifEmpty { null } ?: return null
        if (until <= desk.today || until > desk.today.plusDays(365)) return null.also { desk.refuse(Words.letterDays) }
        return desk.act(Deed("letters", ShelfRequests.seal(said, until), listOf(ShelfRequests.letters), Words.Doing.SEND, said = Words.sealed, done = { onDone() }))
    }
    fun open(letter: Ref) = desk.act(Deed("letter/${letter.raw}", ShelfRequests.open(letter), doing = Words.Doing.READ,
        learn = { state, answer -> state.withLetter(letter.raw, answer, desk.zone) }))

    fun addSticker(picture: PickedPicture, meaning: String, tags: List<String> = emptyList(), onDone: () -> Unit = {}) =
        desk.act(Deed("stickers/new", ShelfRequests.addSticker(picture.dataUrl, meaning.trim(), tags.tidy(), picture.name), listOf(ShelfRequests.stickers), Words.Doing.SAVE,
            done = { onDone() }))
    fun changeSticker(one: Sticker, meaning: String, tags: List<String> = one.tags) =
        desk.act(Deed("sticker/${one.ref.raw}", ShelfRequests.changeSticker(one.ref, meaning.trim(), tags.tidy()), listOf(ShelfRequests.stickers), Words.Doing.SAVE) { state ->
            shelf(state) { it.copy(stickers = it.stickers.map { old -> if (old.ref == one.ref) old.copy(name = meaning.trim(), tags = tags.tidy().toImmutableList()) else old }.toImmutableList()) }
        })
    fun removeSticker(one: Sticker) {
        desk.later(Deed("sticker/${one.ref.raw}", ShelfRequests.removeSticker(one.ref), listOf(ShelfRequests.stickers)) { state ->
            shelf(state) { it.copy(stickers = it.stickers.filterNot { old -> old.ref == one.ref }.toImmutableList()) }
        }, Words.deleted)
    }
    private fun List<String>.tidy() = map(String::trim).filter(String::isNotEmpty).distinct()

    /** She is not like that. [rather] is how it should read, [why] what gave it away. */
    fun takeBackTrait(one: Trait, rather: String? = null, why: String? = null) {
        desk.later(Deed("trait/${one.ref.raw}", ShelfRequests.takeBackTrait(one.ref, one.revision, rather?.ifBlank { null }, why?.ifBlank { null }), listOf(ShelfRequests.traits)) { state ->
            shelf(state) { it.copy(traits = it.traits.map { old -> if (old.ref == one.ref) old.copy(retired = true) else old }.toImmutableList()) }
        }, Words.takenAway)
    }
    /** Takes a while: [Slow.TIDY_TRAITS]. */
    fun tidyTraits() = desk.act(Deed(Slow.TIDY_TRAITS, ShelfRequests.tidyTraits, listOf(ShelfRequests.traits), says = Words::traitsTidied))
}
