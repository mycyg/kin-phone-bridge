package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.CrewMember
import dev.kinbridge.ui.Quota
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.HelperSign
import dev.kinbridge.ui.art.KinWordmark
import dev.kinbridge.ui.art.Orb
import dev.kinbridge.ui.art.drawMist
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.lightOf
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.art.rememberSign
import dev.kinbridge.ui.glass.KinSign
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt

/** So many stand in one row beside Kin; more of them take two. */
private const val InARow = 4

private class Lamp(val member: CrewMember, val sign: HelperSign, val light: State<Float>, val mist: Glow)

/**
 * What drifts from the lit balls into the glass of the page. The page paints it behind everything, so
 * that no colour lies on a neighbour and nothing cuts it off.
 */
@Stable
internal class Mists {
    private val lit = mutableStateMapOf<Ref, Triple<Offset, State<Float>, Glow>>()
    private var page by mutableStateOf(Offset.Zero)

    fun at(ref: Ref, light: State<Float>, mist: Glow) = Modifier.onGloballyPositioned { lit[ref] = Triple(it.localToRoot(Offset(it.size.width / 2f, it.size.height / 2f)), light, mist) }

    fun paint() = Modifier.onGloballyPositioned { page = it.positionInRoot() }.drawBehind {
        inDp { _, _ -> lit.values.forEach { (middle, light, mist) -> drawMist(mist, (middle.x - page.x) / density, (middle.y - page.y) / density, light.value) } }
    }
}

/**
 * Who takes part: a row of glass balls with Kin among them. A touch lights one from inside and its
 * colour drifts into the glass around it; another touch puts the light out. As long as nobody is lit,
 * Kin picks.
 */
@Composable
internal fun Beads(
    members: List<CrewMember>, quotas: Map<String, Quota>, lit: Set<Ref>, mists: Mists, onLit: (Set<Ref>) -> Unit, modifier: Modifier = Modifier, isShut: Boolean = false,
) {
    val lamps = members.map { one ->
        val sign = rememberSign(one.helper.ref.raw, one.helper.letter)
        Lamp(one, sign, lightOf(one.helper.ref in lit), remember(sign) { Glow(sign.light) })
    }
    // Kin stands in the middle of the first row.
    // Names in large letters would run into each other in one row.
    val isSpacious = lamps.size > 3 && LocalDensity.current.fontScale > 1.15f
    val rows = remember(lamps.size, isSpacious) {
        val top = if (lamps.size > InARow || isSpacious) lamps.size / 2 else lamps.size
        val first = lamps.indices.take(top)
        listOf(first.take((top + 1) / 2) + null + first.drop((top + 1) / 2), lamps.indices.drop(top)).filter { it.isNotEmpty() }
    }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp)) {
        rows.forEach { row ->
            val size = if (row.size > 4) 62.dp else 70.dp
            Row(Modifier.fillMaxWidth()) {
                row.forEach { index ->
                    if (index == null) Kin(size) else {
                        val lamp = lamps[index]
                        val ref = lamp.member.helper.ref
                        Place(lamp, quotas[ref.raw], ref in lit, isShut, size, mists.at(ref, lamp.light, lamp.mist), { onLit(if (ref in lit) lit - ref else lit + ref) }) { onLit(setOf(ref)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Place(lamp: Lamp, quota: Quota?, isOn: Boolean, isShut: Boolean, size: Dp, mist: Modifier, onPress: () -> Unit, onOnly: () -> Unit) {
    val helper = lamp.member.helper
    val left = quota?.left
    val rest = left?.let { "剩余 ${(it * 100).roundToInt()}%" }
    val colors = glassColors
    Box(
        Modifier.weight(1f).alpha(if (isShut) 0.42f else 1f).semantics(mergeDescendants = true) {
            contentDescription = helper.name
            toggleableState = if (isOn) ToggleableState.On else ToggleableState.Off
            stateDescription = if (isOn) "已激活" else rest ?: "未激活"
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
            Orb(lamp.sign, isOn, lamp.light, Modifier.padding(bottom = 6.dp).then(mist), size, left)
            Name(helper.name)
            // The one line rolls into the other, like a sign that is turned.
            AnimatedContent(isOn, transitionSpec = {
                val way = if (targetState) 1 else -1
                (slideInVertically { it * way } + fadeIn()) togetherWith (slideOutVertically { -it * way } + fadeOut())
            }, label = "state") { on -> Under(if (on) "已激活" else rest.orEmpty(), if (on) mix(colors.ink, lamp.sign.light, 0.62f) else colors.ink3) }
        }
        // The finger's light keeps to its place; what the ball sends out does not.
        Box(
            Modifier.matchParentSize().holdsMenu(helper.name) { listOf(MenuItem("仅激活此帮手", act = onOnly)) }
                .glassClickable(24.dp, !isShut, onPress),
        )
    }
}

@Composable
private fun RowScope.Kin(size: Dp) {
    Column(
        Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Kin，总指挥" }.padding(vertical = 6.dp),
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(bottom = 6.dp)) { KinSign(size = size) }
        KinWordmark(height = 16.dp, ink = glassColors.ink, contentDescription = null)
        Under("总指挥", glassColors.ink3)
    }
}

/** A long name keeps the size of the others and reaches a little over its place. */
@Composable
private fun Name(name: String) = Words(name, Modifier.wrapContentWidth(unbounded = true), style = type.label.copy(fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = (-0.1).sp, textAlign = TextAlign.Center), lines = 1)

@Composable
private fun Under(says: String, colour: Color) =
    Words(says, Modifier.heightIn(min = 16.dp), type.small.copy(fontSize = 11.5.sp, lineHeight = 16.sp).withNumerals(), colour, 1)
