package dev.kinbridge.ui.screens.settings

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.R
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.theme.Season
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers

@get:DrawableRes
private val SceneId.picture: Int
    get() = when (this) {
        SceneId.SPRING_1 -> R.drawable.place_spring_1
        SceneId.SPRING_2 -> R.drawable.place_spring_2
        SceneId.SUMMER_1 -> R.drawable.place_summer_1
        SceneId.SUMMER_2 -> R.drawable.place_summer_2
        SceneId.AUTUMN_1 -> R.drawable.place_autumn_1
        SceneId.WINTER_1 -> R.drawable.place_winter_1
    }

/** Decoded once, away from the frame, and kept: there are six of them, and they are small. */
private object PlacePictures {
    private val kept = ConcurrentHashMap<Pair<SceneId, Int>, ImageBitmap>()

    fun kept(scene: SceneId, share: Int): ImageBitmap? = kept[scene to share]

    fun load(resources: Resources, scene: SceneId, share: Int): ImageBitmap = kept.getOrPut(scene to share) {
        val how = BitmapFactory.Options().apply {
            inSampleSize = share
            inScaled = false
            inPreferredConfig = Bitmap.Config.HARDWARE
        }
        BitmapFactory.decodeResource(resources, scene.picture, how).asImageBitmap()
    }
}

/** The picture of a place, or null for the moment it takes. [share]: only every so many pixels of it, for a small one. */
@Composable
private fun rememberPlacePicture(scene: SceneId, share: Int): ImageBitmap? {
    val resources = LocalContext.current.resources
    return rememberWorkedOut(PlacePictures.kept(scene, share), scene, share, on = Dispatchers.IO) { PlacePictures.load(resources, scene, share) }
}

/** A place in a frame. */
@Composable
internal fun PlacePicture(scene: SceneId, modifier: Modifier = Modifier, isSmall: Boolean = false) {
    val picture = rememberPlacePicture(scene, if (isSmall) 4 else 1)
    val depth = glassColors.depth
    Box(modifier.drawBehind { drawRect(depth, alpha = 0.4f) }) {
        if (picture != null) Image(
            picture, null, Modifier.fillMaxSize(), alignment = BiasAlignment(scene.aimX, 0.1f), contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium,
        )
    }
}

/** A place, seen in a bead. */
@Composable
internal fun PlaceBead(scene: SceneId, size: Dp, modifier: Modifier = Modifier) = BeadGlass(size, modifier) {
    PlacePicture(scene, Modifier.fillMaxSize(), isSmall = size < 48.dp)
}

/** Round glass over whatever is in it: a glint above, a rim, a little light at its foot. */
@Composable
internal fun BeadGlass(size: Dp, modifier: Modifier = Modifier, inside: @Composable BoxScope.() -> Unit) {
    val colors = glassColors
    Box(modifier.size(size).clip(CircleShape)) {
        inside()
        Spacer(
            Modifier.matchParentSize().drawWithCache {
                val radius = this.size.minDimension / 2f
                val glint = Offset(radius * 0.68f, radius * 0.5f)
                val shine = Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.78f), 0.32f to Color.White.copy(alpha = 0.26f), 1f to Color.White.copy(alpha = 0f), center = glint, radius = radius * 0.46f,
                )
                val foot = Brush.radialGradient(
                    0f to colors.spec.copy(alpha = 0.30f), 1f to colors.spec.copy(alpha = 0f), center = Offset(radius, radius * 2.05f), radius = radius * 0.95f,
                )
                val wall = Brush.radialGradient(0.72f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0.34f), center = Offset(radius, radius), radius = radius)
                val line = Stroke(1.2.dp.toPx())
                onDrawBehind {
                    drawRect(wall)
                    drawRect(foot)
                    drawRect(shine)
                    drawCircle(colors.spec, radius - line.width / 2f, Offset(radius, radius), alpha = 0.62f, style = line)
                }
            },
        )
    }
}

/**
 * A ball of glass with the light of one colour in it and the shade of another. It is worked out ray by ray
 * away from the frame; until the new one is there the old one stands.
 */
@Composable
internal fun Drop(light: Color, shade: Color, size: Dp, modifier: Modifier = Modifier) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val picture = rememberWorkedOut<ImageBitmap?>(null, light, shade, pixels) { paintDrop(pixels, light, shade) }
    val before = remember(light, shade) {
        Brush.radialGradient(0f to light, 0.7f to light.copy(alpha = 0.8f), 1f to shade)
    }
    Spacer(
        modifier.size(size).drawBehind {
            val ready = picture
            if (ready == null) drawCircle(before, alpha = 0.8f) else drawImage(ready)
        },
    )
}

/** The icon of the app as it lies on the screen of a phone with round icons. */
@Composable
internal fun IconBead(season: Season, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val picture = rememberWorkedOut<ImageBitmap?>(null, season, pixels) { context.getDrawable(season.icon)?.let { paintIcon(it, pixels) } }
    val rim = glassColors.spec
    Spacer(
        modifier.size(size).clip(CircleShape).drawBehind {
            picture?.let { drawImage(it) }
            val line = 1.dp.toPx()
            drawCircle(rim, this.size.minDimension / 2f - line / 2f, alpha = 0.42f, style = Stroke(line))
        },
    )
}

private fun paintIcon(icon: Drawable, pixels: Int): ImageBitmap {
    // An icon is drawn half as large again as what one sees of it.
    val spare = pixels / 4
    val sheet = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    val layers = if (icon is AdaptiveIconDrawable) listOfNotNull(icon.background, icon.foreground) else listOf(icon)
    for (layer in layers) {
        if (layer is BitmapDrawable) layer.isFilterBitmap = true
        layer.setBounds(-spare, -spare, pixels + spare, pixels + spare)
        layer.draw(canvas)
    }
    return sheet.asImageBitmap()
}

private val Season.icon: Int
    get() = when (this) {
        Season.SPRING -> R.mipmap.ic_launcher_spring
        Season.SUMMER -> R.mipmap.ic_launcher
        Season.AUTUMN -> R.mipmap.ic_launcher_autumn
        Season.WINTER -> R.mipmap.ic_launcher_winter
    }
