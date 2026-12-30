package dev.kinbridge.ui.glass

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The signs of the prototype: a square of 24, one line of 1.5, round ends. Each is built the first
 * time it is used and kept. They are drawn in white and take their colour from a tint.
 */
object GlassIcons {
    // The four places. A bead and an arc of its ring, an open book, three beads joined, two sliders.
    val Presence by drawn(circle(12f, 13f, 6f), "M4.2 8.6A9 9 0 0 1 19.8 8.6")
    val Almanac by drawn("M12 7c-2.4-1.6-5.2-1.9-8-1v12.6c2.8-.9 5.6-.6 8 1 2.4-1.6 5.2-1.9 8-1V6c-2.8-.9-5.6-.6-8 1zM12 7v12.6")
    val Studio by drawn(
        circle(12f, 5.6f, 2.4f), circle(5.6f, 17f, 2.4f), circle(18.4f, 17f, 2.4f), "M10.8 7.8 6.9 14.8M13.2 7.8l3.9 7M8.2 17h7.6",
    )
    val Settings by drawn("M4 8h9M17 8h3M4 16h3M11 16h9", circle(15f, 8f, 2f), circle(9f, 16f, 2f))

    // Ways.
    val Back by drawn("M14.5 6.5 9 12l5.5 5.5", mirrored = true)
    val ChevronRight by drawn("M9.5 6.5 15 12l-5.5 5.5", mirrored = true)
    val ChevronUp by drawn("M6.5 14.5 12 9l5.5 5.5")
    val ChevronDown by drawn("M6.5 9.5 12 15l5.5-5.5")
    val Close by drawn("M7 7 17 17M17 7 7 17")
    val More by drawn(solid = circle(5.5f, 12f, 1.4f) + circle(12f, 12f, 1.4f) + circle(18.5f, 12f, 1.4f))
    val Menu by drawn("M4.75 7h14.5M4.75 12h14.5M4.75 17h9.5")
    val Outside by drawn(
        square(4f, 4f, 16f, 16f, 4.5f), "M4.3 15.5c3-3.4 5.5-3.3 8-.6 2.1-2.3 4.7-2.7 7.4-.4", circle(15.5f, 8.7f, 1.5f),
    )

    // Talking.
    val Chat by drawn("M6.75 4.75h10.5a2.5 2.5 0 0 1 2.5 2.5v6.5a2.5 2.5 0 0 1-2.5 2.5h-5l-4 3.25v-3.25h-1.5a2.5 2.5 0 0 1-2.5-2.5v-6.5a2.5 2.5 0 0 1 2.5-2.5z")
    val Chats by drawn("M6 4.5h8a2 2 0 0 1 2 2V11a2 2 0 0 1-2 2H9l-3 2.7V13a2 2 0 0 1-2-2V6.5a2 2 0 0 1 2-2zM19 8.5a2 2 0 0 1 1.5 2V15a2 2 0 0 1-2 2v2.7L15.5 17H12")
    val Voice by drawn(square(9f, 3.5f, 6f, 11f, 3f), "M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5")
    val Speak by drawn("M4.5 10.5v3M8.25 7.5v9M12 4.5v15M15.75 8v8M19.5 10.5v3")
    val Send by drawn("M12 19V5.5M6.5 11 12 5.5l5.5 5.5")
    val Stop by drawn(solid = square(7.5f, 7.5f, 9f, 9f, 2.2f))
    val Play by drawn("M8.5 6.3v11.4l9.2-5.7z", solid = "M8.5 6.3v11.4l9.2-5.7z")
    val Pause by drawn("M9 6.5v11M15 6.5v11", width = 2.6f)
    val Phones by drawn("M4.5 15v-2.5a7.5 7.5 0 0 1 15 0V15", square(3.5f, 13.5f, 4f, 6f, 1.8f), square(16.5f, 13.5f, 4f, 6f, 1.8f))
    val Mist by drawn("M3.5 8.5c2.8-2 5.6-2 8.5 0s5.7 2 8.5 0M3.5 13c2.8-2 5.6-2 8.5 0s5.7 2 8.5 0M7 17.5c1.7-1.2 3.3-1.2 5 0s3.3 1.2 5 0")
    val Reply by drawn("M9.5 6 4.5 11l5 5M4.5 11h9a6 6 0 0 1 6 6v1.5", mirrored = true)
    val Second by drawn(circle(9f, 12f, 5.5f), circle(15f, 12f, 5.5f))

    // Doing.
    val Plus by drawn("M12 5.5v13M5.5 12h13")
    val Minus by drawn("M6 12h12")
    val Check by drawn("M5.5 12.5 9.7 16.7 18.5 7.8")
    val Search by drawn(circle(11f, 11f, 6f), "M19.5 19.5l-4-4")
    val Pencil by drawn("M5 19l1-4L16 5l3 3L9 18z")
    val Copy by drawn(square(9f, 9f, 10.5f, 10.5f, 2.5f), "M6 15h-.5a2 2 0 0 1-2-2V5.5a2 2 0 0 1 2-2H13a2 2 0 0 1 2 2V6")
    val Keep by drawn("M7 4.5h10v15l-5-3.9-5 3.9z")
    val Pin by drawn("M8.5 4.5h7l-1 6 3 3.5h-11l3-3.5zM12 14v6")
    val Trash by drawn("M5 7h14M10 7V4.5h4V7M7 7l.8 12.5h8.4L17 7")
    val Away by drawn("M4 5h16v4H4zM5.5 9v8.5a2 2 0 0 0 2 2h9a2 2 0 0 0 2-2V9M10 13h4")
    val Undo by drawn("M8.5 6.5 4.5 10.5l4 4M5 10.5h9.5a4.5 4.5 0 0 1 0 9H12", mirrored = true)
    val Refresh by drawn("M19 8.5A7.5 7.5 0 0 0 5 9.5M5 5.5v4h4M5 15.5a7.5 7.5 0 0 0 14-1M19 18.5v-4h-4")
    val Attach by drawn("M18.5 11.5l-6.7 6.7a4 4 0 0 1-5.7-5.7l7.2-7.2a2.7 2.7 0 0 1 3.8 3.8l-7.1 7.1a1.3 1.3 0 0 1-1.9-1.9l6.2-6.2")
    val Link by drawn("M10 14a3.5 3.5 0 0 0 5 0l3-3a3.5 3.5 0 0 0-5-5l-1 1M14 10a3.5 3.5 0 0 0-5 0l-3 3a3.5 3.5 0 0 0 5 5l1-1")
    val Lock by drawn(square(5.5f, 10.5f, 13f, 9f, 2.5f), "M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5")
    val Branch by drawn(circle(7f, 6f, 2f), circle(7f, 18f, 2f), circle(17f, 8f, 2f), "M7 8v8M17 10c0 4-10 2-10 6")
    val Apart by drawn(square(3.5f, 6f, 4.6f, 12f, 1.6f), square(9.7f, 6f, 4.6f, 12f, 1.6f), square(15.9f, 6f, 4.6f, 12f, 1.6f))

    // Time.
    val Sunrise by drawn("M3.5 17.5h17M7.2 17.5a4.8 4.8 0 0 1 9.6 0M12 9.5V4.5M9.3 6.9 12 4.3l2.7 2.6")
    val Sunset by drawn("M3.5 17.5h17M7.2 17.5a4.8 4.8 0 0 1 9.6 0M12 4.3v5M9.3 6.9 12 9.5l2.7-2.6")
    val Bell by drawn("M6.6 16.4V11a5.4 5.4 0 0 1 10.8 0v5.4M4.8 16.4h14.4M10.3 19.5a1.9 1.9 0 0 0 3.4 0")
    val Tomorrow by drawn("M4.5 12h11M11.5 7.5 16 12l-4.5 4.5M19.5 6v12", mirrored = true)
    val Earlier by drawn(circle(12f, 12f, 7.5f), "M12 7.8V12l-3 1.8")
    val Ribbon by drawn(square(3.5f, 8.5f, 17f, 7f, 3.5f), "M9.2 11v2M14.8 11v2")

    // What she makes and keeps.
    val Diary by drawn("M6 4.5h12v15H6zM9.2 8.7h5.6M9.2 12h5.6M9.2 15.3h3.2")
    val Letter by drawn(square(3.8f, 6f, 16.4f, 12f, 2f), "M4.5 7.5 12 13.5l7.5-6")
    val Moment by drawn("M9.5 7.5c-2.7.7-4.5 2.8-4.5 5.8v2.2h4.5v-4.3H7M18.5 7.5c-2.7.7-4.5 2.8-4.5 5.8v2.2h4.5v-4.3H16")
    val Wish by drawn("M8.5 7.5h7v13h-7zM12 7.5V3.5M12 10h.01M10.8 13.5h2.4M10.8 16.5h2.4")
    val Wander by drawn("M4.5 19.5c4 0 2.5-5 6.5-5s2.5 5 6 5M16.5 4a3 3 0 0 1 3 3c0 2.3-3 5.3-3 5.3s-3-3-3-5.3a3 3 0 0 1 3-3z")
    val Sticker by drawn("M13.5 19.5H8a3.5 3.5 0 0 1-3.5-3.5V8A3.5 3.5 0 0 1 8 4.5h8A3.5 3.5 0 0 1 19.5 8v5.5zM13.5 19.5V17a3.5 3.5 0 0 1 3.5-3.5h2.5")
    val Photo by drawn(square(4f, 5f, 16f, 14f, 3f), circle(9f, 10f, 1.5f), "M4.5 17l4.5-4 3 2.5 4-4 4 4")
    val File by drawn("M13.5 3.5H8a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V8zM13.5 3.5V8H18")
    val Folder by drawn("M3.5 7.5a2 2 0 0 1 2-2h4l2 2h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z")

    // Outside.
    val Moon by drawn("M19.5 14.6A7.8 7.8 0 1 1 9.4 4.5a6.2 6.2 0 0 0 10.1 10.1z")
    val Sun by drawn(circle(12f, 12f, 3.75f), "M12 3.25v2M12 18.75v2M3.25 12h2M18.75 12h2M5.81 5.81 7.23 7.23M16.77 16.77 18.19 18.19M18.19 5.81 16.77 7.23M7.23 16.77 5.81 18.19")
    val Cloud by drawn(cloud(0f))
    val Rain by drawn(cloud(-2.5f), "M8.5 18.25l-.75 2.25M12.4 18.25l-.75 2.25M16.3 18.25l-.75 2.25")
    val Snow by drawn("M12 4v16M5.07 8 18.93 16M5.07 16 18.93 8M9.75 5.5 12 7.5 14.25 5.5M16.5 6.8 15.9 9.75 18.75 10.7M18.75 13.3 15.9 14.25 16.5 17.2M14.25 18.5 12 16.5 9.75 18.5M7.5 17.2 8.1 14.25 5.25 13.3M5.25 10.7 8.1 9.75 7.5 6.8")
    val Location by drawn("M12 20.5C8 16.5 5.5 13.4 5.5 10a6.5 6.5 0 0 1 13 0C18.5 13.4 16 16.5 12 20.5z", circle(12f, 10f, 2.4f))

    // The house and its wires.
    val Warning by drawn("M10.6 5.3C11.2 4.2 12.8 4.2 13.4 5.3L20.1 17.2C20.7 18.3 19.9 19.6 18.7 19.6H5.3C4.1 19.6 3.3 18.3 3.9 17.2zM12 9.5v3.75M12 16.25h.01")
    val Shield by drawn("M12 3.75 18.75 6.25V11.5C18.75 15.8 16 18.9 12 20.4 8 18.9 5.25 15.8 5.25 11.5V6.25z")
    val Freeze by drawn("M8.6 3.75h6.8L20.25 8.6v6.8L15.4 20.25H8.6L3.75 15.4V8.6zM9.75 9v6M14.25 9v6")
    val Bluetooth by drawn("M7 7.5 17 16.5 12 20.5V3.5L17 7.5 7 16.5")
    val Heart by drawn("M12 19.25C7.5 16 4.25 13 4.25 9.4 4.25 6.9 6.1 5.25 8.2 5.25 9.8 5.25 11.2 6.1 12 7.5 12.8 6.1 14.2 5.25 15.8 5.25 17.9 5.25 19.75 6.9 19.75 9.4 19.75 13 16.5 16 12 19.25z")
}

/** One of [GlassIcons] in a colour. Without a [contentDescription] it is decoration. */
@Composable
fun GlassIcon(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Image(icon, contentDescription, modifier, colorFilter = remember(tint) { ColorFilter.tint(tint) })
}

/** The same, of a [size]. */
@Composable
fun GlassIcon(icon: ImageVector, tint: Color, size: Dp, contentDescription: String? = null) =
    GlassIcon(icon, tint, Modifier.size(size), contentDescription)

private fun drawn(vararg lines: String, solid: String? = null, mirrored: Boolean = false, width: Float = 1.5f): Lazy<ImageVector> = lazy {
    val white = SolidColor(Color.White)
    ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f, autoMirror = mirrored,
    ).apply {
        if (solid != null) addPath(addPathNodes(solid), fill = white)
        for (line in lines) addPath(
            addPathNodes(line), stroke = white, strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

private fun circle(x: Float, y: Float, r: Float): String = "M${x - r} ${y}a$r $r 0 0 1 ${r * 2f} 0a$r $r 0 0 1 ${r * -2f} 0z"

private fun square(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2f * r}a$r $r 0 0 1 $r ${r}v${h - 2f * r}a$r $r 0 0 1 ${-r} ${r}h${2f * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2f * r - h}a$r $r 0 0 1 $r ${-r}z"

private fun cloud(dy: Float): String =
    "M7 ${18f + dy}A4 4 0 0 1 6.4 ${10.05f + dy}A5.75 5.75 0 0 1 17.3 ${9.6f + dy}A4.25 4.25 0 0 1 17 ${18f + dy}z"
