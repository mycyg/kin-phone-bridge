package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Sticker
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.glass.unfolds
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word
import kotlinx.collections.immutable.ImmutableList
import java.time.Instant
import java.time.ZoneId

/** The shelf has shelves: a paper is so many of them high, with the gap between two included. */
private fun shelves(n: Int): Dp = (74 * n + ShelfGap.value * (n - 1)).dp
internal val ShelfGap = 14.dp

/** One thing on the shelf, on its own paper. Touched it opens; held it says what else can be done. */
@Composable
internal fun PaperLeaf(leaf: Leaf, now: Long, unfold: Unfold, menu: () -> List<MenuItem>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val touch = Modifier.unfolds(unfold).holdsMenu(leaf.title(now), menu)
    val small = leaf.whenSays(now)
    when (leaf) {
        is Leaf.Made -> MadeFace(leaf, small, modifier.then(touch), onOpen)
        is Leaf.Wandered -> PaintedFace(small, leaf.outing.title, leaf.outing.text, modifier.then(touch), onOpen) {
            WanderScene(leaf.outing.ref.raw, rememberNight(leaf.at?.let(::eveningOf)), it)
        }
        is Leaf.Found -> SaidFace(leaf.text, small, modifier.then(touch), onOpen)
        is Leaf.Wished -> StripFace(leaf.wish.title, small, modifier, touch, onOpen)
        is Leaf.StickerSheet -> StickersFace(leaf.stickers, modifier.then(touch), onOpen)
        is Leaf.OneSticker -> StickerFace(leaf.sticker, modifier.then(touch), onOpen)
        is Leaf.FromDiary -> DiaryFace(small, leaf.title(now), leaf.page.text, modifier.then(touch), onOpen)
        is Leaf.Posted -> LetterFace(small, leaf.title(now), leaf.letter.isDiary, isOpen = !leaf.isSealed, modifier.then(touch), onOpen)
        is Leaf.Dreamt -> DreamFace(leaf.dream.ref.raw, leaf.dream.text, leaf.at, small, leaf.title(now), modifier.then(touch), onOpen)
        is Leaf.Noted -> SaidFace(leaf.note.text, small, modifier.then(touch), onOpen)
        is Leaf.Herself -> SentenceFace(leaf.latest.text, small, modifier.then(touch), onOpen)
        is Leaf.OfHer -> SentenceFace(leaf.trait.text, small, modifier.then(touch), onOpen)
        is Leaf.Guessed -> SentenceFace(leaf.hunch.text, small, modifier.then(touch), onOpen, isOpen = true)
        is Leaf.Glimpsed -> when (leaf.kind) {
            PageKind.DREAM -> DreamFace(leaf.paper.ref.raw, "", leaf.at, small, leaf.title(now), modifier.then(touch), onOpen)
            PageKind.LETTER -> LetterFace(small, leaf.title(now), isHers = false, isOpen = true, modifier.then(touch), onOpen)
            PageKind.NOTE -> SaidFace(leaf.title(now), small, modifier.then(touch), onOpen)
            else -> DiaryFace(small, leaf.title(now), "", modifier.then(touch), onOpen)
        }
    }
}

/** A trip is painted as it was at nine in the evening of its day. */
internal fun eveningOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().atTime(21, 0).atZone(zone).toInstant().toEpochMilli()

internal val leafTitle: TextStyle @Composable get() = type.title3.copy(fontSize = 23.sp, lineHeight = 29.sp)

@Composable
private fun ColumnScope.Captions(small: String?, title: String, text: String?, onPicture: Boolean = false) {
    val colors = glassColors
    val quiet = if (onPicture) colors.spec.copy(alpha = 0.90f) else colors.ink2
    fun TextStyle.set(shaded: TextStyle) = if (onPicture) shaded else this
    if (small != null) Words(small, style = type.small.withNumerals().let { it.set(it.onLight()) }, color = quiet, lines = 1)
    Words(title, Modifier.padding(top = 2.dp), leafTitle.let { it.set(it.onLight()) }, if (onPicture) colors.spec else colors.ink, lines = 2)
    val said = text?.let(::plain).orEmpty()
    if (said.isNotEmpty()) Words(said, Modifier.padding(top = 5.dp), type.body.copy(fontSize = 13.sp, lineHeight = 21.sp).let { it.set(it.onLight()) }, quiet, lines = 2)
}

/** A picture is shown as the picture; everything else as the kind of thing it is, half drawn out of its cover. */
@Composable
private fun MadeFace(leaf: Leaf.Made, small: String?, modifier: Modifier, onOpen: () -> Unit) {
    val made = leaf.creation
    val picture by rememberPicture(leaf.picture?.picture, 380.dp)
    Box(modifier.fillMaxWidth().panel(PaperCorner).glassClickable(PaperCorner, onClick = onOpen).heightIn(min = shelves(if (made.files.isEmpty()) 2 else 4))) {
        picture?.let { Image(it, null, Modifier.fillMaxWidth().height(shelves(4) * 0.62f).fadesIntoPaper(), contentScale = ContentScale.Crop) }
        if (picture == null) made.files.firstOrNull()?.let { file ->
            MadeThing(file.kind, made.ref.raw, Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 26.dp).width(118.dp).rotate(5f))
        }
        val clear = if (made.files.isEmpty()) 20.dp else shelves(2)
        Column(Modifier.align(Alignment.BottomStart).padding(22.dp, clear, 22.dp, 20.dp)) { Captions(small, made.title, made.text) }
    }
}

/** Words at the foot of a picture that fills the whole paper. */
@Composable
private fun PaintedFace(small: String?, title: String, text: String?, modifier: Modifier, onOpen: () -> Unit, picture: @Composable BoxScope.(Modifier) -> Unit) {
    Box(modifier.fillMaxWidth().paintedPaper().glassClickable(PaperCorner, onClick = onOpen).heightIn(min = shelves(4))) {
        picture(Modifier.matchParentSize())
        Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, top = shelves(2), end = 22.dp, bottom = 20.dp)) { Captions(small, title, text, onPicture = true) }
    }
}

@Composable
private fun DreamFace(id: String, dream: String, at: Long?, small: String?, title: String, modifier: Modifier, onOpen: () -> Unit) {
    val night = rememberNight(at)
    PaintedFace(small, title, null, modifier, onOpen) { DreamSky(id, dream, night, it) }
}

/** A leaf of the diary: ruled, with its margin, and her hand on the lines. */
@Composable
private fun DiaryFace(small: String?, title: String, text: String, modifier: Modifier, onOpen: () -> Unit) {
    val colors = glassColors
    val day = type.small.withNumerals().copy(lineHeight = 20.sp)
    val name = leafTitle.onLines(DiaryLine)
    val hand = type.voiceM.copy(fontSize = 16.sp).onLines(DiaryLine)
    Column(
        modifier
            .fillMaxWidth()
            .panel(PaperCorner)
            .ruled(colors, hand, 34.dp) { 20.dp.toPx() + lineOf(day) + lineOf(name) }
            .glassClickable(PaperCorner, onClick = onOpen)
            .heightIn(min = shelves(if (text.isEmpty()) 2 else 3))
            .padding(start = 50.dp, top = 19.dp, end = 22.dp, bottom = 14.dp),
    ) {
        Words(small.orEmpty(), style = day, color = colors.ink2, lines = 1)
        Words(title, Modifier.padding(top = 2.dp), name, lines = 1)
        if (text.isNotEmpty()) Words(plain(text), style = hand, color = colors.ink2, lines = 5)
    }
}

/** What was said: a line she brought back, a note she left. */
@Composable
private fun SaidFace(text: String, small: String?, modifier: Modifier, onOpen: () -> Unit) {
    Column(
        modifier.fillMaxWidth().panel(PaperCorner).glassClickable(PaperCorner, onClick = onOpen).heightIn(min = shelves(2)).padding(22.dp, 18.dp),
        Arrangement.SpaceBetween,
    ) {
        QuoteMark()
        Words(plain(text), Modifier.padding(top = 6.dp, bottom = 10.dp), type.voiceM.copy(fontSize = 17.sp, lineHeight = 28.sp), lines = 3)
        if (small != null) Words(small, style = type.small.withNumerals(), color = glassColors.ink2, lines = 1)
    }
}

/** The mark that opens a quotation, large and in light. */
@Composable
internal fun QuoteMark(size: Int = 72) {
    val style = type.title1.copy(fontSize = size.sp, lineHeight = size.sp)
    Text("“", Modifier.height((size * 0.36f).dp).clearAndSetSemantics { }, glassColors.lum.copy(alpha = 0.80f), style = style, softWrap = false)
}

/** What she thinks of herself: a sentence, and nothing around it. [isOpen]: it has yet to come true. */
@Composable
private fun SentenceFace(text: String, small: String?, modifier: Modifier, onOpen: () -> Unit, isOpen: Boolean = false) {
    val colors = glassColors
    Column(
        modifier
            .fillMaxWidth()
            .panel(PaperCorner)
            .then(if (isOpen) Modifier.hatched(colors) else Modifier)
            .glassClickable(PaperCorner, onClick = onOpen)
            .heightIn(min = if (small == null) 110.dp else 132.dp)
            .padding(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 18.dp),
        Arrangement.SpaceBetween,
    ) {
        Words(text, style = type.voiceM.copy(fontSize = 18.sp, lineHeight = 29.sp), lines = 4)
        if (small != null) Words(small, Modifier.padding(top = 10.dp), type.small.withNumerals(), colors.ink2, lines = 1)
    }
}

/** A strip of paper on a thread, as they are hung in July. */
@Composable
private fun StripFace(title: String, small: String?, modifier: Modifier, touch: Modifier, onOpen: () -> Unit) {
    Box(modifier.padding(top = 18.dp).fillMaxHeight().then(touch)) {
        Column(
            Modifier.fillMaxSize().panel(StripCorner).glassClickable(StripCorner, onClick = onOpen).heightIn(min = shelves(3) - 18.dp).padding(16.dp, 38.dp, 16.dp, 16.dp),
            Arrangement.SpaceBetween,
        ) {
            Words(title, style = type.voiceM.copy(fontSize = 17.sp, lineHeight = 26.sp), lines = 6)
            if (small != null) Words(small, Modifier.padding(top = 12.dp), type.small, glassColors.ink2, lines = 1)
        }
        ThreadHole(Modifier.align(Alignment.TopCenter).offset(y = 13.dp))
    }
}

/** An envelope with its wax. Opened, only a piece of the wax is left on its flap. */
@Composable
private fun LetterFace(small: String?, title: String, isHers: Boolean, isOpen: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val high = shelves(3)
    Box(modifier.fillMaxWidth().fillMaxHeight().envelope().glassClickable(PaperCorner, onClick = onOpen).heightIn(min = high)) {
        Flap(Modifier.fillMaxWidth().height(high * if (isOpen) 0.38f else 0.50f).alpha(if (isOpen) 0.6f else 1f))
        val wax = Modifier.align(Alignment.TopCenter)
        if (isOpen) BrokenWax(wax.offset((-9).dp, high * 0.38f - 34.dp).rotate(-14f).alpha(0.72f), 48.dp) else Wax(sealOf(isHers), wax.offset(y = high * 0.50f - 31.dp))
        Column(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, top = high * 0.70f, end = 12.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (small != null) Words(small, style = type.small.withNumerals().copy(textAlign = TextAlign.Center), color = glassColors.ink2, lines = 1)
            Words(title, Modifier.padding(top = 2.dp), leafTitle.copy(fontSize = 19.sp, lineHeight = 25.sp, textAlign = TextAlign.Center).withNumerals(), lines = 2)
        }
    }
}

/** All her stickers on one sheet: the first few look out. */
@Composable
private fun StickersFace(stickers: ImmutableList<Sticker>, modifier: Modifier, onOpen: () -> Unit) {
    val about = Words.howMany(stickers.size, "张表情")
    Column(
        modifier.fillMaxWidth().panel(PaperCorner).glassClickable(PaperCorner, onClick = onOpen).semantics { contentDescription = about }.padding(22.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { stickers.take(5).forEach { StickerPicture(it, 54.dp, 13.dp) } }
        Row(verticalAlignment = Alignment.Bottom) {
            Words(PageKind.STICKER.word, Modifier.weight(1f), leafTitle, lines = 1)
            Words(Words.howMany(stickers.size, "张"), Modifier.padding(bottom = 3.dp), type.small, glassColors.ink2, lines = 1)
        }
    }
}

@Composable
private fun StickerFace(sticker: Sticker, modifier: Modifier, onOpen: () -> Unit) {
    Column(modifier.fillMaxWidth().glassClickable(20.dp, onClick = onOpen).padding(8.dp), Arrangement.spacedBy(9.dp)) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) { StickerPicture(sticker, 142.dp, 24.dp) }
        Words(sticker.name, Modifier.padding(start = 4.dp, bottom = 2.dp), type.label, lines = 1)
    }
}

/** The picture of a sticker; where there is none to be had, a key of glass with the first letter of what it means. */
@Composable
internal fun StickerPicture(sticker: Sticker, side: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val picture by rememberPicture(sticker.picture, if (side > 100.dp) 240.dp else 80.dp)
    val shape = RoundedCornerShape(corner)
    Box(modifier.size(side).clip(shape), Alignment.Center) {
        val image = picture
        if (image != null) Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        else {
            Spacer(Modifier.matchParentSize().glassKey(glassColors, corner))
            val letter = type.title3.copy(fontSize = (side.value * 0.3f).sp, lineHeight = (side.value * 0.4f).sp)
            Text(sticker.name.take(1), Modifier.clearAndSetSemantics { }, glassColors.ink2, style = letter)
        }
    }
}
