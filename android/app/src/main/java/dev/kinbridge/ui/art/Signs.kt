package dev.kinbridge.ui.art

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme

/**
 * What a helper is known by: its maker's sign, or the first [letter] of its name, the fine [line]
 * around its glass, and the [light] that is on inside while it works or is chosen.
 */
@Immutable
class HelperSign internal constructor(internal val brand: Brand?, val letter: String, val line: Color, val light: Color)

internal enum class Brand(private val drawing: String) {
    CLAUDE(ClaudeSign), OPENAI(OpenAiSign), ANTIGRAVITY(AntigravitySign), GEMINI(GeminiSign), DEEPSEEK(DeepSeekSign);

    /** In a field of 24, filled by the even-odd rule. The flags of an arc have to stand apart here: glued together, as SVG allows, they are misread. */
    val path: Path by lazy { PathParser().parsePathString(drawing).toPath().apply { fillType = PathFillType.EvenOdd } }
}

private val claude = Regex("claude|opus|sonnet|haiku|fable", RegexOption.IGNORE_CASE)
private val openAi = Regex("codex|gpt|astra|openai|\\bo[134]\\b", RegexOption.IGNORE_CASE)
private val antigravity = Regex("agy|antigravity", RegexOption.IGNORE_CASE)
private val gemini = Regex("gemini|neon|hydrogen", RegexOption.IGNORE_CASE)
private val deepSeek = Regex("deepseek", RegexOption.IGNORE_CASE)

internal fun brandOf(id: String): Brand? = when {
    claude in id -> Brand.CLAUDE
    openAi in id -> Brand.OPENAI
    antigravity in id -> Brand.ANTIGRAVITY
    gemini in id -> Brand.GEMINI
    deepSeek in id -> Brand.DEEPSEEK
    else -> null
}

/** The same helper has the same sign and colours everywhere, also one that somebody added. */
internal fun signOf(id: String, letter: String, colors: LivingGlassColors): HelperSign = with(colors) {
    when (val brand = brandOf(id)) {
        Brand.CLAUDE -> HelperSign(brand, letter, whoClaude, litClaude)
        Brand.OPENAI -> HelperSign(brand, letter, whoCodex, litCodex)
        Brand.ANTIGRAVITY -> HelperSign(brand, letter, whoAgy, litAgy)
        Brand.GEMINI -> HelperSign(brand, letter, whoGemini, litGemini)
        Brand.DEEPSEEK -> HelperSign(brand, letter, whoDeepSeek, litDeepSeek)
        null -> {
            val (line, light) = whoOthers[id.sumOf { it.code } % whoOthers.size]
            HelperSign(null, letter, line, light)
        }
    }
}

@Composable
fun rememberSign(id: String, letter: String): HelperSign {
    val colors = LivingGlassTheme.colors
    return remember(id, letter, colors) { signOf(id, letter, colors) }
}

/** The sign, [side] wide, around ([x], [y]). */
internal fun DrawScope.drawSign(brand: Brand, x: Float, y: Float, side: Float, colour: Color, alpha: Float = 1f) {
    val factor = side / Field
    withTransform({
        translate(x - side / 2f, y - side / 2f)
        scale(factor, factor, Offset.Zero)
    }) { drawPath(brand.path, colour, alpha) }
}

private const val Field = 24f

/* Brand paths from Lobe Icons (https://github.com/lobehub/lobe-icons)
MIT License

Copyright (c) 2023 LobeHub

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
private const val ClaudeSign =
    "M4.709 15.955l4.72-2.647.08-.23-.08-.128H9.2l-.79-.048-2.698-.073-2.339-.097-2.266-.122-.571-.121L0 11.784l.055-.352.48-.321.686.06 1.52.103 2.278.158" +
        " 1.652.097 2.449.255h.389l.055-.157-.134-.098-.103-.097-2.358-1.596-2.552-1.688-1.336-.972-.724-.491-.364-.462-.158-1.008.656-.722.881.06.225.061.893." +
        "686 1.908 1.476 2.491 1.833.365.304.145-.103.019-.073-.164-.274-1.355-2.446-1.446-2.49-.644-1.032-.17-.619a2.97 2.97 0 0 1 -.104 -.729L6.283.134 6.696" +
        " 0l.996.134.42.364.62 1.414 1.002 2.229 1.555 3.03.456.898.243.832.091.255h.158V9.01l.128-1.706.237-2.095.23-2.695.08-.76.376-.91.747-.492.584.28.48.6" +
        "85-.067.444-.286 1.851-.559 2.903-.364 1.942h.212l.243-.242.985-1.306 1.652-2.064.73-.82.85-.904.547-.431h1.033l.76 1.129-.34 1.166-1.064 1.347-.881 1" +
        ".142-1.264 1.7-.79 1.36.073.11.188-.02 2.856-.606 1.543-.28 1.841-.315.833.388.091.395-.328.807-1.969.486-2.309.462-3.439.813-.042.03.049.061 1.549.14" +
        "6.662.036h1.622l3.02.225.79.522.474.638-.079.485-1.215.62-1.64-.389-3.829-.91-1.312-.329h-.182v.11l1.093 1.068 2.006 1.81 2.509 2.33.127.578-.322.455-" +
        ".34-.049-2.205-1.657-.851-.747-1.926-1.62h-.128v.17l.444.649 2.345 3.521.122 1.08-.17.353-.608.213-.668-.122-1.374-1.925-1.415-2.167-1.143-1.943-.14.0" +
        "8-.674 7.254-.316.37-.729.28-.607-.461-.322-.747.322-1.476.389-1.924.315-1.53.286-1.9.17-.632-.012-.042-.14.018-1.434 1.967-2.18 2.945-1.726 1.845-.41" +
        "4.164-.717-.37.067-.662.401-.589 2.388-3.036 1.44-1.882.93-1.086-.006-.158h-.055L4.132 18.56l-1.13.146-.487-.456.061-.746.231-.243 1.908-1.312-.006.00" +
        "6z"
private const val OpenAiSign =
    "M9.205 8.658v-2.26c0-.19.072-.333.238-.428l4.543-2.616c.619-.357 1.356-.523 2.117-.523 2.854 0 4.662 2.212 4.662 4.566 0 .167 0 .357-.024.547l-4.71-2." +
        "759a.797 .797 0 0 0 -.856 0l-5.97 3.473zm10.609 8.8V12.06c0-.333-.143-.57-.429-.737l-5.97-3.473 1.95-1.118a.433 .433 0 0 1 .476 0l4.543 2.617c1.309.76" +
        " 2.189 2.378 2.189 3.948 0 1.808-1.07 3.473-2.76 4.163zM7.802 12.703l-1.95-1.142c-.167-.095-.239-.238-.239-.428V5.899c0-2.545 1.95-4.472 4.591-4.472 1" +
        " 0 1.927.333 2.712.928L8.23 5.067c-.285.166-.428.404-.428.737v6.898zM12 15.128l-2.795-1.57v-3.33L12 8.658l2.795 1.57v3.33L12 15.128zm1.796 7.23c-1 0-1" +
        ".927-.332-2.712-.927l4.686-2.712c.285-.166.428-.404.428-.737v-6.898l1.974 1.142c.167.095.238.238.238.428v5.233c0 2.545-1.974 4.472-4.614 4.472zm-5.637" +
        "-5.303l-4.544-2.617c-1.308-.761-2.188-2.378-2.188-3.948A4.482 4.482 0 0 1 4.21 6.327v5.423c0 .333.143.571.428.738l5.947 3.449-1.95 1.118a.432 .432 0 0" +
        " 1 -.476 0zm-.262 3.9c-2.688 0-4.662-2.021-4.662-4.519 0-.19.024-.38.047-.57l4.686 2.71c.286.167.571.167.856 0l5.97-3.448v2.26c0 .19-.07.333-.237.428l" +
        "-4.543 2.616c-.619.357-1.356.523-2.117.523zm5.899 2.83a5.947 5.947 0 0 0 5.827 -4.756C22.287 18.339 24 15.84 24 13.296c0-1.665-.713-3.282-1.998-4.448." +
        "119-.5.19-.999.19-1.498 0-3.401-2.759-5.947-5.946-5.947-.642 0-1.26.095-1.88.31A5.962 5.962 0 0 0 10.205 0a5.947 5.947 0 0 0 -5.827 4.757C1.713 5.447 " +
        "0 7.945 0 10.49c0 1.666.713 3.283 1.998 4.448-.119.5-.19 1-.19 1.499 0 3.401 2.759 5.946 5.946 5.946.642 0 1.26-.095 1.88-.309a5.96 5.96 0 0 0 4.162 1" +
        ".713z"
private const val GeminiSign =
    "M20.616 10.835a14.147 14.147 0 0 1 -4.45 -3.001 14.111 14.111 0 0 1 -3.678 -6.452 .503 .503 0 0 0 -.975 0 14.134 14.134 0 0 1 -3.679 6.452 14.155 14.1" +
        "55 0 0 1 -4.45 3.001c-.65.28-1.318.505-2.002.678a.502 .502 0 0 0 0 .975c.684.172 1.35.397 2.002.677a14.147 14.147 0 0 1 4.45 3.001 14.112 14.112 0 0 1" +
        " 3.679 6.453 .502 .502 0 0 0 .975 0c.172-.685.397-1.351.677-2.003a14.145 14.145 0 0 1 3.001 -4.45 14.113 14.113 0 0 1 6.453 -3.678 .503 .503 0 0 0 0 -" +
        ".975 13.245 13.245 0 0 1 -2.003 -.678z"

/** An A of our own: two legs, and what floats between them. Until somebody puts the maker's sign here. */
private const val AntigravitySign =
    "M10.45 3.5a1.72 1.72 0 0 1 3.1 0l7.8 15.9a1.55 1.55 0 0 1 -2.8 1.35L12 7.2 5.45 20.75a1.55 1.55 0 0 1 -2.8 -1.35zM12 13.5a2.35 2.35 0 1 0 0 4.7 2.35 2.35 0 0 0 0 -4.7z"

/** A small whale of our own, until somebody puts the maker's sign here. */
private const val DeepSeekSign =
    "M1.6 12.7C1.6 8 5.4 4.9 10.2 4.9c4.5 0 7.6 2.6 8.7 6 .9-.3 1.5-1.1 1.6-2.2-1.3-.2-2.3-1.2-2.6-2.7 1.5-.3 2.8.1 3.5 1.1.5-1.1 1.5-1.8 2.8-1.7.1 1.8-.8 " +
        "3-2.2 3.5.2 5.6-4.2 10.3-11 10.3-5.6 0-9.4-2.5-9.4-6.5zM6.6 10.1a1.15 1.15 0 1 0 0 2.3 1.15 1.15 0 0 0 0 -2.3zM2.9 14.1c2.5 2.2 6.3 2.9 10.1 1.5-2.3 2" +
        ".4-5.5 3-8.1 1.3-1.1-.7-1.8-1.7-2-2.8z"
