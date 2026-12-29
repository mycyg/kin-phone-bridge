package dev.kinbridge.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** How much of the place shows through the glass. */
enum class SurfaceMode { CLEAR, FROSTED, SOLID }

/** The thirteen live roles as Compose colours, with the fixed colours that carry meaning. */
@Immutable
data class LivingGlassColors(
    /** Light: waves, what is chosen, live marks. */
    val lum: Color,
    /** Focus rings, links, the selected word. */
    val accent: Color,
    /** Twilight midtone: light and shape only, never small text. */
    val depth: Color,
    /** Peak specular: numerals, crests. */
    val spec: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    /** Popovers, pressed states. */
    val lifted: Color,
    /** Your own words, inputs, selected rows. */
    val raised: Color,
    /** The tint of a sheet one reads on. */
    val plane: Color,
    val canvas: Color,
    /** The deepest shade, only ever mixed in. Never black. */
    val void: Color,
    /** Ink on the one solid action. */
    val onSolid: Color,
) {
    // State: always paired with a word or a shape.
    val ok: Color get() = Ok
    val warn: Color get() = Warn
    val danger: Color get() = Danger
    val info: Color get() = Info

    // Sealing wax.
    val wax1: Color get() = Wax1
    val wax2: Color get() = Wax2
    val waxInk: Color get() = WaxInk

    // Specialists: a mark's stroke colour, never a fill.
    val whoClaude: Color get() = WhoClaude
    val whoCodex: Color get() = ink
    val whoAgy: Color get() = WhoAgy
    val whoGemini: Color get() = WhoGemini

    /** A sheet nothing shows through: 74% plane and 26% depth, so it still belongs to the place. */
    fun opaqueSheetColor(): Color = lerp(depth, plane, 0.74f)

    companion object {
        private val Ok = Color(0xFF8FE0BC)
        private val Warn = Color(0xFFF7C987)
        private val Danger = Color(0xFFFF9FA8)
        private val Info = Color(0xFFA9C8FF)
        private val Wax1 = Color(0xFFB24A3E)
        private val Wax2 = Color(0xFF74211F)
        private val WaxInk = Color(0xFFFFE6DC)
        private val WhoClaude = Color(0xFFD97757)
        private val WhoAgy = Color(0xFF6FB7A8)
        private val WhoGemini = Color(0xFF8A9BF5)

        // The hex values live once, in SeasonPalettes, where the plain JVM tests can reach them.
        val Summer: LivingGlassColors = SeasonPalettes.Summer.toLivingGlassColors()
        val Spring: LivingGlassColors = SeasonPalettes.Spring.toLivingGlassColors()
        val Autumn: LivingGlassColors = SeasonPalettes.Autumn.toLivingGlassColors()
        val Winter: LivingGlassColors = SeasonPalettes.Winter.toLivingGlassColors()

        fun of(season: Season): LivingGlassColors = when (season) {
            Season.SPRING -> Spring
            Season.SUMMER -> Summer
            Season.AUTUMN -> Autumn
            Season.WINTER -> Winter
        }
    }
}

fun Rgb255.toComposeColor(): Color = Color(r, g, b)

/** The bridge from the pure colour engine to Compose. */
fun UiPaletteRgb.toLivingGlassColors(): LivingGlassColors = LivingGlassColors(
    lum = lum.toComposeColor(),
    accent = accent.toComposeColor(),
    depth = depth.toComposeColor(),
    spec = spec.toComposeColor(),
    ink = ink.toComposeColor(),
    ink2 = ink2.toComposeColor(),
    ink3 = ink3.toComposeColor(),
    lifted = lifted.toComposeColor(),
    raised = raised.toComposeColor(),
    plane = plane.toComposeColor(),
    canvas = canvas.toComposeColor(),
    void = void.toComposeColor(),
    onSolid = onSolid.toComposeColor(),
)

/** Tracked, not static: these colours follow the hour, and only their readers should recompose. */
val LocalLivingGlassColors: ProvidableCompositionLocal<LivingGlassColors> =
    compositionLocalOf { LivingGlassColors.Summer }

val LocalLivingGlassTypography: ProvidableCompositionLocal<LivingGlassTypography> =
    staticCompositionLocalOf { LivingGlassTypography() }

val LocalSurfaceMode: ProvidableCompositionLocal<SurfaceMode> =
    compositionLocalOf { SurfaceMode.CLEAR }

@Composable
fun LivingGlassTheme(
    colors: LivingGlassColors = LivingGlassColors.Summer,
    typography: LivingGlassTypography = LocalLivingGlassTypography.current,
    surfaceMode: SurfaceMode = SurfaceMode.CLEAR,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalLivingGlassColors provides colors,
        LocalLivingGlassTypography provides typography,
        LocalSurfaceMode provides surfaceMode,
        content = content,
    )
}

/** Shorthand for the current theme values. */
object LivingGlassTheme {
    val colors: LivingGlassColors
        @Composable @ReadOnlyComposable get() = LocalLivingGlassColors.current

    val typography: LivingGlassTypography
        @Composable @ReadOnlyComposable get() = LocalLivingGlassTypography.current

    val surfaceMode: SurfaceMode
        @Composable @ReadOnlyComposable get() = LocalSurfaceMode.current
}
