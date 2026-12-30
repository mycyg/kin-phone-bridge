package dev.kinbridge.ui.actions

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import dev.kinbridge.ui.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64

/** Either a picture ready to go, or a sentence for why there is none. */
sealed interface Picked {
    data class Picture(val picture: PickedPicture) : Picked
    data class No(val because: String) : Picked
}

/** The relay takes 4 MiB at once, and a picture grows by a third on its way. */
private const val MOST_BYTES = 2_900_000
private const val STICKER_SIDE = 768
private val asTheyAre = setOf("image/png", "image/jpeg", "image/webp", "image/gif")

/** Reads a picked picture for a sticker. One that is too heavy is drawn smaller; a moving one cannot be, without standing still. */
suspend fun ContentResolver.pickSticker(uri: Uri): Picked = withContext(Dispatchers.IO) {
    runCatching {
        val type = getType(uri).orEmpty()
        val bytes = openInputStream(uri)!!.use { it.readUpTo(MOST_BYTES + 1) }
        when {
            bytes.size <= MOST_BYTES && type in asTheyAre -> picked(type, bytes, fileName(uri))
            type == "image/gif" -> Picked.No(Words.pictureTooBig)
            else -> smaller(uri).let { (kind, drawn) -> if (drawn.size > MOST_BYTES) Picked.No(Words.pictureTooBig) else picked(kind, drawn, fileName(uri)) }
        }
    }.getOrDefault(Picked.No(Words.notAPicture))
}

/** One byte more than fits is enough to know that it is too much. */
private fun InputStream.readUpTo(most: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val part = ByteArray(16 * 1024)
    while (out.size() < most) {
        val count = read(part, 0, minOf(part.size, most - out.size()))
        if (count < 0) break
        out.write(part, 0, count)
    }
    return out.toByteArray()
}
private fun picked(type: String, bytes: ByteArray, name: String?) =
    Picked.Picture(PickedPicture("data:$type;base64," + Base64.getEncoder().encodeToString(bytes), name))
private fun ContentResolver.fileName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { row -> if (row.moveToFirst()) row.getString(0) else null }

private fun ContentResolver.smaller(uri: Uri): Pair<String, ByteArray> {
    val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(this, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = STICKER_SIDE / maxOf(info.size.width, info.size.height).toFloat()
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }
    val see = picture.hasAlpha()
    val out = ByteArrayOutputStream()
    picture.compress(if (see) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, out)
    picture.recycle()
    return (if (see) "image/png" else "image/jpeg") to out.toByteArray()
}
