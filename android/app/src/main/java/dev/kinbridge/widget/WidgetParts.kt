package dev.kinbridge.widget

import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.kinbridge.R
import dev.kinbridge.ui.openKinIntent
import dev.kinbridge.ui.theme.keepLastLine

@Composable
internal fun GlanceModifier.opens(target: String, taskId: String? = null): GlanceModifier =
    clickable(actionStartActivity(openKinIntent(LocalContext.current, target, taskId)))

/** A quiet line of the interface. */
@Composable
internal fun Small(text: String, color: Color, modifier: GlanceModifier = GlanceModifier, lines: Int = 1) =
    Text(if (lines > 1) keepLastLine(text) else text, modifier, TextStyle(ColorProvider(color), 12.5.sp, FontWeight.Medium), maxLines = lines)

/** Words of hers, or the one thing a window is about. */
@Composable
internal fun Spoken(text: String, color: Color, lines: Int, modifier: GlanceModifier = GlanceModifier, size: Float = 15.5f, align: TextAlign = TextAlign.Start) =
    Text(if (lines > 1) keepLastLine(text) else text, modifier, TextStyle(ColorProvider(color), size.sp, fontFamily = FontFamily.SansSerif, textAlign = align), maxLines = lines)

/** How much larger than usual somebody reads. */
internal val largerWords: Float @Composable get() = LocalContext.current.resources.configuration.fontScale.coerceIn(1f, 1.6f)

/** Her bead with the hour of the clock in it. */
@Composable
internal fun BeadWithTime(bead: ImageProvider, side: Dp) {
    val context = LocalContext.current
    Box(GlanceModifier.size(side), Alignment.Center) {
        Image(bead, null, GlanceModifier.size(side))
        val clock = RemoteViews(context.packageName, R.layout.widget_clock)
        clock.setTextViewTextSize(R.id.widget_clock, TypedValue.COMPLEX_UNIT_DIP, side.value * 0.235f)
        AndroidRemoteViews(clock)
    }
}

/** A key as high as a thumb, with one word on it. */
@Composable
internal fun Key(word: String, color: Color, height: Dp, modifier: GlanceModifier) {
    Box(modifier.height(height).background(ImageProvider(R.drawable.widget_key)), Alignment.Center) {
        Text(word, style = TextStyle(ColorProvider(color), 13.5.sp, FontWeight.Medium, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** Who asks: the letter of a helper in a round of glass. */
@Composable
internal fun Letter(letter: String, color: Color) {
    Box(GlanceModifier.size(26.dp).background(ImageProvider(R.drawable.widget_letter)), Alignment.Center) {
        Text(letter, style = TextStyle(ColorProvider(color), 12.sp, FontWeight.Medium, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** A small warm point beside words that say why it is there. */
@Composable
internal fun WaitingPoint(says: String) = Image(ImageProvider(R.drawable.widget_waits), null, GlanceModifier.size(7.dp).semantics { contentDescription = says })

/** How high the window is, less the room its edges take. */
internal val innerHeight: Dp @Composable get() = LocalSize.current.height - 24.dp
