package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Creation
import dev.kinbridge.ui.FileKind
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Trait
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word

/** What stands on an open page. Each kind of thing says what one wants to know of it. */
@Composable
internal fun ColumnScope.Inside(leaf: Leaf, now: Long, vm: KinViewModel, takesReplies: Boolean, isDoubted: Boolean, close: () -> Unit) {
    when (leaf) {
        is Leaf.Made -> MadePage(leaf.creation, vm)
        is Leaf.Wandered -> {
            Cover { WanderScene(leaf.outing.ref.raw, rememberNight(leaf.at?.let(::eveningOf)), it, isCover = true) }
            PageTitle(leaf.outing.title)
            leaf.outing.text?.let { Prose(it); PlacesSeen(it) }
        }
        is Leaf.Dreamt -> {
            Cover { DreamSky(leaf.dream.ref.raw, leaf.dream.text, rememberNight(leaf.at), it, isCover = true) }
            Prose(leaf.dream.text)
        }
        is Leaf.Found -> Prose(leaf.text, style = said)
        is Leaf.Noted -> {
            Box(Modifier.padding(start = PaneSide)) { QuoteMark(90) }
            Prose(leaf.note.text, style = said)
        }
        is Leaf.Wished -> WishPage(leaf.wish.title, leaf.whenSays(now))
        is Leaf.FromDiary -> DiaryPageInside(leaf, takesReplies, now, vm) { close(); vm.openHouse(HousePage.HERSELF) }
        is Leaf.Posted -> LetterPage(leaf.letter, now, vm)
        is Leaf.OneSticker -> StickerPage(leaf.sticker, vm)
        is Leaf.OfHer -> TraitPage(leaf.trait, now, isDoubted) { why -> close(); vm.shelf.takeBackTrait(leaf.trait, why = why) }
        is Leaf.Guessed -> {
            Sentence(leaf.hunch.text)
            leaf.whenSays(now)?.let { Quiet(it, Modifier.padding(PaneSide, 10.dp)) }
        }
        is Leaf.Glimpsed -> {
            PageTitle(leaf.title(now))
            val excuse = remember { vm.state.value.connectivity.linkState.excuse("再翻开看") }
            if (excuse != null) Quiet(excuse, Modifier.padding(PaneSide, 8.dp))
        }
        is Leaf.StickerSheet, is Leaf.Herself -> Unit
    }
}

internal val said: TextStyle @Composable get() = type.voiceL.copy(fontSize = 21.sp, lineHeight = 36.sp)

@Composable
internal fun PageTitle(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) =
    Words(text, modifier.padding(PaneSide, 4.dp), type.title2.withNumerals().copy(textAlign = align))

/** A picture at the head of the page, from edge to edge. It comes out of the glass and goes back into it. */
@Composable
private fun Cover(picture: @Composable (Modifier) -> Unit) = picture(Modifier.fillMaxWidth().aspectRatio(1.72f).fadesIntoPaper(0.60f, 34.dp))

/** Her words, for reading: one line of room between two thoughts. */
@Composable
internal fun Prose(text: String, modifier: Modifier = Modifier, style: TextStyle = type.voiceM.copy(fontSize = 17.5.sp, lineHeight = ReadingLine)) {
    val parts = remember(text) { paragraphs(text) }
    Column(modifier.padding(PaneSide, 4.dp), Arrangement.spacedBy(14.dp)) { parts.forEach { Words(it, style = style.onLines(style.lineHeight)) } }
}

@Composable
private fun Sentence(text: String) = Words(text, Modifier.padding(PaneSide, 6.dp), said)

/** [isDoubted]: somebody says that she is not like that, and may say why before it is taken back. */
@Composable
private fun TraitPage(trait: Trait, now: Long, isDoubted: Boolean, takeBack: (String) -> Unit) {
    Sentence(trait.text)
    val since = trait.at?.let { Words.sayAgo(it, now) }?.let { "${it}她又想过一遍" }
    Quiet(listOfNotNull(trait.state?.word, since).joinToString("，"), Modifier.padding(PaneSide, 10.dp))
    AnimatedVisibility(isDoubted) {
        var why by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Row(Modifier.padding(PaneSide, 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Field(why, "哪里不像，不写也行", Modifier.weight(1f).focusRequester(focus)) { why = it }
            LivingGlassButton("收回", { takeBack(why) })
        }
    }
}

/** The strip she hung up, taken into the hand. */
@Composable
private fun ColumnScope.WishPage(title: String, says: String?) {
    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 26.dp, bottom = 10.dp).widthIn(max = 230.dp)) {
        Column(Modifier.fillMaxWidth().panel(StripCorner).padding(22.dp, 46.dp, 22.dp, 24.dp).heightIn(min = 130.dp), Arrangement.spacedBy(18.dp)) {
            Words(title, style = said.copy(fontSize = 20.sp, lineHeight = 32.sp))
            says?.let { Quiet(it) }
        }
        ThreadHole(Modifier.align(Alignment.TopCenter).offset(y = 16.dp), 42.dp)
    }
}

/** What she made: a picture is there at once, everything else opens where it can be read in full. */
@Composable
private fun ColumnScope.MadePage(made: Creation, vm: KinViewModel) {
    val shown = made.files.firstOrNull { it.kind == FileKind.PICTURE }
    val picture by rememberPicture(shown?.picture, 380.dp)
    picture?.let { image ->
        Image(
            image, made.title, contentScale = ContentScale.Fit,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(PaneSide, 2.dp, PaneSide, 12.dp).heightIn(max = 400.dp).aspectRatio(image.width / image.height.toFloat())
                .clip(RoundedCornerShape(18.dp)).glassClickable(18.dp) { shown?.let { vm.openCreation(it.ref.raw) } },
        )
    }
    PageTitle(made.title)
    made.text?.let { Prose(it) }
    val rest = made.files.filter { picture == null || it != shown }
    if (rest.isNotEmpty()) Column(Modifier.padding(PaneSide, 12.dp, PaneSide, 0.dp), Arrangement.spacedBy(8.dp)) { rest.forEach { FileKey(it) { vm.openCreation(it.ref.raw) } } }
}

private val WorkFile.sign
    get() = when (kind) {
        FileKind.PICTURE -> GlassIcons.Photo
        FileKind.DOCUMENT -> GlassIcons.Diary
        FileKind.PAGE -> GlassIcons.Outside
        FileKind.SOUND -> GlassIcons.Speak
        else -> GlassIcons.File
    }

/** Opens one thing she made. It says what it is; its name is the small print. */
@Composable
private fun FileKey(file: WorkFile, open: () -> Unit) {
    val colors = glassColors
    Row(
        Modifier.fillMaxWidth().glassKey(colors, 18.dp).glassClickable(18.dp, onClick = open).heightIn(min = 56.dp).padding(16.dp, 8.dp),
        Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(file.sign, colors.ink2, 20.dp)
        Column(Modifier.weight(1f)) {
            Words("打开${Words.thisFile(file.name)}", lines = 1)
            Words(file.name.substringBeforeLast('.').replace('_', ' '), style = type.small, color = colors.ink2, lines = 1)
        }
        GlassIcon(GlassIcons.ChevronRight, colors.ink3, 16.dp)
    }
}

/** Where she has been, once more by name, so that one need not look for it in the story. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlacesSeen(text: String) {
    val seen = remember(text) { seenIn(text) }
    val browser = LocalUriHandler.current
    if (seen.isEmpty()) return
    FlowRow(Modifier.padding(PaneSide, 10.dp, PaneSide, 0.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        seen.forEach { place ->
            Row(
                Modifier.glassKey(glassColors, 22.dp).glassClickable(22.dp) { runCatching { browser.openUri(place.url) } }.heightIn(min = 44.dp).padding(horizontal = 15.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                GlassIcon(GlassIcons.Link, glassColors.ink2, 15.dp)
                Words(place.name, style = type.label, lines = 1)
            }
        }
    }
}
