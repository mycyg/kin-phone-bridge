package dev.kinbridge.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import dev.kinbridge.ui.art.HoldMs

/**
 * One line of a menu.
 *
 * @property detail a few quiet words at its end: what is chosen now, a count.
 * @property isDanger takes something away. Such a line stands last, in warm red words.
 * @property isChosen the present choice: a point of light at its end.
 * @property opensGroup a hairline above it.
 * @property keepsOpen the menu stays, as for a setting one tries out.
 * @property within a second level. A line that has one opens it and does nothing else.
 */
@Immutable
data class MenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val detail: String? = null,
    val isDanger: Boolean = false,
    val isEnabled: Boolean = true,
    val isChosen: Boolean = false,
    val opensGroup: Boolean = false,
    val keepsOpen: Boolean = false,
    val within: List<MenuItem> = emptyList(),
    val act: () -> Unit = {},
)

/** What is asked for in a menu that has grown too long to read: [hint] stands in the empty search field. */
@Immutable
data class Menu(val title: String?, val hint: String? = null, val items: () -> List<MenuItem>)

/** The one menu of the app. Whoever has something to choose from opens it here; it comes from below. */
@Stable
class MenuState {
    var menu: Menu? by mutableStateOf(null)
        private set

    fun open(title: String?, items: List<MenuItem>, hint: String? = null) = open(title, hint) { items }

    /** With [items] as a function the lines keep up with what changes while the menu is open. */
    fun open(title: String?, hint: String? = null, items: () -> List<MenuItem>) {
        if (items().isNotEmpty()) menu = Menu(title, hint, items)
    }

    fun close() {
        menu = null
    }
}

val LocalMenus: ProvidableCompositionLocal<MenuState> = staticCompositionLocalOf { MenuState() }

@Composable
fun rememberMenuState(): MenuState = remember { MenuState() }

/**
 * A long press on this thing opens its menu, with a small knock. Touches and scrolling stay as they
 * are. Say [about] what it is, for those who listen.
 */
fun Modifier.holdsMenu(about: String, items: () -> List<MenuItem>): Modifier = composed {
    val menus = LocalMenus.current
    val haptics = rememberLivingGlassHaptics()
    val lines by rememberUpdatedState(items)
    fun open() = menus.open(about, items = lines)
    pointerInput(menus) {
        awaitHold(HoldMs) {
            haptics.heavyClick()
            open()
        }
    }.semantics { onLongClick("打开菜单") { open(); true } }
}
