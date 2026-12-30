package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.actions.Slow
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word

internal const val WriteKey = "key/write"
internal const val WaysKey = "key/ways"
internal const val AddKey = "key/add"

/** What one looks at and how much of it there is, and at the edge the [keys] of the shelf. */
@Composable
internal fun ShelfHead(kind: PageKind?, count: Int, choices: () -> List<MenuItem>, modifier: Modifier = Modifier, keys: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { KindName(kind?.word ?: "全部", count, choices) }
        keys()
    }
}

/** Touched it says what else there is. */
@Composable
private fun KindName(name: String, count: Int, choices: () -> List<MenuItem>) {
    val menus = LocalMenus.current
    Row(
        Modifier.glassClickable(16.dp) { menus.open("看哪一种", items = choices) }.semantics { contentDescription = "$name，$count 件，换一种看" }
            .heightIn(min = 48.dp).padding(horizontal = 6.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Words(name, style = type.title2.copy(fontSize = 24.sp, lineHeight = 32.sp), lines = 1)
        if (count > 0) Words(count.toString(), Modifier.padding(top = 3.dp), type.title3.withNumerals().copy(fontSize = 17.sp), glassColors.ink2, 1)
        GlassIcon(GlassIcons.ChevronDown, glassColors.ink2, 15.dp)
    }
}

internal fun KinUiState.kindsToChoose(chosen: PageKind?, now: Long, choose: (PageKind?) -> Unit): List<MenuItem> =
    (listOf<PageKind?>(null) + PageKind.entries).map { kind ->
        val count = leaves(kind, now).size
        MenuItem(kind?.word ?: "全部", signOf(kind), count.takeIf { it > 0 }?.toString(), isChosen = kind == chosen) { if (kind != chosen) choose(kind) }
    }

/** The one quiet key that belongs to the kind one is looking at. */
@Composable
internal fun KindKey(kind: PageKind?, state: KinUiState, places: Places, onWays: () -> Unit, onAdd: () -> Unit, vm: KinViewModel) = when (kind) {
    PageKind.OUTING -> if (state.shelf.exploring == null) Unit else QuietKey(GlassIcons.Settings, "怎么逛", onWays, Modifier.unfolds(places.of(WaysKey)))
    PageKind.STICKER -> QuietKey(GlassIcons.Plus, "添一张", onAdd, Modifier.unfolds(places.of(AddKey)))
    PageKind.TRAIT -> QuietKey(GlassIcons.Refresh, "理一理", { vm.shelf.tidyTraits() }, isEnabled = Slow.TIDY_TRAITS !in state.busy)
    else -> Unit
}

/** Where the words are set large there is only room for its sign. */
@Composable
private fun QuietKey(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, isEnabled: Boolean = true) =
    if (LocalDensity.current.fontScale > 1.15f) RoundKey(icon, label, onClick, modifier, isEnabled)
    else LivingGlassButton(label, onClick, modifier, GlassButtonStyle.BARE, icon, isEnabled)
