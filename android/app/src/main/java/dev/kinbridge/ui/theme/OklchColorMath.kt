package dev.kinbridge.ui.theme

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Colour. The interface takes its colour from the place outside (season, hour, weather, moon), or
 * keeps one that the person chose. A person picks hue and vividness; lightness always stays ours, so
 * the words remain readable whatever they pick.
 *
 * Port of ref/colour.js. Pure Kotlin: no Android, no Compose.
 */

/** One opaque sRGB colour, 8 bits per channel. */
data class Rgb255(val r: Int, val g: Int, val b: Int) {
    init {
        require(r in 0..255 && g in 0..255 && b in 0..255) { "Channel out of range: $r, $g, $b" }
    }

    /** Lower case `#rrggbb`. */
    fun toHex(): String = "#" + pair(r) + pair(g) + pair(b)

    /** Opaque `0xAARRGGBB`. */
    fun toArgbInt(): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    companion object {
        val White: Rgb255 = Rgb255(255, 255, 255)

        /** Accepts `#rrggbb` or `rrggbb`, any case. */
        fun fromHex(hex: String): Rgb255 {
            val digits = hex.removePrefix("#")
            require(digits.length == 6 && digits.all { it.digitToIntOrNull(16) != null }) {
                "Not a #rrggbb colour: $hex"
            }
            val v = digits.toInt(16)
            return Rgb255((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)
        }

        /** Rounds half up, as Math.round does in the reference, and clamps to 0..255. */
        fun ofRounded(r: Double, g: Double, b: Double): Rgb255 = Rgb255(channel(r), channel(g), channel(b))

        private fun channel(v: Double): Int = v.coerceIn(0.0, 255.0).roundToInt()

        private fun pair(v: Int): String = v.toString(16).padStart(2, '0')
    }
}

/** Lightness 0..1, chroma, hue in degrees 0..360. */
data class Oklch(val l: Double, val c: Double, val h: Double)

/** The thirteen live roles. [key] is the name the reference uses for the role. */
enum class UiRole(val key: String) {
    LUM("lum"),
    ACCENT("accent"),
    DEPTH("depth"),
    SPEC("spec"),
    INK("ink"),
    INK2("ink-2"),
    INK3("ink-3"),
    LIFTED("lifted"),
    RAISED("raised"),
    PLANE("plane"),
    CANVAS("canvas"),
    VOID("void"),
    ON_SOLID("on-solid"),
    ;

    /** Surfaces, and the ink that sits on the one solid action. */
    val isGround: Boolean
        get() = when (this) {
            VOID, CANVAS, PLANE, RAISED, LIFTED, ON_SOLID -> true
            else -> false
        }

    val isWord: Boolean
        get() = this == INK || this == INK2 || this == INK3
}

/** A full set of interface colours, free of any UI toolkit. */
data class UiPaletteRgb(
    val lum: Rgb255,
    val accent: Rgb255,
    val depth: Rgb255,
    val spec: Rgb255,
    val ink: Rgb255,
    val ink2: Rgb255,
    val ink3: Rgb255,
    val lifted: Rgb255,
    val raised: Rgb255,
    val plane: Rgb255,
    val canvas: Rgb255,
    val void: Rgb255,
    val onSolid: Rgb255,
) {
    operator fun get(role: UiRole): Rgb255 = when (role) {
        UiRole.LUM -> lum
        UiRole.ACCENT -> accent
        UiRole.DEPTH -> depth
        UiRole.SPEC -> spec
        UiRole.INK -> ink
        UiRole.INK2 -> ink2
        UiRole.INK3 -> ink3
        UiRole.LIFTED -> lifted
        UiRole.RAISED -> raised
        UiRole.PLANE -> plane
        UiRole.CANVAS -> canvas
        UiRole.VOID -> void
        UiRole.ON_SOLID -> onSolid
    }

    fun replacing(role: UiRole, value: Rgb255): UiPaletteRgb = when (role) {
        UiRole.LUM -> copy(lum = value)
        UiRole.ACCENT -> copy(accent = value)
        UiRole.DEPTH -> copy(depth = value)
        UiRole.SPEC -> copy(spec = value)
        UiRole.INK -> copy(ink = value)
        UiRole.INK2 -> copy(ink2 = value)
        UiRole.INK3 -> copy(ink3 = value)
        UiRole.LIFTED -> copy(lifted = value)
        UiRole.RAISED -> copy(raised = value)
        UiRole.PLANE -> copy(plane = value)
        UiRole.CANVAS -> copy(canvas = value)
        UiRole.VOID -> copy(void = value)
        UiRole.ON_SOLID -> copy(onSolid = value)
    }

    inline fun mapRoles(change: (UiRole, Rgb255) -> Rgb255): UiPaletteRgb = UiPaletteRgb(
        lum = change(UiRole.LUM, lum),
        accent = change(UiRole.ACCENT, accent),
        depth = change(UiRole.DEPTH, depth),
        spec = change(UiRole.SPEC, spec),
        ink = change(UiRole.INK, ink),
        ink2 = change(UiRole.INK2, ink2),
        ink3 = change(UiRole.INK3, ink3),
        lifted = change(UiRole.LIFTED, lifted),
        raised = change(UiRole.RAISED, raised),
        plane = change(UiRole.PLANE, plane),
        canvas = change(UiRole.CANVAS, canvas),
        void = change(UiRole.VOID, void),
        onSolid = change(UiRole.ON_SOLID, onSolid),
    )
}

/** AUTO follows the place; OWN keeps one colour. */
enum class ColourWay { AUTO, OWN }

/** SKY lets the shadow colour lean towards the sky; OWN uses [ColourConfig.hue2]. */
enum class SecondColour { SKY, OWN }

/**
 * How the interface takes its colour.
 *
 * @property hour in AUTO, whether the hour may change it.
 * @property weather in AUTO, whether the weather may change it.
 * @property strength 30..140: how much colour in AUTO. 100 leaves the place exactly as tuned.
 * @property hue 0..360: the person's colour.
 * @property vivid 0..100: how vivid the person's colour is.
 * @property light whether an own colour still brightens and dims with the hour.
 */
@kotlinx.serialization.Serializable
data class ColourConfig(
    val way: ColourWay = ColourWay.AUTO,
    val hour: Boolean = true,
    val weather: Boolean = true,
    val strength: Double = 100.0,
    val hue: Double = 12.0,
    val vivid: Double = 60.0,
    val second: SecondColour = SecondColour.SKY,
    val hue2: Double = 300.0,
    val light: Boolean = true,
)

/** The interface colours of the place at each stage: alone, after the hour, after the weather. */
data class PaletteParts(
    /** After the hour and the weather. */
    val full: UiPaletteRgb,
    /** The place alone. */
    val place: UiPaletteRgb? = null,
    /** After the hour only. */
    val hour: UiPaletteRgb? = null,
    /** After the weather only. */
    val still: UiPaletteRgb? = null,
)

enum class Season(val slug: String) {
    SPRING("spring"),
    SUMMER("summer"),
    AUTUMN("autumn"),
    WINTER("winter"),
}

/** Two colours taken from a picture of the place, and the settings they amount to. */
data class SwatchSpec(
    val id: String,
    val name: String,
    val season: Season,
    val a: Rgb255,
    val b: Rgb255,
    val hue: Double,
    val vivid: Double,
    val hue2: Double,
) {
    /** [current] with this swatch chosen as the person's own colour. */
    fun toConfig(current: ColourConfig = ColourConfig()): ColourConfig = current.copy(
        way = ColourWay.OWN,
        hue = hue,
        vivid = vivid,
        second = SecondColour.OWN,
        hue2 = hue2,
    )
}

/** The place's own colours, one tuned set per season. The single source for these values. */
object SeasonPalettes {
    val Summer: UiPaletteRgb = palette(
        lum = "#C1ECA6", accent = "#CFF3B9", depth = "#4D8C7C", spec = "#F7FFF0",
        ink = "#F3FBEF", ink2 = "#D2E3CF", ink3 = "#B4C9B3",
        lifted = "#294034", raised = "#1D2F25", plane = "#14221A", canvas = "#0F1A14",
        void = "#07100B", onSolid = "#0F1A14",
    )

    val Spring: UiPaletteRgb = palette(
        lum = "#FFBFC6", accent = "#FFD2D3", depth = "#9084AB", spec = "#FFF6F1",
        ink = "#FFF4F0", ink2 = "#ECD9D6", ink3 = "#D6BFBF",
        lifted = "#43323A", raised = "#35272D", plane = "#291D22", canvas = "#21171B",
        void = "#150D10", onSolid = "#21171B",
    )

    val Autumn: UiPaletteRgb = palette(
        lum = "#FFCA6B", accent = "#FFD88F", depth = "#A96F40", spec = "#FFF7E6",
        ink = "#FFF6E8", ink2 = "#ECDCC4", ink3 = "#D6C2A4",
        lifted = "#443221", raised = "#332518", plane = "#261B11", canvas = "#1D140C",
        void = "#120B05", onSolid = "#1D140C",
    )

    val Winter: UiPaletteRgb = palette(
        lum = "#A9CCF5", accent = "#BCD9FF", depth = "#4D6FA9", spec = "#F2F8FF",
        ink = "#EFF5FF", ink2 = "#C8D7EC", ink3 = "#A6B8D2",
        lifted = "#22304A", raised = "#172338", plane = "#0F1828", canvas = "#0A1120",
        void = "#050912", onSolid = "#0A1120",
    )

    fun of(season: Season): UiPaletteRgb = when (season) {
        Season.SPRING -> Spring
        Season.SUMMER -> Summer
        Season.AUTUMN -> Autumn
        Season.WINTER -> Winter
    }

    private fun palette(
        lum: String,
        accent: String,
        depth: String,
        spec: String,
        ink: String,
        ink2: String,
        ink3: String,
        lifted: String,
        raised: String,
        plane: String,
        canvas: String,
        void: String,
        onSolid: String,
    ): UiPaletteRgb = UiPaletteRgb(
        lum = Rgb255.fromHex(lum),
        accent = Rgb255.fromHex(accent),
        depth = Rgb255.fromHex(depth),
        spec = Rgb255.fromHex(spec),
        ink = Rgb255.fromHex(ink),
        ink2 = Rgb255.fromHex(ink2),
        ink3 = Rgb255.fromHex(ink3),
        lifted = Rgb255.fromHex(lifted),
        raised = Rgb255.fromHex(raised),
        plane = Rgb255.fromHex(plane),
        canvas = Rgb255.fromHex(canvas),
        void = Rgb255.fromHex(void),
        onSolid = Rgb255.fromHex(onSolid),
    )
}

object OklchColorMath {
    private const val DEG: Double = Math.PI / 180.0

    /** Shadows outdoors are lit by the sky: blue-violet. */
    private const val SKY_HUE: Double = 278.0
    private const val SKY_LEAN: Double = 0.58

    private val seats = ConcurrentHashMap<Int, Double>()

    private class Resolved(val base: UiPaletteRgb, val config: ColourConfig, val ui: UiPaletteRgb)

    @Volatile
    private var lastResolved: Resolved? = null

    // ---- sRGB ------------------------------------------------------------------------------------

    /** sRGB transfer, encoded 0..1 to linear light. */
    fun srgbToLinear(v: Double): Double = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    /** Linear light to encoded sRGB 0..1. */
    fun linearToSrgb(v: Double): Double =
        if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055

    fun relativeLuminance(c: Rgb255): Double =
        0.2126 * linear(c.r) + 0.7152 * linear(c.g) + 0.0722 * linear(c.b)

    /** WCAG contrast, 1..21, in either order. */
    fun contrastRatio(a: Rgb255, b: Rgb255): Double {
        val x = relativeLuminance(a) + 0.05
        val y = relativeLuminance(b) + 0.05
        return max(x / y, y / x)
    }

    // ---- OKLCH -----------------------------------------------------------------------------------

    fun rgbToOklch(c: Rgb255): Oklch {
        val r = linear(c.r)
        val g = linear(c.g)
        val b = linear(c.b)
        val l = Math.cbrt(0.41222147 * r + 0.53633254 * g + 0.05144599 * b)
        val m = Math.cbrt(0.2119035 * r + 0.68069955 * g + 0.10739696 * b)
        val s = Math.cbrt(0.08830246 * r + 0.28171884 * g + 0.6299787 * b)
        val labA = 1.9779985 * l - 2.4285922 * m + 0.4505937 * s
        val labB = 0.025904 * l + 0.7827718 * m - 0.8086758 * s
        return Oklch(
            l = 0.21045426 * l + 0.79361779 * m - 0.00407205 * s,
            c = hypot(labA, labB),
            h = (atan2(labB, labA) / DEG + 360.0) % 360.0,
        )
    }

    /** Outside what a screen can show, give up chroma, never lightness. */
    fun oklchToRgb(lightness: Double, chroma: Double, hue: Double): Rgb255 {
        var c = chroma
        if (!fits(lightness, c, hue, -0.0005, 1.0005)) {
            var low = 0.0
            var high = c
            repeat(14) {
                val mid = (low + high) / 2.0
                if (fits(lightness, mid, hue, -0.0005, 1.0005)) low = mid else high = mid
            }
            c = low
        }
        val rgb = linearRgb(lightness, c, hue)
        return Rgb255.ofRounded(encoded(rgb[0]), encoded(rgb[1]), encoded(rgb[2]))
    }

    fun oklchToRgb(colour: Oklch): Rgb255 = oklchToRgb(colour.l, colour.c, colour.h)

    /**
     * The lightness at which a hue can show the most colour, within what still reads as light:
     * yellow is bright, orange and rose are deeper.
     */
    fun bestLightness(hue: Double): Double {
        val key = Math.floorMod(hue.roundToInt(), 360)
        return seats.getOrPut(key) { findSeat(key.toDouble()) }
    }

    private fun findSeat(hue: Double): Double {
        var top = 0.0
        var at = 0.8
        var l = 0.74
        while (l <= 0.90) {
            var low = 0.0
            var high = 0.3
            repeat(10) {
                val mid = (low + high) / 2.0
                if (fits(l, mid, hue, 0.0, 1.0)) low = mid else high = mid
            }
            if (low > top + 0.002) {
                top = low
                at = l
            }
            l += 0.01
        }
        return at
    }

    // ---- Palettes --------------------------------------------------------------------------------

    /** The hue of shadows: the person's second hue, or their hue leaning towards the sky. */
    fun shadeOf(hue: Double, secondOwn: Boolean, hue2: Double): Double =
        if (secondOwn) hue2 else turn(hue, SKY_HUE, SKY_LEAN)

    fun shadeOf(config: ColourConfig): Double =
        shadeOf(config.hue, config.second == SecondColour.OWN, config.hue2)

    /** A full set of interface colours from the place's own set and a configuration. */
    fun makePalette(base: UiPaletteRgb, config: ColourConfig = ColourConfig()): UiPaletteRgb {
        if (config.way != ColourWay.OWN) {
            val s = config.strength / 100.0
            if (s == 1.0) return base
            val groundGain = mix(0.45, 1.0, min(1.0, s)) * max(1.0, s * 0.85)
            return base.mapRoles { role, rgb ->
                val o = rgbToOklch(rgb)
                oklchToRgb(o.l, o.c * (if (role.isGround) groundGain else s), o.h)
            }
        }
        val v = config.vivid / 100.0
        val hue = config.hue
        val shade = shadeOf(config)
        return base.mapRoles { role, rgb ->
            val l = rgbToOklch(rgb).l
            when {
                role.isGround -> oklchToRgb(l, 0.008 + 0.026 * v, shade)
                role.isWord -> oklchToRgb(l, 0.005 + 0.014 * v, hue)
                role == UiRole.SPEC -> oklchToRgb(max(l, 0.965), 0.004 + 0.014 * v, hue)
                role == UiRole.DEPTH -> oklchToRgb(l, 0.024 + 0.085 * v, shade)
                role == UiRole.ACCENT -> oklchToRgb(max(l, 0.84), 0.02 + 0.10 * v, hue)
                else -> oklchToRgb(
                    mix(l.coerceIn(0.76, 0.88), bestLightness(hue), 0.8 * v),
                    0.02 + 0.16 * v,
                    hue,
                )
            }
        }
    }

    /** Which stage of the place's colours a configuration starts from. */
    fun pickBase(parts: PaletteParts, config: ColourConfig): UiPaletteRgb {
        val picked = if (config.way == ColourWay.OWN) {
            if (config.light) parts.full else parts.still ?: parts.place
        } else if (config.hour) {
            if (config.weather) parts.full else parts.hour
        } else {
            if (config.weather) parts.still ?: parts.place else parts.place
        }
        return picked ?: parts.full
    }

    /** [pickBase] then [makePalette]. Remembers the last answer, since most frames ask the same thing. */
    fun resolvePalette(parts: PaletteParts, config: ColourConfig = ColourConfig()): UiPaletteRgb {
        val base = pickBase(parts, config)
        val last = lastResolved
        if (last != null && last.base == base && last.config == config) return last.ui
        val ui = makePalette(base, config)
        lastResolved = Resolved(base, config, ui)
        return ui
    }

    /** Turn any two colours into the person's settings. The rest of [current] stays as it is. */
    fun fromColors(a: Rgb255, b: Rgb255? = null, current: ColourConfig = ColourConfig()): ColourConfig {
        val x = rgbToOklch(a)
        val hue = x.h.roundToInt().toDouble()
        val vivid = ((x.c - 0.02) / 0.16 * 100.0).coerceIn(0.0, 100.0).roundToInt().toDouble()
        return if (b == null) {
            current.copy(hue = hue, vivid = vivid, second = SecondColour.SKY)
        } else {
            current.copy(
                hue = hue,
                vivid = vivid,
                second = SecondColour.OWN,
                hue2 = rgbToOklch(b).h.roundToInt().toDouble(),
            )
        }
    }

    /** Three from each place, taken from the pictures themselves. */
    val SWATCHES: List<SwatchSpec> = listOf(
        swatch("dawn", "Dawn", Season.SPRING, "#ffb3bd", "#8f86b8"),
        swatch("grass", "New grass", Season.SPRING, "#b7dc8c", "#5f8f86"),
        swatch("dandelion", "Dandelion", Season.SPRING, "#ffd45e", "#8b8a5a"),
        swatch("leaf", "Leaf light", Season.SUMMER, "#9fe08a", "#4f8f78"),
        swatch("stream", "Stream", Season.SUMMER, "#86d8d6", "#4a86a0"),
        swatch("hydrangea", "Hydrangea", Season.SUMMER, "#aab6ff", "#6a72b8"),
        swatch("ginkgo", "Ginkgo", Season.AUTUMN, "#ffc94a", "#9a7a86"),
        swatch("persimmon", "Persimmon", Season.AUTUMN, "#ff9d66", "#8d6a92"),
        swatch("violet", "Violet hour", Season.AUTUMN, "#cdb0ff", "#7467b0"),
        swatch("ice", "Moonlit ice", Season.WINTER, "#a9ccf5", "#4d6fa9"),
        swatch("frost", "Frost flower", Season.WINTER, "#dfe8f2", "#76879c"),
        swatch("lamp", "Lit window", Season.WINTER, "#ffb877", "#6c6f9e"),
    )

    // ---- Inside ----------------------------------------------------------------------------------

    private fun swatch(id: String, name: String, season: Season, a: String, b: String): SwatchSpec {
        val first = Rgb255.fromHex(a)
        val second = Rgb255.fromHex(b)
        val config = fromColors(first, second)
        return SwatchSpec(id, name, season, first, second, config.hue, config.vivid, config.hue2)
    }

    private fun linear(channel: Int): Double = srgbToLinear(channel / 255.0)

    private fun encoded(linear: Double): Double = linearToSrgb(linear.coerceIn(0.0, 1.0)) * 255.0

    private fun fits(l: Double, c: Double, h: Double, low: Double, high: Double): Boolean {
        val rgb = linearRgb(l, c, h)
        return rgb[0] > low && rgb[0] < high && rgb[1] > low && rgb[1] < high && rgb[2] > low && rgb[2] < high
    }

    private fun linearRgb(lightness: Double, chroma: Double, hue: Double): DoubleArray {
        val a = chroma * cos(hue * DEG)
        val b = chroma * sin(hue * DEG)
        val l = cube(lightness + 0.39633778 * a + 0.21580376 * b)
        val m = cube(lightness - 0.10556135 * a - 0.06385417 * b)
        val s = cube(lightness - 0.08948418 * a - 1.29148555 * b)
        return doubleArrayOf(
            4.07674166 * l - 3.30771159 * m + 0.23096993 * s,
            -1.268438 * l + 2.6097574 * m - 0.3413194 * s,
            -0.00419609 * l - 0.70341861 * m + 1.7076147 * s,
        )
    }

    private fun cube(v: Double): Double = v * v * v

    /** From hue [a] towards hue [b], the short way round. */
    private fun turn(a: Double, b: Double, t: Double): Double {
        val d = ((b - a + 540.0) % 360.0) - 180.0
        return (a + d * t + 360.0) % 360.0
    }

    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t
}
