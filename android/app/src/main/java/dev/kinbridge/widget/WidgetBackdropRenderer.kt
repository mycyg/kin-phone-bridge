package dev.kinbridge.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The quiet glass the words of a window stand on: the colours of the hour, a little light from the side of the sun, a fine edge. */
internal object WidgetBackdropRenderer {
    /** Enough for soft light; the edge is drawn a little wider for it. */
    private const val PxPerDp = 1.5f
    private const val RadiusDp = 26f
    private val made = LruCache<String, Bitmap>(6)

    @Synchronized
    fun render(look: WidgetLook, rimAngleDeg: Float, widthDp: Float, heightDp: Float): Bitmap {
        val width = (widthDp.coerceIn(60f, 640f) * PxPerDp).toInt()
        val height = (heightDp.coerceIn(60f, 480f) * PxPerDp).toInt()
        val key = "${look.key}-${rimAngleDeg.toInt()}-$width-$height"
        made.get(key)?.let { return it }
        return paint(look, rimAngleDeg, width, height).also { made.put(key, it) }
    }

    private fun paint(look: WidgetLook, rimAngleDeg: Float, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val edge = 1.1f * PxPerDp
        val bounds = RectF(edge / 2, edge / 2, width - edge / 2, height - edge / 2)
        val radius = RadiusDp * PxPerDp
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        fun surface(shader: Shader) {
            paint.shader = shader
            canvas.drawRoundRect(bounds, radius, radius, paint)
        }
        val p = look.palette
        val plane = p.plane.toArgbInt()
        val depth = p.depth.toArgbInt()
        val spec = p.spec.toArgbInt()
        val lum = p.lum.toArgbInt()
        // The words stand in the middle and below: there it is darkest, whatever the hour.
        surface(
            LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(ColorUtils.blendARGB(plane, depth, 0.30f), ColorUtils.blendARGB(plane, depth, 0.10f), ColorUtils.blendARGB(plane, p.canvas.toArgbInt(), 0.5f)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            ),
        )
        val angle = Math.toRadians(rimAngleDeg.toDouble())
        val dx = sin(angle).toFloat()
        val dy = -cos(angle).toFloat()
        val far = hypot(width.toFloat(), height.toFloat())
        surface(
            RadialGradient(
                width / 2f - dx * width * 0.55f, height / 2f - dy * height * 0.75f, far * 0.55f,
                ColorUtils.setAlphaComponent(lum, 44), ColorUtils.setAlphaComponent(lum, 0), Shader.TileMode.CLAMP,
            ),
        )
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = edge
        surface(
            LinearGradient(
                width / 2f - dx * far / 2, height / 2f - dy * far / 2, width / 2f + dx * far / 2, height / 2f + dy * far / 2,
                intArrayOf(ColorUtils.setAlphaComponent(spec, 210), ColorUtils.setAlphaComponent(spec, 62), ColorUtils.setAlphaComponent(lum, 74)),
                floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP,
            ),
        )
        return bitmap
    }
}
