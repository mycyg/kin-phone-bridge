package dev.kinbridge.ui.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import dev.kinbridge.ui.scene.shaders.LivingSceneGlShaders as GLSL
import dev.kinbridge.ui.theme.*
import java.nio.ByteBuffer
import kotlin.math.*

@Composable
internal fun LivingSceneGlBackdrop(
    scene: SceneId, plates: ScenePlates?, look: DaylightLook, moon: MoonDisc,
    glass: GlassSceneState, clock: SceneFrameClock, colors: LivingGlassColors,
    mode: SurfaceMode, onFailure: () -> Unit,
) {
    val density = LocalDensity.current.density
    key(clock, glass) {
        AndroidView(
            factory = { SceneView(it, clock, glass, onFailure) },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.detachRenderer() },
            update = { it.configure(scene, plates, look, moon, colors, mode, density) },
        )
    }
}

private class SceneView(
    context: Context, val clock: SceneFrameClock, val glass: GlassSceneState, val failed: () -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener, SceneFrameClock.FrameListener {
    private var renderer: LivingSceneGlRenderer? = null
    private lateinit var config: ViewConfig

    init {
        isOpaque = true
        surfaceTextureListener = this
        glass.frameClock = clock
        clock.onFrame = this
        clock.onPause = { renderer?.pause() }
    }

    fun configure(
        scene: SceneId, plates: ScenePlates?, look: DaylightLook, moon: MoonDisc,
        colors: LivingGlassColors, mode: SurfaceMode, density: Float,
    ) {
        if (::config.isInitialized) {
            if (plates != null && plates.id != scene) return
            if (config.scene == scene && config.plates === plates && config.look == look && config.moon == moon &&
                config.colors == colors && config.mode == mode && config.density == density) return
        }
        config = ViewConfig(scene, plates, look, moon, colors, mode, density)
        clock.requestFrame()
    }

    override fun frame(seconds: Float, time: Long) {
        val worker = renderer ?: return
        if (!::config.isInitialized || width < 2 || height < 2) return
        clock.renderCost(worker.takeCost(), time)
        worker.submit(config, glass, clock, width, height, seconds, time)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val worker = LivingSceneGlRenderer(Surface(texture), { source, ready ->
            post {
                if (renderer === source) {
                    glass.isShaderRefracting = ready
                    if (!ready) failed()
                }
            }
        }, { picture -> post { glass.portrait = picture.asImageBitmap() } })
        renderer = worker
        worker.start()
        clock.requestFrame()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = clock.requestFrame()
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        renderer?.stopRendering()
        renderer = null
        glass.isShaderRefracting = false
        return true
    }

    fun detachRenderer() {
        if (clock.onFrame === this) {
            if (glass.frameClock === clock) glass.frameClock = null
            clock.onFrame = null
            clock.onPause = null
        }
        renderer?.stopRendering()
        renderer = null
        glass.isShaderRefracting = false
        surfaceTextureListener = null
    }
}

/** Her small bead shows the place: a square picture this many px wide, made anew this often. */
private const val PORTRAIT_SIDE = 224
private const val PORTRAIT_NANOS = 4_000_000_000L

/** While glass moves over it, the place itself changes this often; every frame in between goes to the glass. */
private const val WORLD_BEHIND_NANOS = 66_000_000L

/** Its light on the glass, and what the glass softens, may be this old. */
private const val SOFT_NANOS = 60_000_000L

/** How far around itself a pane still shades the place, dp. */
private const val PANE_REACH = 47f

private class ViewConfig(
    val scene: SceneId, val plates: ScenePlates?, val look: DaylightLook, val moon: MoonDisc,
    val colors: LivingGlassColors, val mode: SurfaceMode, val density: Float,
) {
    private fun linear(x: Float) = OklchColorMath.srgbToLinear(x.toDouble()).toFloat()
    private val r = linear(colors.depth.red)
    private val g = linear(colors.depth.green)
    private val b = linear(colors.depth.blue)
    private val y = max(.0001f, r * .2126f + g * .7152f + b * .0722f)
    val tint = floatArrayOf(min(2.4f, r / y), min(2.4f, g / y), min(2.4f, b / y))
    val phase = (acos((1.0 - 2.0 * moon.lit).coerceIn(-1.0, 1.0)) / (2 * PI)).toFloat()
    val weights = FloatArray(3).also { PlateMath.weights(look.sunPos.x.toFloat(), it) }
    val mist = scene.mist.copyOf()
    val low: Float
    val mid: Vec3
    init {
        val alt = look.solarAltitude ?: look.tunedAltDeg
        fun ss(a: Double, b: Double) = DaylightEngine.smoothstep(a, b, alt)
        val winter = scene == SceneId.WINTER_1
        val k = ss(-14.0, -4.0) * (1 - if (winter) ss(6.0, 16.0) else ss(15.0, 36.0))
        low = (k * (1 - look.dust)).toFloat()
        val m = look.horizon.mixedWith(look.zenith, .5)
        val lum = .2126 * m.x + .7152 * m.y + .0722 * m.z
        mid = m.mixedWith(Vec3(1.42, .84, 1.26) * lum, .82 * low * (1 - min(1.0, look.cloud * 1.3)))
        val dawn = if ((look.localHour ?: (look.sunPos.x * 24)) < 12) ss(-12.0, -4.0) * (1 - ss(7.0, 19.0)) else 0.0
        val weather = look.weather
        val lying = max(dawn, .3 * ss(-3.0, -10.0)) *
            (1 - DaylightEngine.smoothstep(0.0, .25, look.raining)) *
            (1 - DaylightEngine.smoothstep(0.0, .2, weather?.snow?.toDouble() ?: look.snowing)) *
            (1 - look.dust) * (1 - DaylightEngine.smoothstep(.25, .6, weather?.wind?.toDouble() ?: .2)) +
            .55 * (weather?.fog ?: 0f)
        mist[0] *= lying.toFloat()
    }
}

// Two reusable slots. The UI overwrites only the pending slot if the GPU falls behind.
private class Frame {
    lateinit var config: ViewConfig
    val rects = FloatArray(36)
    val radii = FloatArray(9)
    val bodies = FloatArray(27)
    val cards = FloatArray(36)
    var count = 0
    var width = 0
    var height = 0
    var scale = .65f
    var beadX = 0f
    var beadY = 0f
    var radius = 0f
    var there = 1f
    var open = 0f
    var seconds = 0f
    var time = 0L
    var still = false
    var reading = false
    var hurried = false
}

private class LivingSceneGlRenderer(
    private val window: Surface, val status: (LivingSceneGlRenderer, Boolean) -> Unit, val portrait: (Bitmap) -> Unit,
) : Thread("LivingGlass-ES3") {
    private val lock = Object()
    private var pending = Frame()
    private var drawing = Frame()
    private var queued = false
    @Volatile private var closed = false
    @Volatile private var cost = 0L

    fun takeCost(): Long = cost.also { cost = 0L }
    fun pause() = synchronized(lock) { queued = false }
    fun stopRendering() = synchronized(lock) {
        closed = true
        lock.notifyAll()
    }

    fun submit(
        cfg: ViewConfig, glass: GlassSceneState, clock: SceneFrameClock, w: Int, h: Int, t: Float, stamp: Long,
    ) = synchronized(lock) {
        if (closed) return@synchronized
        with(pending) {
            config = cfg
            width = w
            height = h
            scale = if (clock.isUnderPressure) .5f else .65f
            count = if (cfg.mode == SurfaceMode.SOLID) 0 else glass.writePanes(scale, rects, radii, bodies)
            val spot = glass.bead
            beadX = if (spot == null) w * scale * .5f else (spot.x - glass.origin.x) * scale
            beadY = if (spot == null) h * scale * .5f else (spot.y - glass.origin.y) * scale
            radius = (spot?.radius ?: 0f) * scale
            there = glass.beadStrength.get().coerceIn(0f, 1f)
            open = glass.beadOpen.get().coerceIn(0f, 1f)
            seconds = t
            time = stamp
            still = clock.isReducedMotion || clock.cadence == SceneCadence.STILL
            reading = glass.isBehindAPage
            hurried = clock.intervalNanos(stamp) == 0L
        }
        queued = true
        lock.notify()
    }

    private fun next(): Boolean = synchronized(lock) {
        while (!closed && !queued) lock.wait()
        if (closed) return@synchronized false
        val spare = drawing
        drawing = pending
        pending = spare
        queued = false
        true
    }

    override fun run() {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        var context = EGL_NO_CONTEXT
        var surface = EGL_NO_SURFACE
        var pipeline: Pipeline? = null
        try {
            val version = IntArray(2)
            check(eglInitialize(display, version, 0, version, 1))
            val attrs = intArrayOf(EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE)
            val configs = arrayOfNulls<EGLConfig>(1)
            check(eglChooseConfig(display, attrs, 0, configs, 0, 1, IntArray(1), 0))
            val config = checkNotNull(configs[0])
            context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
            check(context != EGL_NO_CONTEXT)
            surface = eglCreateWindowSurface(display, config, window, intArrayOf(EGL_NONE), 0)
            check(surface != EGL_NO_SURFACE && eglMakeCurrent(display, surface, surface, context))
            pipeline = Pipeline(portrait)
            var first = true
            while (next()) {
                val start = System.nanoTime()
                pipeline.draw(drawing)
                if (closed) break
                check(eglSwapBuffers(display, surface))
                cost = System.nanoTime() - start
                if (first) {
                    first = false
                    status(this, true)
                }
            }
        } catch (error: RuntimeException) {
            if (!closed) {
                Log.e("LivingGlass", "ES3 failed, EGL error ${eglGetError()}", error)
                status(this, false)
            }
        } finally {
            pipeline?.release()
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface)
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            eglReleaseThread()
            eglTerminate(display)
            window.release()
        }
    }
}

internal class GlProgram(vertex: String, fragment: String) {
    val id = glCreateProgram()
    private val locations = HashMap<String, Int>()
    init {
        attach(GL_VERTEX_SHADER, vertex)
        attach(GL_FRAGMENT_SHADER, fragment)
        glLinkProgram(id)
        val result = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, result, 0)
        check(result[0] != 0) { glGetProgramInfoLog(id) }
        glGetProgramiv(id, GL_ACTIVE_UNIFORMS, result, 0)
        for (i in 0 until result[0]) {
            val name = glGetActiveUniform(id, i, IntArray(1), 0, IntArray(1), 0)
            locations[name.removeSuffix("[0]")] = glGetUniformLocation(id, name)
        }
    }

    private fun attach(type: Int, source: String) {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        val result = IntArray(1)
        glGetShaderiv(shader, GL_COMPILE_STATUS, result, 0)
        check(result[0] != 0) { glGetShaderInfoLog(shader) }
        glAttachShader(id, shader)
        glDeleteShader(shader)
    }

    fun use() = glUseProgram(id)
    fun loc(name: String) = locations[name] ?: -1
    fun f(name: String, x: Float) = glUniform1f(loc(name), x)
    fun f(name: String, x: Double) = f(name, x.toFloat())
    fun v2(name: String, x: Float, y: Float) = glUniform2f(loc(name), x, y)
    fun v3(name: String, v: Vec3) = v3(name, v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
    fun v3(name: String, x: Float, y: Float, z: Float) = glUniform3f(loc(name), x, y, z)
    fun v4(name: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(loc(name), x, y, z, w)
    fun tex(name: String, unit: Int, texture: Int, target: Int = GL_TEXTURE_2D) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(target, texture)
        glUniform1i(loc(name), unit)
    }
    fun release() = glDeleteProgram(id)
}

internal fun textureParams(target: Int, mip: Boolean) {
    glTexParameteri(target, GL_TEXTURE_MIN_FILTER, if (mip) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
}

internal fun upload(bitmap: Bitmap, mip: Boolean = true): Int {
    val id = IntArray(1)
    glGenTextures(1, id, 0)
    glBindTexture(GL_TEXTURE_2D, id[0])
    textureParams(GL_TEXTURE_2D, mip)
    val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
        checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false))
    } else bitmap
    GLUtils.texImage2D(GL_TEXTURE_2D, 0, readable, 0)
    if (readable !== bitmap) readable.recycle()
    if (mip) glGenerateMipmap(GL_TEXTURE_2D)
    check(glGetError() == GL_NO_ERROR) { "Plate texture upload failed" }
    return id[0]
}

private class Target(val width: Int, val height: Int, format: Int) {
    private val ids = IntArray(2)
    val texture get() = ids[0]
    val fbo get() = ids[1]
    val complete: Boolean
    init {
        glGenTextures(1, ids, 0)
        glBindTexture(GL_TEXTURE_2D, texture)
        textureParams(GL_TEXTURE_2D, false)
        glTexStorage2D(GL_TEXTURE_2D, 1, format, width, height)
        glGenFramebuffers(1, ids, 1)
        bind()
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
        complete = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE && glGetError() == GL_NO_ERROR
    }
    fun bind() {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, width, height)
    }
    fun release() {
        glDeleteFramebuffers(1, ids, 1)
        glDeleteTextures(1, ids, 0)
    }
}

private class Targets(w: Int, h: Int) {
    val scene: Target
    val down: Array<Target>
    val up: Array<Target>
    val rays: Target
    val shafts: Target
    var result = Target(w, h, GL_RGBA8)
    var previous = Target(w, h, GL_RGBA8)
    init {
        val ext = glGetString(GL_EXTENSIONS).orEmpty()
        var format = GL_RGBA8
        if ("GL_EXT_color_buffer_float" in ext || "GL_EXT_color_buffer_half_float" in ext) {
            val probe = Target(4, 4, GL_RGBA16F)
            if (probe.complete) format = GL_RGBA16F
            probe.release()
            glGetError()
        }
        fun level(shift: Int): Target {
            val x = max(1, w shr shift)
            val y = max(1, h shr shift)
            var target = Target(x, y, format)
            if (!target.complete && format == GL_RGBA16F) {
                target.release()
                glGetError()
                format = GL_RGBA8
                target = Target(x, y, format)
            }
            check(target.complete) { "Incomplete scene framebuffer" }
            return target
        }
        check(result.complete && previous.complete)
        scene = level(0)
        down = Array(6) { level(it + 1) }
        up = Array(5) { level(it + 1) }
        rays = level(1)
        shafts = level(1)
    }

    fun release() {
        scene.release()
        for (t in down) t.release()
        for (t in up) t.release()
        rays.release()
        shafts.release()
        result.release()
        previous.release()
    }
}

/** The picture falls into parts, and each is drawn by a program that can do no more than that part needs. */
private enum class Part(val rest: List<String>) {
    BARE(listOf("uN 0", "uBeadOn 0.")), HER(listOf("uN 0")), GLASS(listOf("uBeadOn 0.")), BOTH(emptyList())
}

/**
 * The glass pass, one program for each weather and part. A new one takes the phone a moment to translate,
 * so they are made one by one while nothing moves; until then the general program does it all.
 */
private class GlassPrograms {
    private val general = GlProgram(GLSL.FULL, GLSL.comp())
    private val made = HashMap<Pair<List<String>, Part>, GlProgram>()

    /** What this weather does not have in this season. */
    private fun rest(look: DaylightLook, season: Season): List<String> = buildList {
        if (look.raining <= 0.0) add("uRain 0.")
        // Lightning comes and goes within a storm; a program each time would be too much.
        if (look.raining <= 0.0 && look.bolt <= 0.0) add("uBolt 0.")
        if (look.snowing <= 0.0) add("uSnow 0.")
        if (look.hail <= 0.0) add("uHail 0.")
        if (look.glaze <= 0.0) add("uGlaze 0.")
        if (look.cap <= 0.0) add("uCap 0.")
        if (look.mist <= 0.0) add("uMist 0.")
        if (look.haze <= 0.0) add("uHaze 0.")
        if (look.drops <= 0.0) add("uDrops 0.")
        if (look.dust <= 0.0) add("uDust 0.")
        // In summer the evening brings them, and somebody may turn the ring from noon into the night.
        if (season != Season.SUMMER) add("uFly 0.")
    }

    fun of(look: DaylightLook, season: Season, part: Part): GlProgram = made[rest(look, season) to part] ?: general

    /** Makes at most one that is still missing. */
    fun prepare(look: DaylightLook, season: Season) {
        val rest = rest(look, season)
        val part = Part.entries.find { (rest to it) !in made } ?: return
        if (made.size >= MOST) {
            for (program in made.values) program.release()
            made.clear()
        }
        made[rest to part] = GlProgram(GLSL.FULL, GLSL.comp(rest + part.rest))
    }

    fun release() {
        general.release()
        for (program in made.values) program.release()
    }

    private companion object {
        /** Four parts for each of six weathers. */
        const val MOST = 24
    }
}

/** Which rectangles of the picture belong to which [Part]. Cells of a grid are looked at and joined to stripes. */
private class Parts {
    private val areas = Part.entries.associateWith { ArrayList<Rect>() }
    private val open = arrayOfNulls<Rect>(COLUMNS)
    private val kinds = Array(COLUMNS) { Part.BARE }

    fun of(part: Part): List<Rect> = areas.getValue(part)

    /** [her]: how far around her middle she is to be seen, 0 without her. [around]: the same for the edge of a pane. */
    fun divide(w: Int, h: Int, frame: Frame, her: Float, around: Float) {
        for (list in areas.values) list.clear()
        open.fill(null)
        for (row in 0 until ROWS) {
            val top = h * row / ROWS
            val bottom = h * (row + 1) / ROWS
            for (column in 0 until COLUMNS) {
                val left = w * column / COLUMNS
                val right = w * (column + 1) / COLUMNS
                val isHers = her > 0f && right > frame.beadX - her && left < frame.beadX + her && bottom > frame.beadY - her && top < frame.beadY + her
                val isGlass = (0 until frame.count).any { i ->
                    val x = frame.rects[i * 4]
                    val y = frame.rects[i * 4 + 1]
                    val a = frame.rects[i * 4 + 2] + around
                    val b = frame.rects[i * 4 + 3] + around
                    right > x - a && left < x + a && bottom > y - b && top < y + b
                }
                kinds[column] = if (isHers && isGlass) Part.BOTH else if (isHers) Part.HER else if (isGlass) Part.GLASS else Part.BARE
            }
            var column = 0
            while (column < COLUMNS) {
                val from = column
                val kind = kinds[from]
                while (column < COLUMNS && kinds[column] == kind) column++
                val left = w * from / COLUMNS
                val right = w * column / COLUMNS
                val above = open[from]
                // The same stripe as in the row above only grows.
                if (above != null && above.right == right && above.bottom == top && above in areas.getValue(kind)) above.bottom = bottom
                else areas.getValue(kind) += Rect(left, top, right, bottom).also { open[from] = it }
            }
        }
    }

    private companion object {
        const val COLUMNS = 12
        const val ROWS = 26
    }
}

private class Pipeline(private val portrait: (Bitmap) -> Unit) {
    private val vao = IntArray(1).also { glGenVertexArrays(1, it, 0) }
    private val blank = IntArray(1).also {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        it[0] = upload(pixel, false)
        pixel.recycle()
    }
    private val down = GlProgram(GLSL.FULL, GLSL.DOWN)
    private val up = GlProgram(GLSL.FULL, GLSL.UP)
    private val rays = GlProgram(GLSL.FULL, GLSL.RAYS)
    private val glass = GlassPrograms()
    private val parts = Parts()
    private val platePrograms = arrayOfNulls<GlProgram>(SceneId.entries.size)
    private val particles = arrayOfNulls<SeasonParticles>(Season.entries.size)
    private val layers = IntArray(PlateLayer.entries.size)
    private val cam = FloatArray(9)
    private val vp = FloatArray(16)
    private var targets: Targets? = null
    private var active: ScenePlates? = null
    private var shown: SceneId? = null
    private var changed = 0L
    private var w = 0
    private var h = 0
    private var aspect = 1f
    private var tangent = 1f
    private var aim = 0f
    private var soft = 0f
    private var softAt = 0L
    private var portraitTarget: Target? = null
    private var portraitAt = 0L
    private var pictured: SceneId? = null
    private var worldOf: ViewConfig? = null
    private var worldAt = 0L
    private var softenedAt = 0L
    private val lay = FloatArray(49)

    private fun triangle() {
        glBindVertexArray(vao[0])
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    fun draw(frame: Frame) {
        val cfg = frame.config
        val plates = cfg.plates?.takeUnless { it.isRecycled }
        val id = plates?.id ?: cfg.scene
        val x = max(2, (frame.width * frame.scale).roundToInt())
        val y = max(2, (frame.height * frame.scale).roundToInt())
        if (x != w || y != h) {
            targets?.release()
            w = x
            h = y
            targets = Targets(w, h)
            worldOf = null
            shown = null
            changed = 0L
        }
        val t = checkNotNull(targets)
        val plate = platePrograms[id.ordinal] ?: GlProgram(GLSL.FULL, GLSL.plate(id)).also {
            platePrograms[id.ordinal] = it
        }
        val fx = particles[id.season.ordinal] ?: SeasonParticles(id.season).also { particles[id.season.ordinal] = it }
        if (active !== plates || shown != id) {
            // The last composited framebuffer is the outgoing scene, including interrupted fades.
            if (shown != null && !frame.still) {
                val spare = t.previous
                t.previous = t.result
                t.result = spare
                changed = frame.time
            } else changed = 0L
            glDeleteTextures(layers.size, layers, 0)
            layers.fill(0)
            if (plates != null) {
                for (i in layers.indices) {
                    val layer = PlateLayer.entries[i]
                    val bitmap = plates[layer] ?: continue
                    layers[i] = upload(bitmap, layer != PlateLayer.DATA)
                }
                if (id.season == Season.SPRING) fx.seeds(plates.seeds)
            }
            active = plates
            shown = id
            worldOf = null
        }
        val fade = if (changed == 0L || frame.still) 0f else
            (1f - (frame.time - changed) / (CROSSFADE_MS * 1_000_000f)).coerceIn(0f, 1f)
        camera(id)
        val l = cfg.look
        val isCarried = moves(frame) || frame.hurried
        if (worldOf !== cfg || !isCarried || frame.time - worldAt >= WORLD_BEHIND_NANOS) {
            val isNew = worldOf == null
            worldOf = cfg
            worldAt = frame.time
            world(t, frame, id, plate, fx)
            if (isNew || frame.time - softenedAt >= SOFT_NANOS) {
                softenedAt = frame.time
                pyramid(t, l)
            }
        }
        // Not while the place is being exchanged, and not before its plates are there.
        if (plates != null && fade == 0f && (portraitAt == 0L || pictured != id || frame.time - portraitAt > PORTRAIT_NANOS)) {
            portraitAt = frame.time
            pictured = id
            composite(t, frame, id, fx, fade, isBare = true)
            takePortrait(t.result)
        }
        composite(t, frame, id, fx, fade)
        if (!isCarried) glass.prepare(l, id.season)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, t.result.fbo)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
        glBlitFramebuffer(0, 0, w, h, 0, 0, frame.width, frame.height, GL_COLOR_BUFFER_BIT, GL_LINEAR)
        val error = glGetError()
        check(error == GL_NO_ERROR) { "GL frame failed: $error" }
    }

    /** The place with everything that lives in it, but without the glass. This is most of the work of a frame. */
    private fun world(t: Targets, frame: Frame, id: SceneId, plate: GlProgram, fx: SeasonParticles) {
        val cfg = frame.config
        val l = cfg.look
        t.scene.bind()
        plate.common(frame, id)
        for (i in layers.indices) {
            plate.tex(PlateLayer.entries[i].uniform, i, if (layers[i] != 0) layers[i] else blank[0])
        }
        glUniform3fv(plate.loc("uPW"), 1, cfg.weights, 0)
        glUniform4fv(plate.loc("uMist"), 1, cfg.mist, 0)
        plate.v3("uLight", id.sun, id.sky, id.clear)
        plate.f("uLow", cfg.low)
        plate.v3("uMid", cfg.mid)
        plate.f("uHalo", l.halo)
        plate.f("uWhite", l.snowing)
        plate.f("uLit", max(l.gloom, (l.lamp - .2) / .8) * (.96 + .04 * sin(frame.seconds * 1.1)))
        triangle()
        fx.program.common(frame, id)
        fx.draw(id, l, aspect, tangent)
    }

    /** Whether a pane, or she, has moved or faded since the last frame. */
    private fun moves(frame: Frame): Boolean {
        var isOther = false
        fun put(at: Int, value: Float, much: Float) {
            if (abs(lay[at] - value) > much) isOther = true
            lay[at] = value
        }
        for (i in 0 until frame.count * 4) put(i, frame.rects[i], .2f)
        for (i in 0 until frame.count) put(36 + i, frame.bodies[i * 3 + 2], .004f)
        put(45, frame.beadX, .2f)
        put(46, frame.beadY, .2f)
        put(47, frame.radius, .2f)
        put(48, frame.count.toFloat(), .5f)
        return isOther
    }

    private fun camera(id: SceneId) {
        aspect = w.toFloat() / h
        tangent = tan(id.fov * PI / 360).toFloat()
        aim = PlateMath.aim(id.aimX, aspect)
        val shift = aim * 3.2f / aspect
        val s = sin(id.pitch * PI / 180).toFloat()
        val c = cos(id.pitch * PI / 180).toFloat()
        cam[0] = 1f
        cam[4] = c
        cam[5] = s
        cam[7] = s
        cam[8] = -c
        val a = 600.05f / 599.95f
        vp[0] = 1f / (aspect * tangent)
        vp[4] = -shift * s
        vp[5] = c / tangent
        vp[6] = a * s
        vp[7] = s
        vp[8] = shift * c
        vp[9] = s / tangent
        vp[10] = -a * c
        vp[11] = -c
        vp[14] = -60f / 599.95f
    }

    private fun GlProgram.dir(name: String, x: Float, y: Float) {
        val dx = ((2f * x - 1f) * aspect + aim * 3.2f) * tangent
        val dy = cam[5] + (1f - 2f * y) * tangent * cam[4]
        val dz = -cam[4] + (1f - 2f * y) * tangent * cam[5]
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        v3(name, dx / len, dy / len, dz / len)
    }

    private fun GlProgram.common(frame: Frame, id: SceneId) {
        use()
        val cfg = frame.config
        val l = cfg.look
        val moon = cfg.moon
        v2("uRes", w.toFloat(), h.toFloat())
        glUniformMatrix3fv(loc("uCam"), 1, false, cam, 0)
        glUniformMatrix4fv(loc("uVP"), 1, false, vp, 0)
        f("uT", frame.seconds)
        f("uTan", tangent)
        f("uF", h * .5f / tangent)
        f("uAim", aim)
        f("uGrad", if (id == SceneId.WINTER_1) id.grad + (3.1f - id.grad) * nightMix(l) else id.grad)
        f("uFocus", id.focus)
        f("uAper", id.aperture)
        f("uFogK", l.fogK ?: id.base.fogK ?: 0.0)
        f("uWind", l.wind)
        f("uNight", l.night)
        f("uCloud", l.cloud)
        f("uStars", l.stars)
        v3("uZen", l.zenith)
        v3("uHor", l.horizon)
        v3("uAmb", l.ambient)
        v3("uGlow", l.glow)
        v3("uSunC", l.sunColour)
        dir("uSun", l.sunPos.x.toFloat(), l.sunPos.y.toFloat())
        dir("uMoon", moon.x, moon.y)
        f("uMoonPh", cfg.phase)
        f("uMoonOn", moon.visibility)
        f("uMoonLean", moon.leanRad)
    }

    /** How far the place has gone out of focus behind a page. It takes a moment to come and to go. */
    private fun softness(frame: Frame): Float {
        val aim = if (frame.reading) 1f else 0f
        val elapsed = (frame.time - softAt) / 1e6f
        softAt = frame.time
        soft = if (frame.still || elapsed !in 0f..400f) aim else soft + (aim - soft) * (1f - .84f.pow(elapsed / 33f))
        if (abs(aim - soft) < .004f) soft = aim
        return soft
    }

    private fun nightMix(l: DaylightLook) =
        l.solarAltitude?.let { DaylightEngine.smoothstep(-5.0, -11.0, it) }?.toFloat() ?: l.night.toFloat()

    private fun pyramid(t: Targets, look: DaylightLook) {
        var src = t.scene
        down.use()
        for (d in t.down) {
            d.bind()
            down.tex("uA", 0, src.texture)
            down.v2("uTx", 1f / src.width, 1f / src.height)
            triangle()
            src = d
        }
        up.use()
        up.f("uMix", .62f)
        for (i in 4 downTo 0) {
            t.up[i].bind()
            up.tex("uA", 0, src.texture)
            up.tex("uB", 1, t.down[i].texture)
            up.v2("uTx", 1f / src.width, 1f / src.height)
            triangle()
            src = t.up[i]
        }
        // Bloom now only needs up[0]. Reuse the other targets to prefilter the
        // glass pyramid once instead of nine taps per channel per refracted ray.
        up.f("uMix", 1f)
        for (i in 1..4) {
            val input = t.down[i]
            t.up[i].bind()
            up.tex("uA", 0, input.texture)
            up.tex("uB", 1, input.texture)
            up.v2("uTx", 1f / input.width, 1f / input.height)
            triangle()
        }
        val ray = look.rays ?: return
        t.rays.bind()
        rays.use()
        rays.tex("uA", 0, t.scene.texture)
        rays.v2("uRes", w.toFloat(), h.toFloat())
        rays.v2("uRayC", look.sunPos.x.toFloat() * 2 - 1, 1 - look.sunPos.y.toFloat() * 2)
        rays.v4("uRay", ray.x.toFloat(), ray.y.toFloat(), ray.spread.toFloat(), ray.strength.toFloat())
        triangle()
        t.shafts.bind()
        up.use()
        up.tex("uA", 0, t.rays.texture)
        up.tex("uB", 1, t.rays.texture)
        up.v2("uTx", 1.6f / t.rays.width, 1.6f / t.rays.height)
        up.f("uMix", 1f)
        triangle()
    }

    /** The middle of the place in a square. It comes back upside down, as a glass ball shows it. */
    private fun takePortrait(from: Target) {
        val small = portraitTarget ?: Target(PORTRAIT_SIDE, PORTRAIT_SIDE, GL_RGBA8).also { portraitTarget = it }
        val side = (min(w, h) * .92f).toInt()
        val left = (w - side) / 2
        val low = (h - side) / 2
        glBindFramebuffer(GL_READ_FRAMEBUFFER, from.fbo)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, small.fbo)
        glBlitFramebuffer(left, low, left + side, low + side, 0, 0, small.width, small.height, GL_COLOR_BUFFER_BIT, GL_LINEAR)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, small.fbo)
        val pixels = ByteBuffer.allocateDirect(small.width * small.height * 4)
        glReadPixels(0, 0, small.width, small.height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        portrait(Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(pixels) })
    }

    /** [isBare]: the place alone, sharp, without her and without glass over it. */
    private fun composite(
        t: Targets, frame: Frame, id: SceneId, fx: SeasonParticles, fade: Float, isBare: Boolean = false,
    ) {
        t.result.bind()
        val l = frame.config.look
        val softness = if (isBare) 0f else softness(frame)
        if (isBare) {
            glass.of(l, id.season, Part.BARE).glassOf(t, frame, id, fx, fade, true, softness)
            return triangle()
        }
        layOut(frame)
        val isHer = frame.radius > .5f && frame.there > .01f
        // Her lamp lights the place far around her at night.
        val reach = frame.radius * if (l.lamp > 0.0 && l.night > 0.0) 4.4f else 2.2f
        parts.divide(w, h, frame, if (isHer) reach else 0f, PANE_REACH * frame.config.density * frame.scale)
        glEnable(GL_SCISSOR_TEST)
        for (part in Part.entries) {
            val areas = parts.of(part)
            if (areas.isEmpty()) continue
            glass.of(l, id.season, part).glassOf(t, frame, id, fx, fade, false, softness)
            for (area in areas) {
                glScissor(area.left, h - area.bottom, area.width(), area.height())
                triangle()
            }
        }
        glDisable(GL_SCISSOR_TEST)
    }

    /** From corner and size to middle and half of the size, as the shader wants them. */
    private fun layOut(frame: Frame) {
        val rect = frame.rects
        for (i in 0 until frame.count) {
            val j = i * 4
            rect[j + 2] *= .5f
            rect[j + 3] *= .5f
            rect[j] += rect[j + 2]
            rect[j + 1] += rect[j + 3]
            frame.cards[j] = min(frame.radii[i], min(rect[j + 2], rect[j + 3]))
            val isFrosted = frame.config.mode == SurfaceMode.FROSTED
            val density = frame.bodies[i * 3]
            frame.cards[j + 1] = if (isFrosted && density >= 0f) density + .26f else density
            frame.cards[j + 2] = frame.bodies[i * 3 + 1] + if (isFrosted) .8f else 0f
            frame.cards[j + 3] = frame.bodies[i * 3 + 2]
        }
    }

    /** Everything the glass pass has to know. */
    private fun GlProgram.glassOf(
        t: Targets, frame: Frame, id: SceneId, fx: SeasonParticles, fade: Float, isBare: Boolean, softness: Float,
    ) {
        val cfg = frame.config
        val l = cfg.look
        val winter = id == SceneId.WINTER_1
        val spring = id.season == Season.SPRING
        val night = if (winter) nightMix(l) else 0f
        common(frame, id)
        tex("uS", 0, t.scene.texture)
        tex("uBloom", 1, t.up[0].texture)
        tex("uL1", 2, t.down[0].texture)
        tex("uL2", 3, t.up[1].texture)
        tex("uL3", 4, t.up[2].texture)
        tex("uL4", 5, t.up[3].texture)
        tex("uL5", 6, t.up[4].texture)
        tex("uRaysT", 7, if (l.rays != null) t.shafts.texture else blank[0])
        tex("uPane", 8, if (winter) fx.pane else blank[0])
        tex("uLeaf", 9, if (id.season == Season.AUTUMN) fx.leaf else blank[0])
        tex("uPrev", 10, t.previous.texture)
        f("uScale", frame.scale)
        f("uPx", cfg.density * frame.scale)
        f("uFade", fade)
        f("uLose", fade * fade)
        f("uRead", softness)
        f("uExpo", l.exposure)
        f("uBloomK", id.bloom - .01f * night)
        f("uSat", l.saturation)
        f("uVig", id.vignette + .05f * night)
        v3("uGain", id.gain)
        v3("uLift", id.lift)
        f("uNightTint", l.nightTint)
        f("uShade", l.shade)
        v4("uShadeBox", w * .5f, h * (if (spring) .61f else .60f),
            w * (if (spring) .2f else if (winter) .17f else .19f), h * (if (spring) .11f else .13f))
        f("uRain", l.raining)
        f("uHail", l.hail)
        f("uSnow", l.snowing)
        f("uGlaze", l.glaze)
        f("uCap", l.cap)
        f("uMist", l.mist)
        f("uHaze", l.haze)
        f("uDrops", l.drops)
        f("uDust", l.dust)
        f("uBolt", l.bolt)
        f("uFly", l.fireflies)
        f("uPaneK", if (winter) .85f else 0f)
        v2("uKeyPx", l.sunPos.x.toFloat() * w, l.sunPos.y.toFloat() * h)
        v2("uDiscPx", frame.beadX, frame.beadY)
        dir("uHer", frame.beadX / w, frame.beadY / h)
        f("uBeadOn", if (frame.radius > .5f && frame.there > .01f && !isBare) 1f else 0f)
        v4("uBead", frame.beadX, frame.beadY, frame.radius, frame.there)
        f("uBeadOpen", frame.open)
        f("uBeadCap", if (winter) .145f else if (spring) .158f else .17f)
        f("uLamp", l.lamp * if (winter) .3 else 1.0)
        v3("uSmoke", l.smoke)
        glUniform3fv(loc("uTint"), 1, cfg.tint, 0)
        f("uTintK", if (spring) .74f else .36f)
        when (id.season) {
            Season.SPRING -> {
                v3("uRose", 1f, .4f, .45f)
                v4("uBm", 1.33f, .40f, 0f, .012f)
                v4("uBx", 0f, .12f, 0f, .95f)
                v3("uBabs", .05f, .05f, .02f)
                f("uGlassSat", 1f)
                f("uRimSoft", 3.4f)
                f("uBeadSoft", 1.25f)
            }
            Season.SUMMER -> {
                v3("uRose", .8f, 1f, .34f)
                v4("uBm", 1.33f, .42f, 0f, .035f)
                v4("uBx", 0f, .1f, 0f, .8f)
                v3("uBabs", .1f, .02f, .06f)
                f("uGlassSat", .92f)
                f("uRimSoft", 2.2f)
                f("uBeadSoft", 1.25f)
            }
            Season.AUTUMN -> {
                v3("uRose", 1f, .52f, .12f)
                v4("uBm", 1.54f, .34f, 0f, .006f)
                v4("uBx", 0f, .55f, 1f, .70f)
                v3("uBabs", .08f, .74f, 2.1f)
                f("uGlassSat", .74f)
                f("uRimSoft", .7f)
                f("uBeadSoft", 0f)
            }
            Season.WINTER -> {
                v3("uRose", 1f, .44f, .235f)
                v4("uBm", 1.31f, .5f, .5f, .015f)
                v4("uBx", .45f + .05f * night, .7f + .1f * night, 0f, 1.1f + .4f * night)
                v3("uBabs", .5f, .14f, .06f)
                f("uGlassSat", 1.12f)
                f("uRimSoft", .7f)
                f("uBeadSoft", .5f)
            }
        }
        val count = if (isBare) 0 else frame.count
        glUniform1i(loc("uN"), count)
        if (count == 0) return
        glUniform4fv(loc("uRect"), count, frame.rects, 0)
        glUniform4fv(loc("uCard"), count, frame.cards, 0)
    }

    fun release() {
        targets?.release()
        portraitTarget?.release()
        glDeleteVertexArrays(1, vao, 0)
        glDeleteTextures(1, blank, 0)
        glDeleteTextures(layers.size, layers, 0)
        for (p in platePrograms) p?.release()
        for (fx in particles) fx?.release()
        down.release()
        up.release()
        rays.release()
        glass.release()
    }
}
