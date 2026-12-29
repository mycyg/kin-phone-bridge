package dev.kinbridge.widget

import android.content.Context
import android.graphics.*
import androidx.core.graphics.ColorUtils
import dev.kinbridge.ui.glass.computeRimAngleDeg
import dev.kinbridge.ui.theme.*
import java.io.File
import java.io.IOException
import kotlin.math.cos
import kotlin.math.sin

object WidgetBackdropRenderer {
    @Synchronized
    fun render(context: Context, s: WidgetSnapshot, compact: Boolean): Bitmap {
        val root = File(context.cacheDir, "widgets").apply { mkdirs() }
        val key = "${s.sceneSlug}-${s.hourBucket}-${s.weatherSlug.slug}"
        val file = File(root, "$key-${if (compact) "square" else "wide"}.png")
        if (file.exists()) BitmapFactory.decodeFile(file.path)?.let { return it }
        val scene = sceneFromSlug(s.sceneSlug)
        val sky = DaylightSky(s.solarAltitude, ScreenPos(s.solarX.toDouble(), s.solarY.toDouble()))
        val palette = scene.lookAt(sky, s.hourBucket.toDouble(), WeatherCatalog.weatherOf(s.weatherSlug)).ui ?: SeasonPalettes.of(scene.season)
        val width = if (compact) 300 else 600
        val bitmap = Bitmap.createBitmap(width, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val dp = 2f
        val bounds = RectF(dp / 2, dp / 2, width - dp / 2, 300 - dp / 2)
        val radius = 24 * dp
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun surface(shader: Shader) {
            paint.shader = shader
            canvas.drawRoundRect(bounds, radius, radius, paint)
        }
        val plane = palette.plane.toArgbInt()
        val depth = ColorUtils.blendARGB(palette.depth.toArgbInt(), palette.canvas.toArgbInt(), .6f)
        val spec = palette.spec.toArgbInt()
        surface(LinearGradient(0f, 0f, width.toFloat(), 300f, plane, depth, Shader.TileMode.CLAMP))
        surface(LinearGradient(0f, 0f, 0f, 146f, ColorUtils.setAlphaComponent(spec, 34),
            ColorUtils.setAlphaComponent(spec, 0), Shader.TileMode.CLAMP))
        val angle = Math.toRadians(computeRimAngleDeg(s.solarX, s.solarY).toDouble())
        val dx = sin(angle).toFloat() * width / 2
        val dy = -cos(angle).toFloat() * 150
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp
        surface(LinearGradient(width / 2 - dx, 150 - dy, width / 2 + dx, 150 + dy,
            intArrayOf(spec, ColorUtils.setAlphaComponent(spec, 56), ColorUtils.setAlphaComponent(palette.lum.toArgbInt(), 36)),
            floatArrayOf(0f, .36f, 1f), Shader.TileMode.CLAMP))
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            root.listFiles()?.filter { !it.name.startsWith("$key-") }?.forEach { it.delete() }
        } catch (e: IOException) {
            android.util.Log.w("KinWidgets", "无法缓存桌面背景", e)
        }
        return bitmap
    }
}
