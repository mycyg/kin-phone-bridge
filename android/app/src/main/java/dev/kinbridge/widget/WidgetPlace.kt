package dev.kinbridge.widget

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import dev.kinbridge.ui.scene.PlateLayer
import dev.kinbridge.ui.scene.PlateMath
import dev.kinbridge.ui.scene.aimCrop
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.Vec3
import java.io.FileNotFoundException
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A small square picture of the place as it looks at this hour, for the bead: the pictures that came with the app, lit with the sums
 * its own scene uses. Without them there is only sky over dark ground.
 */
internal object WidgetPlace {
    private val needed = listOf(PlateLayer.SUN_RIGHT, PlateLayer.SUN_OVERHEAD, PlateLayer.SUN_LEFT, PlateLayer.SKY_AMBIENT, PlateLayer.DATA)

    fun picture(assets: AssetManager, look: WidgetLook, side: Int): IntArray {
        val layers = needed.mapNotNull { read(assets, "scenes/mobile/${look.scene.slug}/${it.fileName}", look.scene.aimX, side, if (it == PlateLayer.DATA) 2 else 1) }
        return if (layers.size < needed.size) openSky(look, side) else lit(layers, look, side)
    }

    /** The middle of a plate, as an upright window would show it. */
    private fun read(assets: AssetManager, path: String, aimX: Float, side: Int, bands: Int): IntArray? {
        fun decode(how: BitmapFactory.Options) = try { assets.open(path).use { BitmapFactory.decodeStream(it, null, how) } } catch (_: FileNotFoundException) { null }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also(::decode)
        val all = if (bands == 1) 1 else 3
        val shrink = Integer.highestOneBit(max(1, size.outHeight / all / side))
        val plate = decode(BitmapFactory.Options().apply { inSampleSize = shrink }) ?: return null
        val small = Bitmap.createBitmap(side, side * bands, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        val tall = plate.height / all
        val crop = aimCrop(plate.width, tall, side, side, aimX)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // Of the data only the distance and the outline are of use here; the outline is the last of the three.
        repeat(bands) { i ->
            val from = Rect(crop).apply { offset(0, tall * if (i == 0) 0 else 2) }
            canvas.drawBitmap(plate, from, Rect(0, i * side, side, (i + 1) * side), paint)
        }
        plate.recycle()
        return IntArray(side * side * bands).also {
            small.getPixels(it, 0, side, 0, 0, side, side * bands)
            small.recycle()
        }
    }

    private fun lit(layers: List<IntArray>, look: WidgetLook, side: Int): IntArray {
        val light = look.light
        val scene = look.scene
        val share = FloatArray(3).also { PlateMath.weights(light.sunPos.x.toFloat(), it) }
        val sun = light.sunColour.toFloats()
        val ambient = light.ambient.toFloats()
        val zenith = light.zenith.toFloats()
        val horizon = light.horizon.toFloats()
        val fogK = (light.fogK ?: scene.base.fogK ?: 0.0).toFloat()
        val veil = 0.74f * ((light.cloud.toFloat() - 0.10f) / 0.80f).coerceIn(0f, 1f)
        val rgb = FloatArray(3)
        val data = layers[4]
        return IntArray(side * side) { i ->
            val height = ((i / side + 0.5f) / side / 0.62f).coerceIn(0f, 1f).let { it * sqrt(it) }
            val land = (data[i + side * side] and 255) / 255f
            val whole = PlateMath.inverseAlpha(land)
            val fog = 1f - exp(-max(0f, PlateMath.distance((data[i] and 255) / 255f, land) - scene.clear) * fogK)
            for (c in 0..2) {
                fun at(layer: Int) = linear[(layers[layer][i] shr (16 - 8 * c)) and 255]
                val sunlit = at(0) * 3 * share[0] + at(1) * 2 * share[1] + at(2) * 3 * share[2]
                var ground = (sunlit * sun[c] * scene.sun + at(3) * ambient[c] * scene.sky) * whole
                ground += (horizon[c] + (zenith[c] - horizon[c]) * 0.25f - ground) * fog
                var above = zenith[c] + (horizon[c] - zenith[c]) * height
                above += (horizon[c] * 1.05f - above) * veil
                rgb[c] = (ground + (above - ground) * (1f - land)) * light.exposure.toFloat()
            }
            developed(rgb, look)
        }
    }

    private fun openSky(look: WidgetLook, side: Int): IntArray {
        val zenith = look.light.zenith.toFloats()
        val horizon = look.light.horizon.toFloats()
        val ambient = look.light.ambient.toFloats()
        val rgb = FloatArray(3)
        return IntArray(side * side) { i ->
            val v = (i / side + 0.5f) / side
            val height = (v / 0.56f).coerceIn(0f, 1f).let { it * sqrt(it) }
            val ground = ((v - 0.54f) / 0.06f).coerceIn(0f, 1f)
            for (c in 0..2) {
                val sky = zenith[c] + (horizon[c] - zenith[c]) * height
                rgb[c] = (sky + (ambient[c] * 0.45f - sky) * ground) * look.light.exposure.toFloat()
            }
            developed(rgb, look)
        }
    }

    /** Exposed light as the eye gets it; by night it turns blue and pale, as it does outside. */
    private fun developed(rgb: FloatArray, look: WidgetLook): Int {
        val tint = 0.55f * look.light.night.toFloat() * look.light.nightTint.toFloat()
        val grey = grey(rgb)
        for (c in 0..2) rgb[c] += (grey * night[c] - rgb[c]) * tint
        val middle = grey(rgb)
        var packed = 0xFF shl 24
        for (c in 0..2) {
            val value = max(0f, middle + (rgb[c] - middle) * look.light.saturation.toFloat())
            val shown = OklchColorMath.linearToSrgb(1.0 - exp(-value * 1.35)).coerceIn(0.0, 1.0)
            packed = packed or ((shown * 255 + 0.5).toInt() shl (16 - 8 * c))
        }
        return packed
    }

    private fun grey(rgb: FloatArray) = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2]
    private fun Vec3.toFloats() = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat())

    private val linear = FloatArray(256) { it * it / 65025f }
    private val night = floatArrayOf(0.62f, 0.80f, 1.22f)
}
