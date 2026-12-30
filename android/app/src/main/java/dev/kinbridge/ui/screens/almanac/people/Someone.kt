package dev.kinbridge.ui.screens.almanac.people

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Account
import dev.kinbridge.ui.PeopleGroup
import dev.kinbridge.ui.PeopleState
import dev.kinbridge.ui.Person
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.PersonFace
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.screens.glassColors

/** Somebody she knows, or several of them together. */
@Immutable
internal sealed interface Someone {
    val ref: Ref
    val name: String
    val accounts: List<Account>
    val isNamed: Boolean
    val isYou: Boolean get() = false
    val isGroup: Boolean get() = this is Several

    data class One(val person: Person) : Someone {
        override val ref get() = person.ref
        override val name get() = person.name
        override val accounts get() = person.accounts
        override val isNamed get() = person.isNamed
        override val isYou get() = person.isYou
    }

    data class Several(val group: PeopleGroup) : Someone {
        override val ref get() = group.ref
        override val name get() = group.name
        override val accounts get() = group.accounts
        override val isNamed get() = group.isNamed
    }
}

/** As they stand in a sentence: 你, or the name. */
internal val Someone.who: String get() = if (isYou) Words.you else name
/** As they stand in the list. */
internal val Someone.title: String get() = if (isNamed) who else if (isGroup) Words.namelessGroup else Words.nameless

/** 微信 和 飞书: where one finds them. */
internal val Someone.places: String get() = Words.inARow(accounts.map { it.app })

/** The apps in which one can be reached, by the key the host has for them. */
internal val Apps = listOf("wechat" to "微信", "feishu" to "飞书")

internal fun PeopleState.someone(ref: Ref): Someone? =
    people.find { it.ref == ref }?.let { Someone.One(it) } ?: groups.find { it.ref == ref }?.let { Someone.Several(it) }

/** Quiet colours, one for each and always the same one. */
private val tints = listOf(0xFF7FB3A4, 0xFFD9A066, 0xFF8A9BF5, 0xFF7FCFA3, 0xFFC78FB8, 0xFF8FA4C8, 0xFFA8A08E, 0xFFD98F7F).map(::Color)

private fun tintOf(id: String): Color {
    var sum = 7
    id.codePoints().forEach { sum = (sum * 31 + it) % 9973 }
    return tints[sum % tints.size]
}

/** A bead with the first letter of a name, empty without one; yours has the light of the place. */
@Composable
internal fun Bead(one: Someone, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val colors = glassColors
    PersonFace(if (one.isYou) Words.you else if (one.isNamed) letterOf(one.name) else "", if (one.isYou) mix(colors.depth, colors.lum, 0.6f) else tintOf(one.ref.raw), modifier, size, one.isGroup)
}

private fun letterOf(name: String): String = name.trim().takeIf { it.isNotEmpty() }?.let { String(Character.toChars(it.codePointAt(0))).uppercase() } ?: "?"
