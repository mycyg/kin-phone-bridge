package dev.kinbridge.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import dev.kinbridge.ui.art.smoothBetween
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/** Her bead with the place in it, upside down as a glass ball shows it. Painted once for an hour and a weather, and kept. */
internal object WidgetBead {
    private const val Side = 384
    private const val Seen = 240
    private val made = LruCache<String, Bitmap>(2)

    @Synchronized
    fun render(context: Context, look: WidgetLook, rimAngleDeg: Float): Bitmap {
        val key = "bead-${look.key}-place"
        made.get(key)?.let { return it }
        val file = File(File(context.cacheDir, "widgets").apply { mkdirs() }, "$key.png")
        val kept = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        val bead = kept ?: paint(WidgetPlace.picture(context.assets, look, Seen), look, rimAngleDeg).also { keep(it, file) }
        made.put(key, bead)
        return bead
    }

    private fun keep(bead: Bitmap, file: File) = try {
        file.outputStream().use { bead.compress(Bitmap.CompressFormat.PNG, 100, it) }
        file.parentFile?.listFiles()?.filter { it != file }?.forEach { it.delete() }
    } catch (e: IOException) {
        Log.w("KinWidgets", "无法缓存桌面玻璃珠", e)
    }

    private fun paint(place: IntArray, look: WidgetLook, rimAngleDeg: Float): Bitmap {
        val r = Side * 0.468f
        val middle = Side / 2f
        val void = look.palette.void.toArgbInt()
        val pixels = IntArray(Side * Side)
        for (y in 0 until Side) for (x in 0 until Side) {
            val dx = (x + 0.5f - middle) / r
            val dy = (y + 0.5f - middle) / r
            val far = sqrt(dx * dx + dy * dy)
            if (far > 1.02f) continue
            // The nearer the edge, the more of the place is drawn together there.
            val bend = 0.60f + 0.36f * far * far * far
            val seen = colourAt(place, 0.5f - dx * bend * 0.5f, 0.52f - dy * bend * 0.5f)
            val opens = smoothBetween(0.30f, 0.86f, dy)
            val smoke = (0.50f - 0.26f * opens) * (1f - smoothBetween(0.70f, 1f, far)) + 0.30f * smoothBetween(0.86f, 0.98f, far)
            val edge = ((1f - far) * r + 0.5f).coerceIn(0f, 1f)
            pixels[y * Side + x] = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(seen, void, smoke), (edge * 255).toInt())
        }
        val bead = Bitmap.createBitmap(Side, Side, Bitmap.Config.ARGB_8888)
        bead.setPixels(pixels, 0, Side, 0, 0, Side, Side)
        light(Canvas(bead), look, middle, r, rimAngleDeg)
        return bead
    }

    /** The rim answers the sun; light gathers at the foot. */
    private fun light(canvas: Canvas, look: WidgetLook, middle: Float, r: Float, rimAngleDeg: Float) {
        val spec = look.palette.spec.toArgbInt()
        val lum = look.palette.lum.toArgbInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { style = Paint.Style.STROKE }
        fun ring(at: Float) = RectF(middle - r * at, middle - r * at, middle + r * at, middle + r * at)
        canvas.save()
        canvas.rotate(rimAngleDeg - 180f, middle, middle)
        paint.maskFilter = BlurMaskFilter(r * 0.05f, BlurMaskFilter.Blur.NORMAL)
        paint.strokeWidth = r * 0.055f
        paint.shader = LinearGradient(0f, middle - r, 0f, middle + r, ColorUtils.setAlphaComponent(spec, 170), ColorUtils.setAlphaComponent(spec, 0), Shader.TileMode.CLAMP)
        canvas.drawArc(ring(0.945f), -150f, 120f, false, paint)
        paint.maskFilter = null
        paint.strokeWidth = r * 0.018f
        paint.shader = LinearGradient(
            0f, middle - r, 0f, middle + r,
            intArrayOf(ColorUtils.setAlphaComponent(spec, 250), ColorUtils.setAlphaComponent(spec, 96), ColorUtils.setAlphaComponent(lum, 130)),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawOval(ring(0.989f), paint)
        canvas.restore()
        paint.maskFilter = BlurMaskFilter(r * 0.09f, BlurMaskFilter.Blur.NORMAL)
        paint.strokeWidth = r * 0.09f
        paint.shader = null
        paint.color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(lum, spec, 0.4f), 120)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(ring(0.83f), 55f, 70f, false, paint)
    }

    /** Between four pixels of the square picture. */
    private fun colourAt(picture: IntArray, u: Float, v: Float): Int {
        val x = (u.coerceIn(0f, 1f) * (Seen - 1.001f))
        val y = (v.coerceIn(0f, 1f) * (Seen - 1.001f))
        val i = y.toInt() * Seen + x.toInt()
        val across = x - x.toInt()
        val above = ColorUtils.blendARGB(picture[i], picture[i + 1], across)
        val below = ColorUtils.blendARGB(picture[i + Seen], picture[i + Seen + 1], across)
        return ColorUtils.blendARGB(above, below, y - y.toInt())
    }
}
