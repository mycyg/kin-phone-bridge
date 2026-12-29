package dev.kinbridge.ui.scene

import android.graphics.*
import android.opengl.GLES30.*
import dev.kinbridge.ui.scene.shaders.LivingSceneGlShaders as GLSL
import dev.kinbridge.ui.theme.DaylightLook
import dev.kinbridge.ui.theme.Season
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

/** Built lazily once per season per GL context. All Canvas work is off the UI thread. */
internal class SeasonParticles(private val season: Season) {
    val program = GlProgram(GLSL.vertex(season), GLSL.fragment(season))
    private val vao = IntArray(1)
    private val buffers = IntArray(2)
    private val textures = IntArray(3)
    val leaf get() = textures[1]
    val pane get() = textures[2]
    private val count = when (season) {
        Season.SPRING -> 118
        Season.SUMMER -> 240
        Season.AUTUMN -> 900
        Season.WINTER -> 260
    }

    init {
        glGenVertexArrays(1, vao, 0)
        glBindVertexArray(vao[0])
        glGenBuffers(2, buffers, 0)
        buffer(0, floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0)
        buffer(1, instances())
        for (i in 1..2) {
            glEnableVertexAttribArray(i)
            glVertexAttribPointer(i, 4, GL_FLOAT, false, 32, 16 * (i - 1))
            glVertexAttribDivisor(i, 1)
        }
        glBindVertexArray(0)
        if (season == Season.AUTUMN) ginkgo()
        if (season == Season.WINTER) textures[2] = frost()
    }

    private fun buffer(i: Int, data: FloatArray) {
        val bytes = data.size * 4
        val values = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
        values.put(data).rewind()
        glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
        glBufferData(GL_ARRAY_BUFFER, bytes, values, GL_STATIC_DRAW)
    }

    private fun instances(): FloatArray {
        val random = Random(intArrayOf(29, 41, 19, 53)[season.ordinal])
        fun r() = random.nextFloat()
        val rows = Array(count) { i ->
            when (season) {
                Season.SPRING -> if (i < 96) {
                    val y = if (i < 60) .46f + .54f * r().pow(.8f) else r().pow(.72f)
                    val d = when {
                        i < 3 -> .34f + .12f * r()
                        i < 34 -> .9f + 1.7f * r()
                        else -> 2.6f + 6 * r()
                    }
                    floatArrayOf((i * .618f + .2f * r()) % 1f, y, d, .0185f + .005f * r(), floor(8 * r()), r(), r(), r())
                } else floatArrayOf((i - 96 + .6f * r()) / 22, 0f, 0f, .0175f + .005f * r(),
                    8 + floor(8 * r()), r(), r(), r())
                Season.SUMMER -> floatArrayOf(r(), r(), if (i < 8) .7f + .5f * r() else 1.6f + 8 * r() * r(),
                    r(), r(), r(), r(), r())
                Season.AUTUMN -> {
                    val d = when {
                        i < 26 -> .55f + .75f * r()
                        i < 190 -> 1.3f + 3.2f * r()
                        else -> 4 + 18 * r()
                    }
                    floatArrayOf((2 * r() - 1) * d * .95f, -1.25f, -d, .040f + .014f * r(),
                        floor(4 * r()), 7.5f, r(), r())
                }
                Season.WINTER -> floatArrayOf(r(), r(), 1.2f + 9 * r() * r(), r(), r(), r(), r(), r())
            }
        }
        if (season == Season.AUTUMN) rows.sortBy { it[2] }
        return FloatArray(count * 8) { rows[it / 8][it % 8] }
    }

    fun seeds(shared: Bitmap?) {
        if (shared != null && textures[0] == 0) textures[0] = upload(shared)
        if (shared == null && textures[1] == 0) {
            val atlas = seedAtlas()
            textures[1] = upload(atlas)
            atlas.recycle()
        }
    }

    fun draw(scene: SceneId, look: DaylightLook, aspect: Float, tan: Float) {
        val additive = when (season) {
            Season.SPRING -> {
                val dry = (1 - 4 * look.raining - 3 * look.snowing).toFloat()
                if (dry <= 0 || (textures[0] == 0 && textures[1] == 0)) return
                val first = scene == SceneId.SPRING_1
                val d = if (first) 1.35f else 1.3f
                program.v3("uFrom", (if (first) .452f else .46f) * aspect * tan * d,
                    (if (first) .34f else .26f) * max(1f, aspect / 1.6f) * tan * d, d)
                program.v3("uSeedF", if (first) 1.1f else .62f, if (first) .0042f else .0014f, dry)
                program.tex("uTex", 0, if (textures[0] != 0) textures[0] else textures[1])
                false
            }
            Season.SUMMER -> {
                if (look.night > .98) return
                true
            }
            Season.AUTUMN -> {
                program.tex("uTex", 0, textures[0], GL_TEXTURE_2D_ARRAY)
                program.f("uBlurs", 3f)
                program.f("uFall", 1f)
                program.v3("uLeafA", .78f, .455f, .022f)
                program.v3("uLeafB", 1f, .735f, .08f)
                program.v3("uLeafC", .34f, .145f, .01f)
                program.f("uTrans", 1.15f)
                false
            }
            Season.WINTER -> {
                if (look.raining > .05 || look.snowing > .05) return
                true
            }
        }
        val dst = if (additive) GL_ONE else GL_ONE_MINUS_SRC_ALPHA
        glEnable(GL_BLEND)
        glBlendFuncSeparate(GL_ONE, dst, GL_ZERO, dst)
        glBindVertexArray(vao[0])
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count)
        glDisable(GL_BLEND)
    }

    fun release() {
        glDeleteBuffers(2, buffers, 0)
        glDeleteVertexArrays(1, vao, 0)
        glDeleteTextures(textures.size, textures, 0)
        program.release()
    }

    // Red encodes parachute filaments and green the darker achene.
    private fun seedAtlas(): Bitmap {
        val atlas = Bitmap.createBitmap(1536, 768, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rng = Random(29)
        repeat(8) { i ->
            canvas.save()
            canvas.translate((i % 4 + .5f) * 384, (i / 4 + .5f) * 384)
            canvas.rotate(rng.nextFloat() * 24 - 12)
            paint.color = Color.RED
            paint.strokeWidth = 2f
            canvas.drawLine(0f, -44f, 3f, 94f, paint)
            repeat(105) {
                val a = rng.nextFloat() * 2.7f - 1.35f
                val length = 74 + 63 * rng.nextFloat()
                paint.alpha = rng.nextInt(72, 214)
                paint.strokeWidth = .7f + rng.nextFloat() * 1.4f
                val x = sin(a) * length
                val y = -44f - cos(a) * length * (.38f + rng.nextFloat() * .5f)
                canvas.drawLine(0f, -44f, x, y, paint)
                canvas.drawLine(x, y, x + 5f, y - 4f, paint)
            }
            paint.color = Color.GREEN
            canvas.drawOval(-4f, 85f, 10f, 148f, paint)
            canvas.restore()
        }
        return atlas
    }

    private fun ginkgo() {
        val n = 256
        glGenTextures(1, textures, 0)
        glBindTexture(GL_TEXTURE_2D_ARRAY, textures[0])
        textureParams(GL_TEXTURE_2D_ARRAY, true)
        glTexStorage3D(GL_TEXTURE_2D_ARRAY, 9, GL_RGBA8, n, n, 12)
        val data = ByteBuffer.allocateDirect(n * n * 4)
        val pixels = IntArray(n * n)
        val image = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(image)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (variant in 0..3) {
            val rng = Random(intArrayOf(4, 11, 23, 37)[variant])
            val path = Path()
            val angle = 1.02f + .22f * rng.nextFloat()
            val notch = .10f + .30f * rng.nextFloat()
            path.moveTo(0f, 0f)
            path.quadTo(-.10f, -.20f, -sin(angle) * .92f, -cos(angle) * .92f - .1f)
            for (i in 0..26) {
                val u = i / 13f - 1
                val a = u * angle
                val w = .97f + .03f * sin(u * 17 + rng.nextFloat() * .6f) +
                    .018f * sin(u * 41) - notch * exp(-u * u * 90)
                path.lineTo(sin(a) * w, -cos(a) * w - .04f)
            }
            path.quadTo(.10f, -.20f, 0f, 0f)
            path.close()
            image.eraseColor(Color.TRANSPARENT)
            c.save()
            c.translate(n / 2f, n * .8f)
            c.scale(n * .56f, n * .56f)
            p.strokeWidth = .026f
            p.color = Color.rgb(0, 160, 0)
            c.drawLine(0f, 0f, .07f, .30f, p)
            c.clipPath(path)
            p.shader = RadialGradient(0f, 0f, 1.04f, intArrayOf(0xff009a00.toInt(), 0xff00d619.toInt(),
                0xff00f4ff.toInt()), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(-2f, -2f, 2f, 2f, p)
            p.shader = null
            p.strokeWidth = .0085f
            p.style = Paint.Style.STROKE
            repeat(74) {
                val a = (it / 73f * 2 - 1) * 1.2f
                p.color = if (it % 2 == 0) 0x4200ff44 else 0x42005a11
                path.reset()
                path.moveTo(0f, 0f)
                path.quadTo(sin(a * .6f) * .4f, -cos(a * .6f) * .4f, sin(a) * 1.1f, -cos(a) * 1.1f)
                c.drawPath(path, p)
            }
            p.style = Paint.Style.FILL
            c.restore()
            if (variant == 1) textures[1] = upload(image)
            image.getPixels(pixels, 0, n, 0, 0, n, n)
            val mask = IntArray(n * n) { pixels[it] ushr 24 }
            val light = IntArray(n * n) { ((pixels[it] shr 8) and 255) * mask[it] / 255 }
            val hue = IntArray(n * n) { (pixels[it] and 255) * mask[it] / 255 }
            for (level in 0..2) {
                val radius = intArrayOf(0, 4, 12)[level]
                val red = blur(mask, n, n, radius)
                val green = blur(light, n, n, radius)
                val blue = blur(hue, n, n, radius)
                data.clear()
                for (i in pixels.indices) {
                    data.put(red[i].toByte()).put(green[i].toByte()).put(blue[i].toByte()).put(-1)
                }
                data.flip()
                glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, 3 * variant + level, n, n, 1,
                    GL_RGBA, GL_UNSIGNED_BYTE, data)
            }
        }
        image.recycle()
        glGenerateMipmap(GL_TEXTURE_2D_ARRAY)
    }

    private fun frost(): Int {
        val w = 960
        val h = 600
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeCap = Paint.Cap.ROUND
            blendMode = BlendMode.PLUS
        }
        val random = Random(29)
        fun r() = random.nextFloat()
        fun feather(x: Float, y: Float, angle: Float, len: Float, width: Float, alpha: Float, depth: Int, bend: Float) {
            val steps = max(4, (len / 2.5f).roundToInt())
            var a = angle
            var px = x
            var py = y
            for (i in 0 until steps) {
                val u = i.toFloat() / steps
                a += bend / steps + (r() - .5f) * .025f
                val nx = px + cos(a) * len / steps
                val ny = py + sin(a) * len / steps
                paint.alpha = (alpha * (1 - .55f * u)).toInt()
                paint.strokeWidth = width * (1 - .8f * u)
                canvas.drawLine(px, py, nx, ny, paint)
                if (depth > 0 && i > 0) {
                    val size = len * (if (depth == 2) .34f else .30f) *
                        sin(PI.toFloat() * (.86f * u + .12f)).pow(.8f) * (.65f + r() * .5f)
                    val open = .80f + .16f * r()
                    for (side in -1..1 step 2) if (r() > .10f) {
                        feather(nx, ny, a + side * open, size, width * .55f, alpha * .72f, depth - 1, -side * .32f)
                    }
                }
                px = nx
                py = ny
            }
        }
        repeat(1566) { i ->
            val large = i >= 1500
            var u = if (large) r() * .16f else if (r() < .72f) r().pow(1.7f) * .34f else r()
            if (r() < .5f) u = 1 - u
            val k = abs(2 * u - 1).pow(3.2f)
            val side = i % 4
            val x = if (side < 2) w * u else if (side == 2) -3f else w + 3f
            val y = if (side >= 2) h * u else if (side == 0) -3f else h + 3f
            val a = when (side) { 0 -> 1.571f; 1 -> -1.571f; 2 -> 0f; else -> 3.142f }
            val length = if (large) 17 + 59 * k * (.45f + .55f * r()) else 3.5f + 23 * k * r() + 4.5f * r()
            feather(x, y, a + (r() - .5f) * 1.55f, length, if (large) .53f else .4f,
                51f, if (large) 2 else 1, (r() - .5f) * 1.6f)
        }
        val height = IntArray(w * h)
        image.getPixels(height, 0, w, 0, 0, w, h)
        image.recycle()
        for (i in height.indices) height[i] = height[i] ushr 24
        val soft = blur(height, w, h, 1)
        val wide = blur(height, w, h, 17)
        val data = ByteBuffer.allocateDirect(w * h * 4)
        fun pack(v: Float) = data.put(v.roundToInt().coerceIn(0, 255).toByte())
        for (i in height.indices) {
            val x = i % w
            val dx = soft[if (x < w - 1) i + 1 else i] - soft[if (x > 0) i - 1 else i]
            val dy = soft[min(i + w, soft.lastIndex)] - soft[max(i - w, 0)]
            pack(128 + dx * 1.6f)
            pack(128 - dy * 1.6f)
            pack(.8f * height[i] + .2f * soft[i] + .35f * wide[i])
            pack(2.6f * wide[i] + .4f * soft[i])
        }
        data.flip()
        glGenTextures(1, textures, 2)
        glBindTexture(GL_TEXTURE_2D, textures[2])
        textureParams(GL_TEXTURE_2D, true)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, data)
        glGenerateMipmap(GL_TEXTURE_2D)
        return textures[2]
    }

    private fun blur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        if (radius == 0) return src
        val tmp = IntArray(src.size)
        val dst = IntArray(src.size)
        fun pass(input: IntArray, output: IntArray, width: Int, height: Int) {
            for (y in 0 until height) {
                val row = y * width
                var sum = 0
                for (x in -radius..radius) sum += input[row + max(x, 0)]
                for (x in 0 until width) {
                    output[x * height + y] = sum / (radius * 2 + 1)
                    sum += input[row + min(width - 1, x + radius + 1)] - input[row + max(0, x - radius)]
                }
            }
        }
        pass(src, tmp, w, h)
        pass(tmp, dst, h, w)
        return dst
    }
}
