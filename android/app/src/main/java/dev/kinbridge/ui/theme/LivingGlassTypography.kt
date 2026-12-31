package dev.kinbridge.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Lining figures of one width, so a number that changes does not shift its neighbours. */
private const val NumeralFeatures = "tnum, lnum"

/**
 * The type scale. Only the families can be swapped; sizes and line heights are fixed so that every
 * page keeps the same rhythm.
 *
 * @property displayFamily titles.
 * @property numeralFamily clocks, counts and dials.
 * @property voiceFamily the words that are spoken: letters, diary, dialogue.
 * @property chromeFamily labels, buttons, running interface text.
 */
@Immutable
data class LivingGlassTypography(
    val displayFamily: FontFamily = FontFamily.SansSerif,
    val voiceFamily: FontFamily = FontFamily.SansSerif,
    val numeralFamily: FontFamily = FontFamily.SansSerif,
    val chromeFamily: FontFamily = FontFamily.SansSerif,
) {
    fun numeral(style: TextStyle) = style.copy(fontFamily = numeralFamily, fontFeatureSettings = NumeralFeatures)

    /** The dial readout. */
    val numeralL: TextStyle = style(numeralFamily, 46.sp, 46.sp, (-0.018).em, LineBreak.Heading, features = NumeralFeatures)

    /** Scene name, the date of a page. */
    val title1: TextStyle = style(displayFamily, 37.8.sp, 47.sp, (-0.008).em, LineBreak.Heading)

    /** The title of a page or of what one reads. */
    val title2: TextStyle = style(displayFamily, 27.sp, 35.sp, (-0.004).em, LineBreak.Heading)

    /** The title of one thing. */
    val title3: TextStyle = style(displayFamily, 20.sp, 27.sp, 0.em, LineBreak.Heading)

    /** Letters, diary, the latest thought. */
    val voiceL: TextStyle = style(voiceFamily, 19.sp, 32.sp, 0.em, LineBreak.Paragraph)

    /** Dialogue. */
    val voiceM: TextStyle = style(voiceFamily, 16.5.sp, 27.sp, 0.em, LineBreak.Paragraph)

    val body: TextStyle = style(chromeFamily, 14.5.sp, 22.5.sp, 0.006.em, LineBreak.Paragraph)

    val label: TextStyle = style(chromeFamily, 13.sp, 18.sp, 0.006.em, LineBreak.Heading, FontWeight.Medium)

    /** The smallest size for running text. */
    val small: TextStyle = style(chromeFamily, 12.sp, 17.sp, 0.006.em, LineBreak.Heading)

    /** The quiet name above a group. */
    val micro: TextStyle = style(chromeFamily, 12.sp, 17.sp, 0.04.em, LineBreak.Heading, FontWeight.Medium)

    private fun style(
        family: FontFamily,
        size: TextUnit,
        lineHeight: TextUnit,
        tracking: TextUnit,
        lineBreak: LineBreak,
        weight: FontWeight = FontWeight.Normal,
        features: String? = null,
    ): TextStyle = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontStyle = FontStyle.Normal,
        fontSize = size,
        lineHeight = lineHeight,
        letterSpacing = tracking,
        lineBreak = lineBreak,
        fontFeatureSettings = features,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
}

/** Any style, set with numeral figures: dates, prices, timers. */
fun TextStyle.withNumerals(): TextStyle = copy(fontFeatureSettings = NumeralFeatures)
