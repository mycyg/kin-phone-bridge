package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.Feature
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.HouseState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Trait
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.collections.immutable.ImmutableList

/** What belongs to her every day, by the names one would use. A note only where the name alone could mislead. */
private val habits = listOf(
    Triple(Feature.DREAMS, "做梦", null),
    Triple(Feature.DIARY_REPLIES, "日记下面能回信", null),
    Triple(Feature.LETTERS, "写给以后的信", "到了那天才拆得开"),
    Triple(Feature.ANNIVERSARIES, "记着纪念日", null),
    Triple(Feature.WINDOW_NOTES, "聊完写张便签", null),
    Triple(Feature.IMPRESSIONS, "记得每个人的样子", null),
    Triple(Feature.CAREFUL_RECALL, "只想起相关的事", "先挑一遍，再开口"),
)

/**
 * 她是谁: how she was asked to be, in your own words, and what belongs to her days.
 *
 * @param draft what is being written about her and not yet kept, null when nothing is. It outlasts the page.
 */
@Composable
internal fun HerselfPage(
    house: HouseState, traits: ImmutableList<Trait>, isTidying: Boolean, draft: String?, onDraft: (String?) -> Unit,
    link: LinkState, isSetUp: Boolean, vm: KinViewModel, setUp: () -> Unit, back: () -> Unit,
) {
    HousePane(HousePage.HERSELF.label, back) {
        FromHome(house.takeIf { it.character != null || it.features.isNotEmpty() }, link, isSetUp, setUp, vm.house::readHouse, lines = 7) { known ->
            Column {
                Character(known.character?.text.orEmpty(), draft, onDraft, Modifier.foundAs(Find.CHARACTER)) { text -> vm.house.setCharacter(text) { onDraft(null) } }
                if (traits.isNotEmpty()) Traits(traits, isTidying, { vm.shelf.takeBackTrait(it) }, { vm.shelf.tidyTraits() }, Modifier.padding(top = 18.dp))
                if (known.features.isNotEmpty()) Column(Modifier.padding(top = 26.dp).foundAs(Find.HABITS)) {
                    GroupName("平日里", Modifier.padding(bottom = 6.dp))
                    habits.forEach { (feature, name, note) ->
                        val isOn = known.features[feature] ?: return@forEach
                        Hair()
                        SwitchLine(name, isOn, { vm.house.setFeature(feature, it) }, note = note)
                    }
                }
            }
        }
    }
}

/** A sheet of ruled paper with what you wrote about her. It is written on where it lies. */
@Composable
private fun Character(kept: String, draft: String?, onDraft: (String?) -> Unit, modifier: Modifier = Modifier, keep: (String) -> Unit) {
    val colors = glassColors
    val focus = LocalFocusManager.current
    val text = draft ?: kept
    var set by remember { mutableStateOf<TextLayoutResult?>(null) }
    val words = type.voiceM.copy(fontSize = 17.sp, lineHeight = 34.sp, color = colors.ink)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        BasicTextField(
            text, onDraft, Modifier.fillMaxWidth().semantics { contentDescription = "她是谁，用你的话写" }, textStyle = words, cursorBrush = SolidColor(colors.lum),
            onTextLayout = { set = it },
            decorationBox = { field ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp, 22.dp, 22.dp, 6.dp))
                        .drawWithCache {
                            val sheet = Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.11f), colors.spec.copy(alpha = 0.05f)))
                            val spine = 3.dp.toPx()
                            onDrawBehind {
                                drawRect(sheet)
                                drawRect(colors.lum, size = Size(spine, size.height), alpha = 0.36f)
                                val lines = set ?: return@onDrawBehind
                                val top = 18.dp.toPx()
                                for (line in 0 until lines.lineCount) {
                                    val y = top + lines.getLineBottom(line)
                                    drawLine(colors.hair, Offset(24.dp.toPx(), y), Offset(size.width - 24.dp.toPx(), y), 1.dp.toPx())
                                }
                            }
                        }
                        .heightIn(min = 104.dp)
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                ) {
                    if (text.isEmpty()) Words("写写她是什么样的", style = words, color = colors.ink3)
                    field()
                }
            },
        )
        Unfolds(draft != null && draft != kept) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
                LivingGlassButton("不改了", {
                    onDraft(null)
                    focus.clearFocus()
                }, style = GlassButtonStyle.BARE)
                LivingGlassButton("记下", {
                    draft?.let(keep)
                    focus.clearFocus()
                }, style = GlassButtonStyle.SOLID)
            }
        }
    }
}
