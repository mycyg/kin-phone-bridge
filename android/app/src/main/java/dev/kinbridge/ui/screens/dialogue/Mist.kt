package dev.kinbridge.ui.screens.dialogue

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import kotlin.math.hypot

/** How deep the front of the mist is. */
private val Edge = 190.dp

/** Farther than any corner, in px. */
private const val Everywhere = 100_000f

/**
 * Off the record the glass clouds over from where it was touched, and clears again the same way. What the front has passed changes from words of
 * light to words written on pale glass, or back. It can be turned round half way. With less movement nothing drifts: all of it fades.
 */
@Stable
internal class Mist {
    private val front = Animatable(0f, 0.004f)

    /** Where it began, in px of the root, and how far it is from there to the last corner. */
    var from by mutableStateOf(Offset.Zero)
        private set
    private var far = 1f
    private var edge = 1f
    private var comes by mutableStateOf(true)
    private var isWhole by mutableStateOf(false)

    /** The glass is clouded, or on its way there. */
    var isOn by mutableStateOf(false)
        private set
    val isThere: Boolean get() = comes && front.value > 0f || !comes && front.value < 1f

    /** The front, in px from where it began, and which way it goes. At rest it has no end: the pane may still grow. */
    val radius: Float get() = if (isWhole) (if (comes) Everywhere else 0f) else if (front.value >= 1f) Everywhere else front.value * far
    val isClearing: Boolean get() = !comes

    /** How dense all of it is. */
    val strength: Float get() = if (!isWhole) 1f else if (comes) front.value else 1f - front.value

    fun isPale(at: Offset): Boolean = (if (isWhole) front.value > 0.5f else radius - edge * 0.55f > hypot(at.x - from.x, at.y - from.y)) == comes

    /** Clouds over, or clears, from [at] over the pane [within]. Returns when it has come to rest. */
    suspend fun drift(on: Boolean, at: Offset, within: Rect, density: Float, isReduced: Boolean) {
        val isUnderWay = front.value > 0f && front.value < 1f
        val spec: AnimationSpec<Float> = if (isReduced) LivingMotion.hush() else LivingMotion.springOf(38f, 12f, 0.004f)
        isOn = on
        if (isUnderWay) {
            front.animateTo(if (comes == on) 1f else 0f, spec)
            return
        }
        isWhole = isReduced
        edge = Edge.value * density
        comes = on
        from = Offset(at.x.coerceIn(within.left, within.right), at.y.coerceIn(within.top, within.bottom))
        far = maxOf(
            hypot(from.x - within.left, from.y - within.top), hypot(from.x - within.right, from.y - within.top),
            hypot(from.x - within.left, from.y - within.bottom), hypot(from.x - within.right, from.y - within.bottom),
        ) + edge
        front.snapTo(0f)
        front.animateTo(1f, spec)
    }
}

/** Ink on pale glass: the colour of the night behind it, as if written with a finger. Nothing here is black. */
internal fun LivingGlassColors.onPaleGlass(): LivingGlassColors {
    val night = lerp(depth, void, 0.88f)
    val milk = lerp(depth, spec, 0.60f)
    return copy(
        ink = night, ink2 = lerp(milk, night, 0.90f), ink3 = lerp(milk, night, 0.80f), accent = night, lum = spec, onSolid = night, raised = night, lifted = night,
    )
}

/** Whether what stands here is written on pale glass. */
internal val LocalIsPale = staticCompositionLocalOf { false }

/** One piece of the pane. It changes its ink as a whole when the front of the mist passes its middle. */
@Composable
internal fun InkFor(mist: Mist, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = LivingGlassTheme.colors
    val pale = remember(colors) { colors.onPaleGlass() }
    val place = remember { Place() }
    val isPale by remember(mist) { derivedStateOf { mist.isPale(place.middle) } }
    CompositionLocalProvider(LocalLivingGlassColors provides if (isPale) pale else colors, LocalIsPale provides isPale) {
        Box(modifier.onGloballyPositioned { place.middle = it.boundsInRoot().center }, content = content)
    }
}

/** Where something is, for whoever asks while the front moves: not a state, since scrolling changes nothing about the ink. */
private class Place(var middle: Offset = Offset.Zero)

/** Pale glass, lit from within. */
@Composable
internal fun MistLayer(mist: Mist, modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    val isThere by remember(mist) { derivedStateOf { mist.isThere } }
    if (!isThere) return
    val place = remember { Place() }
    Spacer(modifier.onGloballyPositioned { place.middle = it.positionInRoot() }.drawWithCache { paint(mist, colors) { place.middle } })
}

private fun CacheDrawScope.paint(mist: Mist, colors: LivingGlassColors, origin: () -> Offset): DrawResult {
    val milk = lerp(colors.depth, colors.spec, 0.66f)
    val light = arrayOf(colors.spec.copy(alpha = 0.90f), milk.copy(alpha = 0.86f), milk.copy(alpha = 0.90f))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return breath(mist, light, origin)
    val edge = Edge.toPx()
    return onDrawBehind {
        // Without noise the front is only soft.
        val reach = mist.radius.coerceAtLeast(1f)
        val from = mist.from - origin()
        val inner = ((reach - edge) / reach).coerceIn(0f, 1f)
        val mask = if (mist.isClearing) Brush.radialGradient(inner to Color.Transparent, 1f to milk.copy(alpha = 0.88f), center = from, radius = reach)
        else Brush.radialGradient(inner to milk.copy(alpha = 0.88f), 1f to Color.Transparent, center = from, radius = reach)
        drawRect(mask, alpha = mist.strength)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun CacheDrawScope.breath(mist: Mist, light: Array<Color>, origin: () -> Offset): DrawResult {
    val shader = RuntimeShader(MistAgsl).apply {
        setFloatUniform("size", size.width, size.height)
        setFloatUniform("edge", Edge.toPx())
        setFloatUniform("grain", 1f / density)
        light.forEachIndexed { i, colour -> setFloatUniform("light$i", colour.red, colour.green, colour.blue, colour.alpha) }
    }
    val brush = ShaderBrush(shader)
    return onDrawBehind {
        val from = mist.from - origin()
        shader.setFloatUniform("from", from.x, from.y)
        shader.setFloatUniform("reach", mist.radius)
        shader.setFloatUniform("clears", if (mist.isClearing) 1f else 0f)
        drawRect(brush, alpha = mist.strength)
    }
}

/** A soft front, and wisps that run ahead of it; clearing, they stay behind it. */
private const val MistAgsl = """
uniform float2 size; uniform float2 from; uniform float reach; uniform float edge; uniform float grain; uniform float clears;
uniform float4 light0; uniform float4 light1; uniform float4 light2;
float hash(float2 p) { p = fract(p * float2(123.34, 345.45)); p += dot(p, p + 34.345); return fract(p.x * p.y); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}
half4 main(float2 p) {
    float away = distance(p, from);
    float2 q = p * grain * 0.013;
    float cloud = noise(q) * 0.52 + noise(q * 2.1 + 7.3) * 0.28 + noise(q * 4.3 + 3.1) * 0.20;
    float wisps = clamp(cloud * 3.4 - 1.25, 0.0, 1.0);
    float body = 1.0 - smoothstep(reach - edge, reach - edge * 0.28, away);
    float ahead = 1.0 - smoothstep(reach - edge * 0.7, reach, away);
    float kept = smoothstep(reach - edge * 0.36, reach, away);
    float behind = smoothstep(reach - edge * 1.1, reach - edge * 0.5, away);
    float there = mix(max(body, ahead * wisps), max(kept, behind * wisps), clears);
    float y = p.y / size.y;
    float4 light = y < 0.46 ? mix(light0, light1, y / 0.46) : mix(light1, light2, (y - 0.46) / 0.54);
    float a = light.a * there * (0.97 + 0.05 * cloud);
    return half4(half3(light.rgb) * half(a), half(a));
}
"""
