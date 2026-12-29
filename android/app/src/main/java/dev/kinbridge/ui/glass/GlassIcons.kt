package dev.kinbridge.ui.glass

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The app's own icons: a 24 dp square, one 1.5 stroke, round caps and joins. Each is built the first
 * time it is used and kept. They are drawn in white and take their colour from a tint.
 */
object GlassIcons {
    /** The bead, with the light lying in its lower half. */
    val Presence: ImageVector by lazy {
        icon("Presence") {
            circle(12f, 12f, 8.25f)
            moveTo(7.2f, 14.1f)
            curveTo(8.6f, 17.1f, 15.4f, 17.1f, 16.8f, 14.1f)
        }
    }

    val Almanac: ImageVector by lazy {
        icon("Almanac") {
            roundRect(4.25f, 5.25f, 19.75f, 19.75f, 2.75f)
            line(4.25f, 9.75f, 19.75f, 9.75f)
            line(8.25f, 3.5f, 8.25f, 6.75f)
            line(15.75f, 3.5f, 15.75f, 6.75f)
            circle(12f, 14.75f, 1.75f)
        }
    }

    /** A pencil. */
    val Studio: ImageVector by lazy {
        icon("Studio") {
            moveTo(4.75f, 19.25f)
            lineTo(5.75f, 15.25f)
            lineTo(15.6f, 5.4f)
            curveTo(16.4f, 4.6f, 17.7f, 4.6f, 18.6f, 5.4f)
            curveTo(19.4f, 6.3f, 19.4f, 7.6f, 18.6f, 8.4f)
            lineTo(8.75f, 18.25f)
            close()
            line(13.6f, 7.4f, 16.6f, 10.4f)
        }
    }

    /** Two sliders. */
    val Settings: ImageVector by lazy {
        icon("Settings") {
            line(4f, 8f, 12.25f, 8f)
            circle(14.5f, 8f, 2.25f)
            line(16.75f, 8f, 20f, 8f)
            line(4f, 16f, 7.25f, 16f)
            circle(9.5f, 16f, 2.25f)
            line(11.75f, 16f, 20f, 16f)
        }
    }

    val Chat: ImageVector by lazy {
        icon("Chat") {
            moveTo(6.75f, 4.75f)
            lineTo(17.25f, 4.75f)
            turnTo(2.5f, 19.75f, 7.25f)
            lineTo(19.75f, 13.75f)
            turnTo(2.5f, 17.25f, 16.25f)
            lineTo(12.25f, 16.25f)
            lineTo(8.25f, 19.5f)
            lineTo(8.25f, 16.25f)
            lineTo(6.75f, 16.25f)
            turnTo(2.5f, 4.25f, 13.75f)
            lineTo(4.25f, 7.25f)
            turnTo(2.5f, 6.75f, 4.75f)
            close()
        }
    }

    val Voice: ImageVector by lazy {
        icon("Voice") {
            roundRect(9f, 3.5f, 15f, 14f, 3f)
            moveTo(5.75f, 11.25f)
            arcTo(6.25f, 6.25f, 0f, false, false, 18.25f, 11.25f)
            line(12f, 17.5f, 12f, 20.5f)
        }
    }

    val Send: ImageVector by lazy {
        icon("Send", mirrored = true) {
            moveTo(4.25f, 11.25f)
            lineTo(19.75f, 4.25f)
            lineTo(14.25f, 19.75f)
            lineTo(11f, 13f)
            close()
            line(11f, 13f, 19.75f, 4.25f)
        }
    }

    val Stop: ImageVector by lazy {
        icon("Stop") { roundRect(6.5f, 6.5f, 17.5f, 17.5f, 2.5f) }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") {
            line(12f, 5f, 12f, 19f)
            line(5f, 12f, 19f, 12f)
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            line(6.5f, 6.5f, 17.5f, 17.5f)
            line(17.5f, 6.5f, 6.5f, 17.5f)
        }
    }

    val Back: ImageVector by lazy {
        icon("Back", mirrored = true) {
            line(19.25f, 12f, 5f, 12f)
            moveTo(11f, 6f)
            lineTo(5f, 12f)
            lineTo(11f, 18f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight", mirrored = true) {
            moveTo(9.5f, 6f)
            lineTo(15.5f, 12f)
            lineTo(9.5f, 18f)
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            circle(10.75f, 10.75f, 6f)
            line(15.1f, 15.1f, 19.5f, 19.5f)
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            moveTo(4.75f, 12.75f)
            lineTo(9.75f, 17.5f)
            lineTo(19.25f, 7f)
        }
    }

    val Warning: ImageVector by lazy {
        icon("Warning") {
            moveTo(10.6f, 5.3f)
            curveTo(11.2f, 4.2f, 12.8f, 4.2f, 13.4f, 5.3f)
            lineTo(20.1f, 17.2f)
            curveTo(20.7f, 18.3f, 19.9f, 19.6f, 18.7f, 19.6f)
            lineTo(5.3f, 19.6f)
            curveTo(4.1f, 19.6f, 3.3f, 18.3f, 3.9f, 17.2f)
            close()
            line(12f, 9.5f, 12f, 13.25f)
            dot(12f, 16.25f)
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield") {
            moveTo(12f, 3.75f)
            lineTo(18.75f, 6.25f)
            lineTo(18.75f, 11.5f)
            curveTo(18.75f, 15.8f, 16f, 18.9f, 12f, 20.4f)
            curveTo(8f, 18.9f, 5.25f, 15.8f, 5.25f, 11.5f)
            lineTo(5.25f, 6.25f)
            close()
        }
    }

    /** Everything held still: a stop sign with a pause in it. */
    val Freeze: ImageVector by lazy {
        icon("Freeze") {
            moveTo(8.6f, 3.75f)
            lineTo(15.4f, 3.75f)
            lineTo(20.25f, 8.6f)
            lineTo(20.25f, 15.4f)
            lineTo(15.4f, 20.25f)
            lineTo(8.6f, 20.25f)
            lineTo(3.75f, 15.4f)
            lineTo(3.75f, 8.6f)
            close()
            line(9.75f, 9f, 9.75f, 15f)
            line(14.25f, 9f, 14.25f, 15f)
        }
    }

    val Bluetooth: ImageVector by lazy {
        icon("Bluetooth") {
            moveTo(7f, 7.5f)
            lineTo(17f, 16.5f)
            lineTo(12f, 20.5f)
            lineTo(12f, 3.5f)
            lineTo(17f, 7.5f)
            lineTo(7f, 16.5f)
        }
    }

    val Heart: ImageVector by lazy {
        icon("Heart") {
            moveTo(12f, 19.25f)
            curveTo(7.5f, 16f, 4.25f, 13f, 4.25f, 9.4f)
            curveTo(4.25f, 6.9f, 6.1f, 5.25f, 8.2f, 5.25f)
            curveTo(9.8f, 5.25f, 11.2f, 6.1f, 12f, 7.5f)
            curveTo(12.8f, 6.1f, 14.2f, 5.25f, 15.8f, 5.25f)
            curveTo(17.9f, 5.25f, 19.75f, 6.9f, 19.75f, 9.4f)
            curveTo(19.75f, 13f, 16.5f, 16f, 12f, 19.25f)
            close()
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            moveTo(19.5f, 12f)
            arcTo(7.5f, 7.5f, 0f, true, true, 17.3f, 6.7f)
            lineTo(19.5f, 8.9f)
            moveTo(19.5f, 4.75f)
            lineTo(19.5f, 8.9f)
            lineTo(15.35f, 8.9f)
        }
    }

    val Location: ImageVector by lazy {
        icon("Location") {
            moveTo(12f, 20.5f)
            curveTo(8f, 16.5f, 5.5f, 13.4f, 5.5f, 10f)
            arcTo(6.5f, 6.5f, 0f, false, true, 18.5f, 10f)
            curveTo(18.5f, 13.4f, 16f, 16.5f, 12f, 20.5f)
            close()
            circle(12f, 10f, 2.4f)
        }
    }

    val Sun: ImageVector by lazy {
        icon("Sun") {
            circle(12f, 12f, 3.75f)
            line(12f, 3.25f, 12f, 5.25f)
            line(12f, 18.75f, 12f, 20.75f)
            line(3.25f, 12f, 5.25f, 12f)
            line(18.75f, 12f, 20.75f, 12f)
            line(5.81f, 5.81f, 7.23f, 7.23f)
            line(16.77f, 16.77f, 18.19f, 18.19f)
            line(18.19f, 5.81f, 16.77f, 7.23f)
            line(7.23f, 16.77f, 5.81f, 18.19f)
        }
    }

    val Moon: ImageVector by lazy {
        icon("Moon") {
            moveTo(19.5f, 14.2f)
            arcTo(8f, 8f, 0f, true, true, 9.8f, 4.5f)
            arcTo(7f, 7f, 0f, false, false, 19.5f, 14.2f)
            close()
        }
    }

    val Cloud: ImageVector by lazy {
        icon("Cloud") { cloud(0f) }
    }

    val Rain: ImageVector by lazy {
        icon("Rain") {
            cloud(-2.5f)
            line(8.5f, 18.25f, 7.75f, 20.5f)
            line(12.4f, 18.25f, 11.65f, 20.5f)
            line(16.3f, 18.25f, 15.55f, 20.5f)
        }
    }

    /** A six-armed flake. */
    val Snow: ImageVector by lazy {
        icon("Snow") {
            line(12f, 4f, 12f, 20f)
            line(5.07f, 8f, 18.93f, 16f)
            line(5.07f, 16f, 18.93f, 8f)
            branch(9.75f, 5.5f, 12f, 7.5f, 14.25f, 5.5f)
            branch(16.5f, 6.8f, 15.9f, 9.75f, 18.75f, 10.7f)
            branch(18.75f, 13.3f, 15.9f, 14.25f, 16.5f, 17.2f)
            branch(14.25f, 18.5f, 12f, 16.5f, 9.75f, 18.5f)
            branch(7.5f, 17.2f, 8.1f, 14.25f, 5.25f, 13.3f)
            branch(5.25f, 10.7f, 8.1f, 9.75f, 7.5f, 6.8f)
        }
    }

    val Menu: ImageVector by lazy {
        icon("Menu") {
            line(4.75f, 7f, 19.25f, 7f)
            line(4.75f, 12f, 19.25f, 12f)
            line(4.75f, 17f, 14.25f, 17f)
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            roundRect(5.25f, 10.5f, 18.75f, 19.75f, 2.5f)
            moveTo(8.25f, 10.5f)
            lineTo(8.25f, 7.75f)
            arcTo(3.75f, 3.75f, 0f, false, true, 15.75f, 7.75f)
            lineTo(15.75f, 10.5f)
            line(12f, 14f, 12f, 16.25f)
        }
    }
}

/** One of [GlassIcons] in a colour. Without a [contentDescription] it is decoration. */
@Composable
fun GlassIcon(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Image(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = remember(tint) { ColorFilter.tint(tint) },
    )
}

private fun icon(name: String, mirrored: Boolean = false, draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = "GlassIcons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = mirrored,
    ).path(
        fill = null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = draw,
    ).build()

private fun PathBuilder.line(x0: Float, y0: Float, x1: Float, y1: Float) {
    moveTo(x0, y0)
    lineTo(x1, y1)
}

private fun PathBuilder.branch(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
    moveTo(x0, y0)
    lineTo(x1, y1)
    lineTo(x2, y2)
}

/** A stroke too short to see as one: the round cap makes it a dot. */
private fun PathBuilder.dot(x: Float, y: Float) {
    line(x, y, x, y + 0.01f)
}

/** A quarter turn to the right with radius [r], ending at [x], [y]. */
private fun PathBuilder.turnTo(r: Float, x: Float, y: Float) {
    arcTo(r, r, 0f, false, true, x, y)
}

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, false, true, cx + r, cy)
    arcTo(r, r, 0f, false, true, cx - r, cy)
    close()
}

private fun PathBuilder.roundRect(left: Float, top: Float, right: Float, bottom: Float, r: Float) {
    moveTo(left + r, top)
    lineTo(right - r, top)
    turnTo(r, right, top + r)
    lineTo(right, bottom - r)
    turnTo(r, right - r, bottom)
    lineTo(left + r, bottom)
    turnTo(r, left, bottom - r)
    lineTo(left, top + r)
    turnTo(r, left + r, top)
    close()
}

private fun PathBuilder.cloud(dy: Float) {
    moveTo(7f, 18f + dy)
    arcTo(4f, 4f, 0f, false, true, 6.4f, 10.05f + dy)
    arcTo(5.75f, 5.75f, 0f, false, true, 17.3f, 9.6f + dy)
    arcTo(4.25f, 4.25f, 0f, false, true, 17f, 18f + dy)
    close()
}
