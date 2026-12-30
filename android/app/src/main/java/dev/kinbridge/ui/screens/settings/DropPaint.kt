package dev.kinbridge.ui.screens.settings

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.theme.OklchColorMath
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val Glass = 1.42f

/** Behind the ball, a little to the left and above it. */
private const val SunX = -0.40f
private const val SunY = -0.60f
private const val SunZ = 0.85f

/**
 * A small ball of glass. Every pixel is a ray: in, across, out, and then it looks at a simple sky made of
 * the two colours. The sun stands behind the ball, so its light gathers on the other side.
 */
internal fun paintDrop(size: Int, light: Color, shade: Color): ImageBitmap {
    val own = floatArrayOf(linear(light.red), linear(light.green), linear(light.blue))
    val deep = floatArrayOf(linear(shade.red), linear(shade.green), linear(shade.blue))
    val far = sqrt(SunX * SunX + SunY * SunY + SunZ * SunZ)
    val sx = SunX / far
    val sy = SunY / far
    val sz = SunZ / far
    val flat = hypot(sx, sy)
    val glare = sqrt(sx * sx + sy * sy + 0.25f)
    val edge = 1.6f / size
    val pixels = IntArray(size * size)
    for (row in 0 until size) for (column in 0 until size) {
        val u = (column + 0.5f) / size * 2f - 1f
        val v = (row + 0.5f) / size * 2f - 1f
        val r = hypot(u, v)
        if (r > 1f) continue
        val z = sqrt(max(0f, 1f - r * r))
        val bent = 2f * (asin(min(1f, r)) - asin(r / Glass))
        val inverse = if (r > 0.0001f) 1f / r else 0f
        val ex = -sin(bent) * u * inverse
        val ey = -sin(bent) * v * inverse
        val up = smoothBetween(-0.46f, 0.62f, -ey)
        val near = max(0f, ex * sx + ey * sy + cos(bent) * sz)
        val pool = near.pow(34) * 1.1f + near.pow(8) * 0.62f
        val rim = smoothBetween(0.7f, 0.97f, r)
        val shine = max(0f, (2f * z * u * sx + 2f * z * v * sy + (2f * z * z - 1f) * 0.5f) / glare)
        val spark = smoothBetween(0.945f, 0.992f, shine) * 0.92f + shine.pow(18) * 0.14f
        val mirror = 0.02f + 0.9f * (1f - z).pow(3.6f)
        val lit = max(0f, (u * sx + v * sy) * inverse / flat)
        var pixel = (255f * smoothBetween(1f, 1f - edge * 1.6f, r)).toInt()
        for (c in 0..2) {
            var seen = deep[c] * 0.34f + (own[c] * 0.8f - deep[c] * 0.34f) * up
            seen = seen * (1f - 0.55f * rim) + own[c] * pool * 1.1f + pool * 0.09f
            val mirrored = mirror * (0.22f + 0.78f * lit.pow(1.5f))
            seen += (0.6f * own[c] + 0.4f - seen) * mirrored + spark
            pixel = (pixel shl 8) or (OklchColorMath.linearToSrgb(seen.coerceIn(0f, 1f).toDouble()) * 255.0 + 0.5).toInt().coerceIn(0, 255)
        }
        pixels[row * size + column] = pixel
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun linear(channel: Float): Float = OklchColorMath.srgbToLinear(channel.toDouble()).toFloat()
