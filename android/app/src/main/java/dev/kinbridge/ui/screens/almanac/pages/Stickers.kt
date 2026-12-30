package dev.kinbridge.ui.screens.almanac.pages

import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Sticker
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.Picked
import dev.kinbridge.ui.actions.PickedPicture
import dev.kinbridge.ui.actions.pickSticker
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.Base64

private val between = Regex("[,，、\\s]+")
private fun wordsIn(text: String): List<String> = text.split(between).filter(String::isNotEmpty)

/** A sticker, large. What it means and what it is found by are changed where they stand; leaving the field is enough. */
@Composable
internal fun ColumnScope.StickerPage(sticker: Sticker, vm: KinViewModel) {
    val notices = Notices.current
    var meaning by remember(sticker.ref, sticker.name) { mutableStateOf(sticker.name) }
    fun keep(words: String, tags: List<String>) {
        val said = words.trim()
        if (said.isEmpty()) { meaning = sticker.name; return }
        if (said == sticker.name && tags == sticker.tags) return
        val before = sticker
        vm.shelf.changeSticker(sticker, said, tags)
        notices.offer("改好了") { vm.shelf.changeSticker(before, before.name, before.tags) }
    }
    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 14.dp)) {
        if (sticker.moving) MovingPicture(sticker.picture, sticker.name, Modifier.size(210.dp).clip(RoundedCornerShape(32.dp)))
        else StickerPicture(sticker, 210.dp, 32.dp, Modifier.semantics { contentDescription = sticker.name })
    }
    Meaning(meaning, { meaning = it }, { keep(meaning, sticker.tags) }, Modifier.align(Alignment.CenterHorizontally))
    Tags(sticker.tags, { keep(meaning, it) }, Modifier.align(Alignment.CenterHorizontally).padding(PaneSide, 12.dp, PaneSide, 6.dp))
}

@Composable
private fun Meaning(value: String, edit: (String) -> Unit, keep: () -> Unit, modifier: Modifier) {
    val focus = LocalFocusManager.current
    var isWriting by remember { mutableStateOf(false) }
    BasicTextField(
        value, { edit(it.replace('\n', ' ')) },
        modifier.padding(horizontal = PaneSide).widthIn(min = 120.dp).semantics { contentDescription = "这张是什么意思" }
            .onFocusChanged { if (isWriting && !it.isFocused) keep(); isWriting = it.isFocused },
        textStyle = type.title2.copy(fontSize = 25.sp, lineHeight = 34.sp, color = glassColors.ink, textAlign = TextAlign.Center), cursorBrush = SolidColor(glassColors.lum),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
    )
}

/** What a sticker is found by. Each can be taken off; what is written after them is added. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Tags(tags: List<String>, change: (List<String>) -> Unit, modifier: Modifier = Modifier, more: String = "再加一个", first: String = "加个标签，好找") {
    var writing by remember { mutableStateOf("") }
    fun add() {
        val new = wordsIn(writing)
        writing = ""
        if (new.isNotEmpty()) change((tags + new).distinct())
    }
    FlowRow(modifier, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp)) {
        tags.forEach { Tag(it) { change(tags - it) } }
        ShortField(writing, if (tags.isEmpty()) first else more, { writing = it }, ::add)
    }
}

@Composable
internal fun Tag(word: String, takeOff: () -> Unit) {
    val colors = glassColors
    Box(Modifier.heightIn(min = 48.dp), Alignment.Center) {
        Row(
            Modifier.glassKey(colors, 20.dp).glassClickable(20.dp, onClick = takeOff).semantics { contentDescription = "去掉「$word」" }
                .heightIn(min = 40.dp).padding(start = 15.dp, end = 11.dp),
            Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
        ) {
            Words(word, style = type.label.copy(fontSize = 14.sp, lineHeight = 20.sp), lines = 1)
            GlassIcon(GlassIcons.Close, colors.ink3, 13.dp)
        }
    }
}

/** A word is written here, and counts when one is done with it. */
@Composable
internal fun ShortField(value: String, hint: String, edit: (String) -> Unit, done: () -> Unit, modifier: Modifier = Modifier) {
    val colors = glassColors
    var isWriting by remember { mutableStateOf(false) }
    val style = type.label.copy(fontSize = 14.sp, lineHeight = 20.sp, color = colors.ink)
    BasicTextField(
        value, edit, modifier.widthIn(min = 116.dp, max = 220.dp).onFocusChanged { if (isWriting && !it.isFocused) done(); isWriting = it.isFocused },
        singleLine = true, textStyle = style, cursorBrush = SolidColor(colors.lum),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() },
        decorationBox = { input ->
            Box(Modifier.heightIn(min = 48.dp), Alignment.CenterStart) {
                Box(Modifier.glassWell(colors, 20.dp).heightIn(min = 40.dp).padding(horizontal = 15.dp), Alignment.CenterStart) {
                    if (value.isEmpty()) Words(hint, style = style, color = colors.ink3, lines = 1)
                    input()
                }
            }
        },
    )
}

/** Lets one pick a picture, and says so if it cannot be taken. */
@Composable
internal fun rememberStickerPicker(onPicked: (PickedPicture) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val notices = Notices.current
    val resolver = LocalContext.current.contentResolver
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            when (val picked = resolver.pickSticker(uri)) {
                is Picked.Picture -> onPicked(picked.picture)
                is Picked.No -> notices.show(picked.because)
            }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** A picture that was picked and still needs a word. */
@Composable
internal fun NewSticker(picked: PickedPicture, vm: KinViewModel, from: Unfold?, onKept: () -> Unit, close: () -> Unit) {
    var meaning by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(emptyList<String>()) }
    var isBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var picture by remember(picked) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(picked) { picture = withContext(Dispatchers.Default) { picked.drawn() } }
    fun keep() {
        if (meaning.isBlank() || isBusy) return
        isBusy = true
        scope.launch {
            vm.shelf.addSticker(picked, meaning, tags, onKept).join()
            isBusy = false
        }
    }
    GlassSheet("新的表情", close, from = from) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            picture?.let { Image(it, "新的表情", Modifier.size(180.dp).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Fit) }
            Field(meaning, "这张是什么意思") { meaning = it }
            Tags(tags, { tags = it })
            LivingGlassButton("收进来", ::keep, style = GlassButtonStyle.SOLID, enabled = meaning.isNotBlank() && !isBusy)
        }
    }
}

private fun PickedPicture.drawn(): ImageBitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(Base64.getDecoder().decode(dataUrl.substringAfter("base64,"))))) { decoder, info, _ ->
        val scale = 540f / maxOf(info.size.width, info.size.height)
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }.asImageBitmap()
}.getOrNull()

/** What a sticker is called or found by. */
internal fun Sticker.answersTo(wanted: String): Boolean = name.contains(wanted, ignoreCase = true) || tags.any { it.contains(wanted, ignoreCase = true) }
