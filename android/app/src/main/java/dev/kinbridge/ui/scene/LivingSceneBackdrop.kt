package dev.kinbridge.ui.scene

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.computeRimAngleDeg
import dev.kinbridge.ui.scene.shaders.GlassCompositeAgsl
import dev.kinbridge.ui.scene.shaders.ScenePlateAgsl
import dev.kinbridge.ui.theme.DaylightLook
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.LocalSurfaceMode
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.SurfaceMode
import dev.kinbridge.ui.theme.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The moon as it hangs in the picture.
 *
 * @property x 0..1 across, [y] 0..1 down.
 * @property lit the lit part of the disc, 0..1.
 * @property leanRad which way that part leans: from straight up, towards the left.
 * @property visibility 0 when it is down.
 */
@Immutable
data class MoonDisc(
    val x: Float,
    val y: Float,
    val lit: Float,
    val leanRad: Float,
    val visibility: Float,
) {
    companion object {
        val Hidden: MoonDisc = MoonDisc(x = 0.5f, y = 1.2f, lit = 0f, leanRad = 0f, visibility = 0f)
    }
}

/**
 * One pane of glass over the scene, in px of the composition root.
 *
 * @property edge for a veil: over how many px it grows dense, from its upper edge down.
 * @property speed how fast it moved down when it was last seen, at [movedAt], in px a second.
 */
@Immutable
internal data class GlassPane(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val radius: Float,
    val body: GlassBody = GlassBody.Card,
    val strength: FloatSource = FloatSource { 1f },
    val edge: Float = 0f,
    val speed: Float = 0f,
    val movedAt: Long = 0L,
) {
    /** How far it will have moved when a picture that is begun at [now] is seen. */
    fun lead(now: Long): Float = if (speed != 0f && now - movedAt < STILL_MOVING_NANOS) speed * PICTURE_SECONDS else 0f

    private companion object {
        const val STILL_MOVING_NANOS = 70_000_000L

        /** From here to the screen the place needs about two frames. */
        const val PICTURE_SECONDS = 0.035f
    }
}

/**
 * How dense a pane is, 0..1, and how far out of focus the place lies behind it.
 *
 * @property isVeil out of focus and nothing else: for glass that moves and has its edge painted over it.
 * The place is drawn on a surface of its own and comes up to a tenth of a second later, so an edge there
 * would trail behind.
 */
@Immutable
data class GlassBody(val density: Float, val blur: Float, val isVeil: Boolean = false) {
    companion object {
        /** Under a pane from below. */
        val Veil: GlassBody = GlassBody(0f, 3.4f, isVeil = true)

        /** A veil begins thin and is whole this far below its upper edge. The pane itself is denser there. */
        val VeilEdge: Dp = 112.dp

        val Card: GlassBody = GlassBody(0.40f, 2.6f)

        /** The dock and the field: a little denser, since one always has to find them. */
        val Shell: GlassBody = GlassBody(0.46f, 2.8f)

        /** Under a few words that stand on the place itself. */
        val Breath: GlassBody = GlassBody(0.34f, 2.7f)
    }
}

/** Where the bead is, in px of the composition root. */
@Immutable
internal data class GlassBeadSpot(val x: Float, val y: Float, val radius: Float)

/**
 * Tells the backdrop where glass lies over it, so that it can bend and soften the scene right there.
 * Mark a pane with [glassPane]; [GlassBeadCanvas] registers itself. GLES accepts nine panes, AGSL six.
 */
@Stable
class GlassSceneState {
    private val panes = mutableStateMapOf<Any, GlassPane>()

    var isShaderRefracting by mutableStateOf(false)
        internal set

    private var ordered by mutableStateOf(emptyArray<GlassPane>())
    // TextureView has no Compose drawing observer. Geometry must also wake a still frame.
    internal var frameClock: SceneFrameClock? = null
    private var root by mutableStateOf(Offset.Zero)
    internal var origin: Offset
        get() = root
        set(value) {
            if (root == value) return
            root = value
            frameClock?.requestFrame()
        }
    private var spot by mutableStateOf<GlassBeadSpot?>(null)

    /** Where she was last, large. She comes back there. */
    internal var beadHome: GlassBeadSpot? = null
        private set
    internal var bead: GlassBeadSpot?
        get() = spot
        set(value) {
            if (spot == value) return
            spot = value
            if (value != null) beadHome = value
            frameClock?.requestFrame()
        }

    /** Read once per frame, while the layer is updated. */
    internal var beadOpen by mutableStateOf(FloatSource { 0f })

    /** How much of the large bead is there, 0..1; it goes while she travels to the dock. */
    var beadStrength by mutableStateOf(FloatSource { 1f })

    /** How much of what is written in her can be seen: she brings it along when she comes home. */
    var beadWords by mutableStateOf(FloatSource { 1f })

    /** A small picture of the place as it looks now, for her bead beside the dock. Null while nothing can draw one. */
    var portrait by mutableStateOf<ImageBitmap?>(null)
        internal set

    /** A page lies over the place: it goes softly out of focus. */
    var isBehindAPage: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            frameClock?.requestFrame()
        }

    internal fun put(key: Any, pane: GlassPane) {
        if (panes[key] == pane) return
        panes[key] = pane
        updatePanes()
    }

    internal fun remove(key: Any) {
        if (panes.remove(key) != null) updatePanes()
    }

    private fun updatePanes() {
        ordered = panes.values.toTypedArray()
        frameClock?.requestFrame()
    }

    /**
     * Fills [rects] (left, top, width, height) and [radii], times [scale], and into [bodies] density,
     * blur and strength. A density below zero is a veil and says how wide its edge is. Returns how many
     * there are.
     */
    internal fun writePanes(scale: Float, rects: FloatArray, radii: FloatArray, bodies: FloatArray? = null): Int {
        var n = 0
        val now = System.nanoTime()
        for (pane in ordered) {
            if (n == radii.size) break
            val strength = pane.strength.get()
            if (strength < 0.012f) continue
            val lead = if (pane.body.isVeil) pane.lead(now) else 0f
            if (bodies != null) {
                bodies[n * 3] = if (pane.body.isVeil) -(pane.edge + abs(lead)) * scale else pane.body.density
                bodies[n * 3 + 1] = pane.body.blur
                bodies[n * 3 + 2] = strength
            }
            rects[n * 4] = (pane.left - origin.x) * scale
            // While it hurries, the veil keeps a little behind the edge, whichever way it goes.
            rects[n * 4 + 1] = (pane.top + lead + abs(lead) * VEIL_SHYNESS - origin.y) * scale
            rects[n * 4 + 2] = pane.width * scale
            rects[n * 4 + 3] = pane.height * scale
            radii[n] = pane.radius * scale
            n++
        }
        return n
    }

    /** All panes as one outline, for phones without runtime shaders. */
    internal fun outline(): Path {
        val path = Path()
        for (pane in ordered) {
            val left = pane.left - origin.x
            val top = pane.top - origin.y
            val radius = min(pane.radius, min(pane.width, pane.height) / 2f)
            path.addRoundRect(
                RoundRect(left, top, left + pane.width, top + pane.height, CornerRadius(radius, radius)),
            )
        }
        return path
    }
}

@Composable
fun rememberGlassSceneState(): GlassSceneState = remember { GlassSceneState() }

/**
 * Tells [state] that a pane of glass with this [cornerRadius] lies here.
 *
 * @param strength how much of the glass is there, 0..1. Read for every frame of the place, so that glass can come and go.
 */
fun Modifier.glassPane(
    state: GlassSceneState, cornerRadius: Dp, body: GlassBody = GlassBody.Card, strength: FloatSource = Whole,
): Modifier = this then GlassPaneElement(state, cornerRadius, body, strength)

private val Whole = FloatSource { 1f }

private data class GlassPaneElement(
    val state: GlassSceneState,
    val cornerRadius: Dp,
    val body: GlassBody,
    val strength: FloatSource,
) : ModifierNodeElement<GlassPaneNode>() {
    override fun create(): GlassPaneNode = GlassPaneNode(state, cornerRadius, body, strength)

    override fun update(node: GlassPaneNode) = node.update(state, cornerRadius, body, strength)

    override fun InspectorInfo.inspectableProperties() {
        name = "glassPane"
        properties["cornerRadius"] = cornerRadius
    }
}

private class GlassPaneNode(
    private var state: GlassSceneState,
    private var cornerRadius: Dp,
    private var body: GlassBody,
    private var strength: FloatSource,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    private var last: LayoutCoordinates? = null
    private var top = 0f
    private var speed = 0f
    private var movedAt = 0L

    fun update(newState: GlassSceneState, newRadius: Dp, newBody: GlassBody, newStrength: FloatSource) {
        if (newState !== state) state.remove(this)
        state = newState
        cornerRadius = newRadius
        body = newBody
        strength = newStrength
        if (!isAttached) return
        // Another kind of glass often comes with another size, and that is known only when this frame is laid out.
        coroutineScope.launch {
            withFrameNanos { }
            last?.takeIf { it.isAttached }?.let(::onGloballyPositioned)
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        last = coordinates
        val at = coordinates.positionInRoot()
        val density = requireDensity()
        val radius = with(density) { cornerRadius.toPx() }
        val edge = if (body.isVeil) with(density) { GlassBody.VeilEdge.toPx() } else 0f
        if (body.isVeil) watch(at.y)
        state.put(
            this,
            GlassPane(at.x, at.y, coordinates.size.width.toFloat(), coordinates.size.height.toFloat(), radius, body, strength, edge, speed, movedAt),
        )
    }

    private fun watch(newTop: Float) {
        val now = System.nanoTime()
        val seconds = (now - movedAt) / 1e9f
        // One frame may be laid out twice.
        if (seconds < 0.004f) return
        speed = if (seconds < 0.1f) (newTop - top) / seconds else 0f
        top = newTop
        movedAt = now
    }

    override fun onDetach() {
        last = null
        state.remove(this)
    }
}

private const val VEIL_SHYNESS = 1.2f

enum class BackdropBackend { AUTO_GLES3, AGSL_ONLY, SOFTWARE_FALLBACK }

fun effectiveSurfaceMode(
    requested: SurfaceMode, sdkInt: Int = Build.VERSION.SDK_INT, backend: BackdropBackend = BackdropBackend.AUTO_GLES3,
): SurfaceMode = if (backend != BackdropBackend.AUTO_GLES3 && requested == SurfaceMode.CLEAR &&
    sdkInt < Build.VERSION_CODES.S) SurfaceMode.FROSTED else requested

internal const val CROSSFADE_MS = 620

/** Pass [SceneId.lookAt] for the season's tuned daylight and weather, or a custom [look]. */
@Composable
fun LivingSceneBackdrop(
    scene: SceneId,
    look: DaylightLook = scene.defaultLook,
    plates: ScenePlateManager,
    clock: SceneFrameClock,
    modifier: Modifier = Modifier,
    moon: MoonDisc = MoonDisc.Hidden,
    glass: GlassSceneState = rememberGlassSceneState(),
    colors: LivingGlassColors = LocalLivingGlassColors.current,
    backend: BackdropBackend = BackdropBackend.AUTO_GLES3,
    canFetchPlates: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    var failed by remember(backend) { mutableStateOf(false) }
    val useGl = backend == BackdropBackend.AUTO_GLES3 && !failed
    val fade = rememberPlateCrossfade(scene, plates, clock, useGl, canFetchPlates)
    val mode = effectiveSurfaceMode(LocalSurfaceMode.current, backend = if (useGl) backend else BackdropBackend.SOFTWARE_FALLBACK)
    Box(modifier.fillMaxSize().onGloballyPositioned { glass.origin = it.positionInRoot() }) {
        when {
            useGl -> LivingSceneGlBackdrop(scene, fade.current, look, moon, glass, clock, colors, mode) {
                failed = true
            }
            backend != BackdropBackend.SOFTWARE_FALLBACK && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                ShaderBackdrop(fade, look, moon, clock, glass, colors, mode)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                BlurBackdrop(fade, look, moon, clock, glass, colors, mode)
            else ->
                SoftwareBackdrop(fade, look, moon, clock, glass, colors, mode)
        }
        CompositionLocalProvider(LocalSurfaceMode provides mode) { content() }
    }
}

@Stable
private class PlateCrossfade {
    var current by mutableStateOf<ScenePlates?>(null)
    var previous by mutableStateOf<ScenePlates?>(null)

    /** How much of [current] shows over [previous]. */
    var progress by mutableFloatStateOf(1f)
}

@Composable
private fun rememberPlateCrossfade(
    scene: SceneId,
    plates: ScenePlateManager,
    clock: SceneFrameClock,
    useGl: Boolean,
    canFetchPlates: Boolean,
): PlateCrossfade {
    val fade = remember(plates) { PlateCrossfade() }
    DisposableEffect(fade) {
        onDispose { plates.onCrossfadeSettled(null) }
    }
    LaunchedEffect(fade, scene, useGl, canFetchPlates) {
        val next = plates.load(scene)
        if (next == null) {
            Log.w("LivingGlass", "Missing required mobile plate for ${scene.slug}")
            plates.onCrossfadeSettled(fade.current?.id)
            fade.progress = 1f
            fade.previous = null
            return@LaunchedEffect
        }
        if (next !== fade.current) {
            plates.beginCrossfade(fade.current?.id, scene)
            fade.previous = fade.current
            fade.progress = 0f
            fade.current = next
            clock.hurry(CROSSFADE_MS.toLong())
        }
        if (useGl) {
            // GLES blends its own snapshot on the render thread.
            kotlinx.coroutines.delay(CROSSFADE_MS.toLong())
        } else animate(
            initialValue = fade.progress,
            targetValue = 1f,
            animationSpec = tween(CROSSFADE_MS, easing = FastOutSlowInEasing),
        ) { value, _ -> fade.progress = value }
        fade.progress = 1f
        fade.previous = null
        plates.onCrossfadeSettled(scene)
    }
    return fade
}

private const val FULL_SCALE = 0.65f
private const val REDUCED_SCALE = 0.50f

/** Glass never bends the view by more than this many screen px, however dense the screen. */
private const val MAX_SHIFT_PX = 36f

/**
 * One layer, laid out smaller than the screen and enlarged by its own transform: both the scene and
 * the glass over it are worked out for that smaller number of pixels. Smaller still when the phone is
 * hot or late.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ShaderBackdrop(
    fade: PlateCrossfade,
    look: DaylightLook,
    moon: MoonDisc,
    clock: SceneFrameClock,
    glass: GlassSceneState,
    colors: LivingGlassColors,
    mode: SurfaceMode,
) {
    val renderer = remember {
        try {
            ShaderRenderer()
        } catch (e: IllegalArgumentException) {
            Log.e("LivingGlass", "RuntimeShader compilation failed", e)
            null
        }
    }
    if (renderer == null) {
        BlurBackdrop(fade, look, moon, clock, glass, colors, mode)
        return
    }
    DisposableEffect(glass) {
        glass.isShaderRefracting = true
        onDispose { glass.isShaderRefracting = false }
    }
    renderer.bind(fade.current, fade.previous)
    val density = LocalDensity.current.density
    val scale = if (clock.isUnderPressure) REDUCED_SCALE else FULL_SCALE
    Spacer(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val layerWidth = ceil(width * scale).toInt().coerceAtLeast(1)
                val layerHeight = ceil(height * scale).toInt().coerceAtLeast(1)
                val layer = measurable.measure(Constraints.fixed(layerWidth, layerHeight))
                layout(width, height) {
                    layer.placeWithLayer(0, 0) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = width / layerWidth.toFloat()
                        scaleY = height / layerHeight.toFloat()
                        clip = true
                        renderEffect = renderer.glassEffect(
                            glass = glass,
                            look = look,
                            colors = colors,
                            mode = mode,
                            layerSize = Size(layerWidth.toFloat(), layerHeight.toFloat()),
                            scale = scale,
                            density = density,
                            seconds = clock.sceneSeconds.floatValue,
                        )
                    }
                }
            }
            .drawBehind {
                with(renderer) { drawScene(fade, look, moon, clock.sceneSeconds.floatValue) }
            },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ShaderRenderer {
    private val incoming = PlateProgram()
    private val outgoing = PlateProgram()

    private val glassShader = RuntimeShader(GlassCompositeAgsl.SOURCE)
    private val paneRects = FloatArray(GlassCompositeAgsl.MAX_PANES * 4)
    private val paneRadii = FloatArray(GlassCompositeAgsl.MAX_PANES)

    fun bind(current: ScenePlates?, previous: ScenePlates?) {
        incoming.bind(current)
        outgoing.bind(previous)
    }

    fun DrawScope.drawScene(fade: PlateCrossfade, look: DaylightLook, moon: MoonDisc, seconds: Float) {
        val progress = fade.progress
        if (progress < 1f) {
            outgoing.light(look, moon, size, seconds)
            drawRect(outgoing.brush)
        }
        incoming.light(look, moon, size, seconds)
        drawRect(incoming.brush, alpha = progress)
    }

    /** Null when no glass lies over the scene: then the second pass is not needed at all. */
    fun glassEffect(
        glass: GlassSceneState,
        look: DaylightLook,
        colors: LivingGlassColors,
        mode: SurfaceMode,
        layerSize: Size,
        scale: Float,
        density: Float,
        seconds: Float,
    ): androidx.compose.ui.graphics.RenderEffect? {
        // Behind solid panes there is nothing to see, so nothing is spent on it.
        val paneCount = if (mode == SurfaceMode.SOLID) 0 else glass.writePanes(scale, paneRects, paneRadii)
        val bead = glass.bead
        if (paneCount == 0 && bead == null) return null

        val rim = Math.toRadians(
            computeRimAngleDeg(look.sunPos.x.toFloat(), look.sunPos.y.toFloat()).toDouble(),
        )
        with(glassShader) {
            setFloatUniform("uRes", layerSize.width, layerSize.height)
            setFloatUniform("uDp", density * scale)
            setFloatUniform("uMaxShift", MAX_SHIFT_PX * scale)
            setFloatUniform("uTime", seconds)
            setFloatUniform("uPane", paneRects)
            setFloatUniform("uPaneR", paneRadii)
            setFloatUniform("uPaneCount", paneCount.toFloat())
            if (bead == null) {
                setFloatUniform("uBead", 0f, 0f, 0f, 0f)
            } else {
                setFloatUniform(
                    "uBead",
                    (bead.x - glass.origin.x) * scale,
                    (bead.y - glass.origin.y) * scale,
                    bead.radius * scale,
                    glass.beadOpen.get(),
                )
            }
            setFloatUniform("uSunDir", -sin(rim).toFloat(), cos(rim).toFloat())
            setLinear("uLum", colors.lum)
            setLinear("uSpec", colors.spec)
            setVec("uSmoke", look.smoke)
            setFloatUniform("uDay", (1.0 - 0.82 * look.night).toFloat())
            setFloatUniform("uSoft", if (mode == SurfaceMode.FROSTED) 14f else 7f)
            setFloatUniform("uDrops", look.drops.toFloat())
            setFloatUniform("uMistOn", look.mist.toFloat())
            setFloatUniform("uCap", look.cap.toFloat())
            setFloatUniform("uGlaze", look.glaze.toFloat())
        }
        // The effect keeps the uniforms it was made with, so each frame needs its own.
        return RenderEffect.createRuntimeShaderEffect(glassShader, "uBackdrop").asComposeRenderEffect()
    }

    private fun RuntimeShader.setLinear(name: String, c: Color) = setFloatUniform(
        name,
        OklchColorMath.srgbToLinear(c.red.toDouble()).toFloat(),
        OklchColorMath.srgbToLinear(c.green.toDouble()).toFloat(),
        OklchColorMath.srgbToLinear(c.blue.toDouble()).toFloat(),
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setVec(name: String, v: Vec3) =
    setFloatUniform(name, v.x.toFloat(), v.y.toFloat(), v.z.toFloat())

/** The scene shader with the plates of one scene. Two of them make a crossfade. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class PlateProgram {
    private val shader = RuntimeShader(ScenePlateAgsl.SOURCE)
    val brush: Brush = ShaderBrush(shader)

    private var bound: ScenePlates? = null
    private var width = 1f
    private var height = 1f
    private var aim = 0f
    private val weights = FloatArray(3)
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    init {
        bind(null, force = true)
    }

    /** Lights [plates] for [look]. Without plates there is only sky, which is where a cold start begins. */
    fun light(look: DaylightLook, moon: MoonDisc, size: Size, seconds: Float) {
        val id = bound?.id ?: SceneId.SUMMER_1
        PlateMath.weights(look.sunPos.x.toFloat(), weights)
        with(shader) {
            setFloatUniform("uRes", size.width, size.height)
            setFloatUniform("uPlate", width, height)
            setFloatUniform("uPW", weights)
            setFloatUniform("uLight", id.sun, id.sky, id.clear)
            setFloatUniform("uHail", look.hail.toFloat())
            setFloatUniform("uFly", look.fireflies.toFloat())
            setFloatUniform("uDust", look.dust.toFloat())
            setFloatUniform("uRays", look.rays?.strength?.toFloat() ?: 0f)
            setFloatUniform("uAim", aim)
            setFloatUniform("uTime", seconds)
            setVec("uZen", look.zenith)
            setVec("uHor", look.horizon)
            setVec("uSunC", look.sunColour)
            setVec("uAmb", look.ambient)
            setVec("uGlow", look.glow)
            setFloatUniform("uSun", look.sunPos.x.toFloat(), look.sunPos.y.toFloat())
            setFloatUniform("uMoon", moon.x, moon.y, moon.lit, moon.leanRad)
            setFloatUniform("uMoonUp", moon.visibility)
            setFloatUniform("uExpo", look.exposure.toFloat())
            setFloatUniform("uSat", look.saturation.toFloat())
            setFloatUniform("uNight", look.night.toFloat())
            setFloatUniform("uNightTint", look.nightTint.toFloat())
            setFloatUniform("uStars", look.stars.toFloat())
            setFloatUniform("uLamp", max((look.lamp - .2) / .8, look.gloom).toFloat())
            setFloatUniform("uHaze", look.haze.toFloat())
            setFloatUniform("uFogK", (look.fogK ?: id.base.fogK ?: 0.0).toFloat())
            setFloatUniform("uCloud", look.cloud.toFloat())
            setFloatUniform("uMist", look.mist.toFloat())
            setFloatUniform("uRaining", look.raining.toFloat())
            setFloatUniform("uSnowing", look.snowing.toFloat())
            setFloatUniform("uSnowOn", look.snowCover.toFloat())
            setFloatUniform("uWind", look.wind.toFloat())
            setFloatUniform("uBolt", look.bolt.toFloat())
        }
    }

    fun bind(plates: ScenePlates?, force: Boolean = false) {
        if (!force && bound === plates) return
        bound = plates
        val reference = plates?.get(PlateLayer.SUN_RIGHT)
        width = reference?.width?.toFloat() ?: 1f
        height = reference?.height?.toFloat() ?: 1f
        aim = plates?.id?.aimX ?: 0f
        for (layer in PlateLayer.entries) {
            val bitmap = plates?.get(layer) ?: blank
            val input = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            input.filterMode = BitmapShader.FILTER_MODE_LINEAR
            // D keeps its full 3H extent. These are raw, square-encoded light samples.
            shader.setInputBuffer(layer.uniform, input)
        }
    }
}

private const val BLUR_TIER_PARTICLES = 45
private const val SOFTWARE_TIER_PARTICLES = 20

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun BlurBackdrop(
    fade: PlateCrossfade,
    look: DaylightLook,
    moon: MoonDisc,
    clock: SceneFrameClock,
    glass: GlassSceneState,
    colors: LivingGlassColors,
    mode: SurfaceMode,
) {
    val lit = rememberLitScene(fade, look, moon, sharpDivisor = 2, softDivisor = 0)
    val particles = remember { ParticleField(BLUR_TIER_PARTICLES) }
    val radius = with(LocalDensity.current) { 22.dp.toPx() }
    val blur = remember(radius) {
        RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP).asComposeRenderEffect()
    }
    Box(Modifier.fillMaxSize().onSizeChanged { lit.view = it }) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawLit(lit, isSoft = false) })
        if (mode != SurfaceMode.SOLID) {
            // The same picture again, blurred as a layer, and cut to the panes outside that layer.
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val panes = glass.outline()
                        onDrawWithContent {
                            val scope = this
                            clipPath(panes) { scope.drawContent() }
                        }
                    }
                    .graphicsLayer {
                        renderEffect = blur
                        clip = true
                    }
                    .drawBehind { drawLit(lit, isSoft = false) },
            )
        }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                drawWeather(particles, look, colors.spec, clock.sceneSeconds.floatValue)
            },
        )
    }
}

@Composable
private fun SoftwareBackdrop(
    fade: PlateCrossfade,
    look: DaylightLook,
    moon: MoonDisc,
    clock: SceneFrameClock,
    glass: GlassSceneState,
    colors: LivingGlassColors,
    mode: SurfaceMode,
) {
    val lit = rememberLitScene(fade, look, moon, sharpDivisor = 3, softDivisor = 8)
    val particles = remember { ParticleField(SOFTWARE_TIER_PARTICLES) }
    Box(Modifier.fillMaxSize().onSizeChanged { lit.view = it }) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawLit(lit, isSoft = false) })
        if (mode != SurfaceMode.SOLID) {
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val panes = glass.outline()
                    onDrawBehind {
                        clipPath(panes) { drawLit(lit, isSoft = true) }
                        // The tint of the hour, live, although the picture under it is only made anew
                        // now and then.
                        drawPath(panes, colors.plane, alpha = 0.30f)
                    }
                },
            )
        }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                drawWeather(particles, look, colors.spec, clock.sceneSeconds.floatValue)
            },
        )
    }
}

private class LitPicture(val scene: SceneId?, val sharp: ImageBitmap, val soft: ImageBitmap?)

@Stable
private class LitScene {
    var view by mutableStateOf(IntSize.Zero)
    var front by mutableStateOf<LitPicture?>(null)
    var back by mutableStateOf<LitPicture?>(null)
    var progress by mutableFloatStateOf(1f)
}

private data class LitRequest(
    val plates: ScenePlates?,
    val look: DaylightLook,
    val moon: MoonDisc,
    val view: IntSize,
)

/**
 * Keeps a lit picture of the scene up to date. While one is being made, newer requests replace each
 * other, so even a hand turning the hours always ends on the latest and never waits behind a queue.
 */
@Composable
private fun rememberLitScene(
    fade: PlateCrossfade,
    look: DaylightLook,
    moon: MoonDisc,
    sharpDivisor: Int,
    softDivisor: Int,
): LitScene {
    val lit = remember { LitScene() }
    val latestLook: State<DaylightLook> = rememberUpdatedState(look)
    val latestMoon: State<MoonDisc> = rememberUpdatedState(moon)
    LaunchedEffect(lit, fade, sharpDivisor, softDivisor) {
        snapshotFlow { LitRequest(fade.current, latestLook.value, latestMoon.value, lit.view) }
            .filter { it.view.width > 0 && it.view.height > 0 }
            .conflate()
            .collect { request ->
                val picture = LitPlateRenderer.render(request, sharpDivisor, softDivisor) ?: return@collect
                val shown = lit.front
                if (shown == null || shown.scene == picture.scene) {
                    lit.front = picture
                } else {
                    lit.back = shown
                    lit.progress = 0f
                    lit.front = picture
                    animate(0f, 1f, animationSpec = tween(CROSSFADE_MS)) { value, _ -> lit.progress = value }
                    lit.progress = 1f
                    lit.back = null
                }
            }
    }
    return lit
}

private fun DrawScope.drawLit(lit: LitScene, isSoft: Boolean) {
    val progress = lit.progress
    val back = lit.back
    if (back != null && progress < 1f) drawFull(if (isSoft) back.soft else back.sharp, 1f)
    val front = lit.front
    if (front != null) drawFull(if (isSoft) front.soft else front.sharp, progress)
}

private fun DrawScope.drawFull(image: ImageBitmap?, alpha: Float) {
    if (image == null) return
    drawImage(
        image = image,
        srcSize = IntSize(image.width, image.height),
        dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/**
 * The sums of ScenePlateAgsl on the processor, for one picture at a time and away from the main
 * thread. Leaves out what moves: clouds are an even veil here, and what falls is drawn as particles.
 */
private object LitPlateRenderer {

    private const val TONE_STEPS = 4095
    private const val TONE_TOP = 8f
    private const val OPAQUE = 0xFF shl 24

    private val linear = FloatArray(256) { it * it / 65025f }

    /** Exposed light to a finished 0..255 value. Indexed by the square root, to be fine in the dark. */
    private val tone = IntArray(TONE_STEPS + 1) { i ->
        val root = i / TONE_STEPS.toDouble()
        val light = root * root * TONE_TOP
        (OklchColorMath.linearToSrgb(1.0 - exp(-light * 1.35)).coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
    }

    /** Null when the plates have been recycled meanwhile. */
    suspend fun render(request: LitRequest, sharpDivisor: Int, softDivisor: Int): LitPicture? =
        withContext(Dispatchers.Default) {
            val view = request.view
            val w = max(1, view.width / sharpDivisor)
            val h = max(1, view.height / sharpDivisor)
            val plates = request.plates
            if (plates != null && plates.isRecycled) return@withContext null
            val layers = plates?.let { p ->
                PlateLayer.entries.map { layer ->
                    ensureActive()
                    val bitmap = p[layer]
                    if (bitmap == null) IntArray(1)
                    else sample(bitmap, view, p.id.aimX, w, h, if (layer == PlateLayer.DATA) 3 else 1)
                }
            }
            val pixels = IntArray(w * h)
            val light = Light(request.look, request.moon, view.width / view.height.toFloat(), plates?.id ?: SceneId.SUMMER_1)
            for (y in 0 until h) {
                ensureActive()
                shadeRow(pixels, y, w, h, layers, light)
            }
            val sharp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
            val soft = if (softDivisor > 0) soften(sharp, view, softDivisor) else null
            LitPicture(plates?.id, sharp.asImageBitmap(), soft?.asImageBitmap())
        }

    /** The look as plain floats, so that the loop over the pixels allocates nothing. */
    private class Light(look: DaylightLook, moon: MoonDisc, val aspect: Float, val id: SceneId) {
        val pw = FloatArray(3).also { PlateMath.weights(look.sunPos.x.toFloat(), it) }
        val rgb = FloatArray(3)
        val zen = floats(look.zenith)
        val hor = floats(look.horizon)
        val sun = floats(look.sunColour)
        val amb = floats(look.ambient)
        val glow = floats(look.glow)
        val sunX = look.sunPos.x.toFloat()
        val sunY = look.sunPos.y.toFloat()
        val night = look.night.toFloat()
        val tint = 0.55f * night * look.nightTint.toFloat()
        val lamp = max((look.lamp - .2) / .8, look.gloom).toFloat()
        val fog = (look.fogK ?: id.base.fogK ?: 0.0).toFloat()
        val snow = look.snowCover.toFloat()
        val veil = 0.74f * ((look.cloud.toFloat() - 0.10f) / 0.80f).coerceIn(0f, 1f)
        val exposure = look.exposure.toFloat()
        val saturation = look.saturation.toFloat()
        val moonX = moon.x
        val moonY = moon.y
        val moonUp = moon.visibility
        val moonTerminator = 1f - 2f * moon.lit
        val moonDirX = -sin(moon.leanRad)
        val moonDirY = -cos(moon.leanRad)

        private fun floats(v: Vec3) = floatArrayOf(v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
    }

    private fun shadeRow(out: IntArray, y: Int, w: Int, h: Int, layers: List<IntArray>?, l: Light) {
        val v = (y + 0.5f) / h
        val height = (v / 0.62f).coerceIn(0f, 1f)
        val toHorizon = height * sqrt(height)
        val rgb = l.rgb
        for (x in 0 until w) {
            val i = y * w + x
            val data = layers?.get(PlateLayer.DATA.ordinal)
            val al = if (data == null) 0f else (data[i + 2 * w * h] and 255) / 255f
            val sway = if (data == null) 0f else (data[i + w * h] and 255) / 255f
            val sky = 1f - al
            val ia = PlateMath.inverseAlpha(al)
            val distance = if (data == null) 0f else PlateMath.distance((data[i] and 255) / 255f, al)
            val fog = 1f - exp(-max(0f, distance - l.id.clear) * l.fog)
            val snow = l.snow * v * (1f - .6f * sway)
            var halo = 0f
            var moon = 0f
            if (sky > 0f) {
                val u = (x + 0.5f) / w
                val dx = (u - l.sunX) * l.aspect
                val dy = v - l.sunY
                val r = sqrt(dx * dx + dy * dy)
                halo = (0.055f * exp(-r * 5f) + 0.016f * exp(-r * 1.8f)) * (1f - l.night)
                if (l.moonUp > 0f) moon = moonAt(u, v, l)
            }
            for (c in 0..2) {
                var land = 0f
                if (layers != null && sky < 1f) {
                    val shift = 16 - 8 * c
                    val a = linear[(layers[PlateLayer.SUN_RIGHT.ordinal][i] shr shift) and 255]
                    val b = linear[(layers[PlateLayer.SUN_OVERHEAD.ordinal][i] shr shift) and 255]
                    val cSun = linear[(layers[PlateLayer.SUN_LEFT.ordinal][i] shr shift) and 255]
                    val ambient = linear[(layers[PlateLayer.SKY_AMBIENT.ordinal][i] shr shift) and 255]
                    val lit = a * 3 * l.pw[0] + b * 2 * l.pw[1] + cSun * 3 * l.pw[2]
                    land = (lit * l.sun[c] * l.id.sun + ambient * l.amb[c] * l.id.sky) * ia
                    if (l.id == SceneId.WINTER_1) {
                        val lamp = layers[PlateLayer.LAMP.ordinal].getOrElse(i) { 0 }
                        val mirror = layers[PlateLayer.MIRROR.ordinal].getOrElse(i) { 0 }
                        land += 4 * linear[(lamp shr shift) and 255] * LAMP[c] * l.lamp * ia
                        land += linear[mirror and 255] * l.hor[c] * ia
                    }
                    val white = l.amb[c] * 2.2f + l.sun[c] * .30f + l.hor[c] * .5f
                    land += (white - land) * snow
                    val air = l.hor[c] + (l.zen[c] - l.hor[c]) * 0.25f
                    land += (air - land) * fog
                }
                var above = l.zen[c] + (l.hor[c] - l.zen[c]) * toHorizon + l.sun[c] * halo + MOON[c] * moon
                val cloud = (l.hor[c] + (l.zen[c] - l.hor[c]) * 0.35f) * 1.10f + l.sun[c] * 0.018f
                above += (cloud - above) * l.veil
                rgb[c] = (land + (above - land) * sky) * l.exposure
            }

            var grey = luma(rgb)
            for (c in 0..2) rgb[c] += (grey * NIGHT[c] - rgb[c]) * l.tint
            grey = luma(rgb)
            var packed = OPAQUE
            for (c in 0..2) {
                val value = max(0f, grey + (rgb[c] - grey) * l.saturation)
                val index = (sqrt(min(value, TONE_TOP) / TONE_TOP) * TONE_STEPS).toInt()
                packed = packed or (tone[index] shl (16 - 8 * c))
            }
            out[i] = packed
        }
    }

    private val LAMP = floatArrayOf(1.55f, 0.80f, 0.30f)
    private val MOON = floatArrayOf(0.92f, 0.94f, 1.0f)
    private val NIGHT = floatArrayOf(0.62f, 0.80f, 1.22f)

    private fun luma(rgb: FloatArray): Float = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2]

    /** How bright the moon is at this point of the sky: 0 beside it and on its dark side. */
    private fun moonAt(u: Float, v: Float, l: Light): Float {
        val mx = (u - l.moonX) * l.aspect / 0.024f
        val my = (v - l.moonY) / 0.024f
        val r2 = mx * mx + my * my
        if (r2 > 1f) return 0f
        val along = mx * l.moonDirX + my * l.moonDirY
        val across = my * l.moonDirX - mx * l.moonDirY
        val edge = l.moonTerminator * sqrt(max(1f - across * across, 0f))
        val day = ((along - edge) / 0.14f + 0.5f).coerceIn(0f, 1f)
        return day * l.moonUp * (0.10f + 0.52f * l.night)
    }

    /** The part of [plate] the screen shows, at [w] x [h]. */
    private fun sample(plate: Bitmap, view: IntSize, aimX: Float, w: Int, h: Int, bands: Int): IntArray {
        val small = Bitmap.createBitmap(w, h * bands, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(small)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val bandHeight = plate.height / bands
        val crop = aimCrop(plate.width, bandHeight, view.width, view.height, aimX)
        val source = if (plate.config == Bitmap.Config.HARDWARE) {
            checkNotNull(plate.copy(Bitmap.Config.ARGB_8888, false))
        } else plate
        repeat(bands) { i ->
            canvas.drawBitmap(source, crop, Rect(0, i * h, w, (i + 1) * h), paint)
            crop.offset(0, bandHeight)
        }
        if (source !== plate) source.recycle()
        val pixels = IntArray(w * h * bands)
        small.getPixels(pixels, 0, w, 0, 0, w, h * bands)
        small.recycle()
        return pixels
    }

    private fun soften(sharp: Bitmap, view: IntSize, divisor: Int): Bitmap {
        val w = max(1, view.width / divisor)
        val h = max(1, view.height / divisor)
        val small = Bitmap.createScaledBitmap(sharp, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val turned = IntArray(w * h)
        repeat(2) {
            blurAndTurn(pixels, turned, w, h, SOFT_RADIUS)
            blurAndTurn(turned, pixels, h, w, SOFT_RADIUS)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private const val SOFT_RADIUS = 4

    /** Blurs every row of [from] and writes it as a column of [to], so that twice does both ways. */
    private fun blurAndTurn(from: IntArray, to: IntArray, w: Int, h: Int, radius: Int) {
        val span = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var r = 0
            var g = 0
            var b = 0
            for (k in -radius..radius) {
                val p = from[row + k.coerceIn(0, w - 1)]
                r += (p shr 16) and 255
                g += (p shr 8) and 255
                b += p and 255
            }
            for (x in 0 until w) {
                to[x * h + y] = OPAQUE or ((r / span) shl 16) or ((g / span) shl 8) or (b / span)
                val leaving = from[row + max(x - radius, 0)]
                val entering = from[row + min(x + radius + 1, w - 1)]
                r += ((entering shr 16) and 255) - ((leaving shr 16) and 255)
                g += ((entering shr 8) and 255) - ((leaving shr 8) and 255)
                b += (entering and 255) - (leaving and 255)
            }
        }
    }
}

/**
 * Rain and snow for phones without runtime shaders. Every particle is a fixed set of numbers and its
 * place follows from the time alone, so nothing is stored between frames and nothing is allocated.
 */
private class ParticleField(val count: Int) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    val pace = FloatArray(count)

    init {
        val random = Random(20)
        for (i in 0 until count) {
            x[i] = random.nextFloat()
            y[i] = random.nextFloat()
            pace[i] = 0.7f + 0.6f * random.nextFloat()
        }
    }
}

private fun DrawScope.drawWeather(field: ParticleField, look: DaylightLook, light: Color, seconds: Float) {
    val rain = look.raining.toFloat()
    val snow = look.snowing.toFloat()
    if (rain <= 0f && snow <= 0f) {
        // Even in clear air a few motes drift. Sand and fireflies change their light and speed.
        val dust = look.dust.toFloat()
        val speed = .009f + .14f * dust
        val count = (field.count * (.32f + .68f * dust)).toInt()
        for (i in 0 until count) {
            val x = fraction(field.x[i] + seconds * speed * field.pace[i])
            val y = field.y[i] + .018f * sin(seconds * .5f + i)
            val glow = .5f + .5f * sin(i + seconds * 1.3f)
            drawCircle(light, field.pace[i] * 1.5.dp.toPx(), Offset(x * size.width, y * size.height),
                alpha = (.18f + .4f * dust + .32f * look.fireflies.toFloat()) * glow)
        }
        return
    }
    val wind = look.wind.toFloat()
    val brightness = 1f - 0.6f * look.night.toFloat()

    // Sleet is both: they share the particles, so there are never more than the field holds.
    val drops = (field.count * rain / max(1f, rain + snow)).toInt()
    val flakes = min(field.count - drops, (field.count * snow / max(1f, rain + snow)).toInt())

    val dropLength = 15.dp.toPx()
    val slant = dropLength * 0.10f * wind
    val dropWidth = 1.dp.toPx()
    for (i in 0 until drops) {
        val fall = fraction(field.y[i] + seconds * 1.35f * field.pace[i])
        val px = fraction(field.x[i] - fall * 0.05f * wind) * size.width
        val py = fall * (size.height + dropLength) - dropLength
        drawLine(
            color = light,
            start = Offset(px, py),
            end = Offset(px - slant, py + dropLength),
            strokeWidth = dropWidth,
            cap = StrokeCap.Round,
            alpha = 0.26f * brightness,
        )
    }

    val flakeSize = 1.6.dp.toPx()
    for (i in drops until drops + flakes) {
        val fall = fraction(field.y[i] + seconds * 0.075f * field.pace[i])
        val sway = 0.02f * sin(seconds * 0.8f + i)
        val px = fraction(field.x[i] - fall * 0.12f * wind + sway) * size.width
        drawCircle(
            color = light,
            radius = flakeSize * field.pace[i],
            center = Offset(px, fall * size.height),
            alpha = 0.72f * brightness,
        )
    }
}

private fun fraction(v: Float): Float = v - floor(v)
