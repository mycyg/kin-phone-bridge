package dev.kinbridge.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as NativeFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import dev.kinbridge.R

enum class FontPack(val id: String, val label: String, val note: String) {
    MUYAO("muyao", "沐光手笺", "沐瑶软笔 · 霞鹜文楷"),
    SUIXIN("suixin", "随心手写", "沐瑶随心手写体"),
    SUNNY("sunny", "晴日手笺", "站酷快乐体 · 霞鹜文楷"),
    WENKAI("wenkai", "霞鹜文楷", "全篇霞鹜文楷"),
    CLEAN("clean", "纯净黑体", "系统黑体"),
}

data class LocalFontAvailability(val hasMuyaoSoftbrush: Boolean, val hasMuyaoSuixin: Boolean)

fun defaultPack(availability: LocalFontAvailability) =
    if (availability.hasMuyaoSoftbrush) FontPack.MUYAO else FontPack.SUNNY

fun isLocallyAvailable(pack: FontPack, availability: LocalFontAvailability) = when (pack) {
    FontPack.MUYAO -> availability.hasMuyaoSoftbrush
    FontPack.SUIXIN -> availability.hasMuyaoSuixin
    else -> true
}

fun availablePacks(availability: LocalFontAvailability) = FontPack.entries.filter { isLocallyAvailable(it, availability) }

fun normalizeFontPack(raw: String?, availability: LocalFontAvailability): FontPack =
    if (raw == "source-han") FontPack.WENKAI else FontPack.entries.find { it.id == raw } ?: defaultPack(availability)

object LivingGlassFonts {
    private const val Soft = "muyao_softbrush_regular.ttf"
    private const val Freehand = "muyao_suixin_regular.ttf"
    private var local: LocalFontAvailability? = null
    private val cache = mutableMapOf<FontPack, LivingGlassTypography>()

    @Synchronized
    private fun availability(context: Context): LocalFontAvailability {
        local?.let { return it }
        val files = runCatching { context.assets.list("local-fonts").orEmpty().toSet() }.getOrDefault(emptySet())
        return LocalFontAvailability(Soft in files, Freehand in files).also { local = it }
    }

    fun resolveFontPack(raw: String?, context: Context) = normalizeFontPack(raw, availability(context))
    fun availablePacks(context: Context) = availablePacks(availability(context))
    fun isLocallyAvailable(pack: FontPack, context: Context) = isLocallyAvailable(pack, availability(context))

    @Synchronized
    internal fun typography(pack: FontPack, context: Context): LivingGlassTypography = cache.getOrPut(pack) {
        runCatching {
            if (pack == FontPack.CLEAN) return@runCatching LivingGlassTypography()
            fun family(font: Font) = NativeFamily.Builder(font).build()
            val wenkai = family(Font.Builder(context.resources, R.font.wenkai_lite_regular).build())
            fun chain(first: NativeFamily): FontFamily {
                val builder = Typeface.CustomFallbackBuilder(first)
                if (first !== wenkai) builder.addCustomFallback(wenkai)
                return FontFamily(builder.setSystemFallback("sans-serif").build())
            }
            val display = when {
                pack == FontPack.WENKAI || !isLocallyAvailable(pack, context) -> chain(wenkai)
                pack == FontPack.SUNNY -> chain(family(Font.Builder(context.resources, R.font.zcool_kuaile_regular).build()))
                else -> {
                    val asset = if (pack == FontPack.MUYAO) Soft else Freehand
                    runCatching { chain(family(Font.Builder(context.assets, "local-fonts/$asset").build())) }
                        .getOrElse { chain(wenkai) }
                }
            }
            val voice = if (pack == FontPack.SUIXIN || pack == FontPack.WENKAI) display else chain(wenkai)
            LivingGlassTypography(displayFamily = display, voiceFamily = voice)
        }.getOrElse { LivingGlassTypography() }
    }
}

@Composable
fun rememberLivingGlassTypography(pack: FontPack): LivingGlassTypography {
    val context = LocalContext.current
    return remember(pack, context) { LivingGlassFonts.typography(pack, context) }
}
