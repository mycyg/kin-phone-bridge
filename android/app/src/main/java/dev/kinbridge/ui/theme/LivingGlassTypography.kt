package dev.kinbridge.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Lining figures of one width, so a number that changes does not shift its neighbours. */
private const val NumeralFeatures = "tnum, lnum"

/**
 * The optical type scale. Only the four families can be swapped; sizes and line heights are fixed so
 * that every page keeps the same rhythm. Copying with another family rebuilds the styles.
 *
 * @property displayFamily numerals and scene names.
 * @property voiceFamily the words that are spoken: letters, diary, dialogue.
 * @property chromeFamily labels, buttons, running interface text.
 * @property microFamily instrument captions, timers, code.
 */
@Immutable
data class LivingGlassTypography(
    val displayFamily: FontFamily = FontFamily.Serif,
    val voiceFamily: FontFamily = FontFamily.Serif,
    val chromeFamily: FontFamily = FontFamily.SansSerif,
    val microFamily: FontFamily = FontFamily.Monospace,
) {
    /** The dial readout. */
    val numeralL: TextStyle = style(displayFamily, 46.sp, 42.sp, (-0.018).em, features = NumeralFeatures)

    /** Scene name. */
    val title1: TextStyle = style(displayFamily, 37.8.sp, 47.sp, (-0.008).em)

    /** Reader title. */
    val title2: TextStyle = style(displayFamily, 27.sp, 34.sp, (-0.008).em)

    /** Instrument title. */
    val title3: TextStyle = style(displayFamily, 22.sp, 28.sp, (-0.008).em)

    /** Letters, diary, the latest thought. */
    val voiceL: TextStyle = style(voiceFamily, 19.sp, 32.sp, 0.em)

    /** Dialogue. */
    val voiceM: TextStyle = style(voiceFamily, 16.5.sp, 27.sp, 0.em)

    val body: TextStyle = style(chromeFamily, 14.5.sp, 22.5.sp, 0.006.em)

    val label: TextStyle = style(chromeFamily, 13.sp, 18.sp, 0.006.em, weight = FontWeight.Medium)

    /** The smallest size for running text. */
    val small: TextStyle = style(chromeFamily, 12.sp, 16.sp, 0.006.em)

    /** Instrument captions only. */
    val micro: TextStyle = style(microFamily, 10.5.sp, 14.sp, 0.17.em, features = NumeralFeatures)

    private fun style(
        family: FontFamily,
        size: TextUnit,
        lineHeight: TextUnit,
        tracking: TextUnit,
        weight: FontWeight = FontWeight.Normal,
        features: String? = null,
    ): TextStyle = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontStyle = FontStyle.Normal,
        fontSize = size,
        lineHeight = lineHeight,
        letterSpacing = tracking,
        fontFeatureSettings = features,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
}

/** Any style, set with numeral figures: dates, prices, timers. */
fun TextStyle.withNumerals(): TextStyle = copy(fontFeatureSettings = NumeralFeatures)
