package dev.kinbridge.ui.art

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File

class KinWordmarkTest {
    private fun nodes(data: String) = PathParser().parsePathString(data).toNodes()

    @Test fun artworkParses() {
        assertEquals(6, KinLetterPaths.size)
        val bird = listOf(KinBirdSilhouettePath, KinBirdBodyPath, KinBirdEyesPath, KinBirdCatchlightsPath, KinBirdBeakPath)
        (KinLetterPaths + bird).forEach { assertTrue(it.take(24), nodes(it).isNotEmpty()) }
        assertEquals(8, nodes(KinBirdSilhouettePath).count { it is PathNode.RelativeArcTo })
    }

    @Test fun birdSitsOnTheRoundedStemWithinTheWordmark() {
        assertEquals(524f / 346f, KinWordmarkAspect, 0.0001f)
        val stem = nodes(KinLetterPaths[3]).first() as PathNode.MoveTo
        val contour = nodes(KinBirdBodyPath).filterIsInstance<PathNode.LineTo>()
        assertEquals(stem.x, PerchX, 0.01f)
        val top = PerchY + (contour.minOf { it.y } - BirdBase) * PerchScale
        val bottom = PerchY + (contour.maxOf { it.y } - BirdBase) * PerchScale
        assertTrue(top in -14f..0f)
        assertEquals(121f, bottom, 0.1f)
        assertTrue(bottom in (stem.y - 55f / 2)..stem.y)
    }

    @Test fun launcherLayersAndSingleInkResources() {
        val res = File("src/main/res")
        for (season in listOf("spring", "summer", "autumn", "winter")) {
            for (layer in listOf("fg", "bg")) {
                val name = "ic_launcher_${layer}_$season"
                assertFalse(name, res.resolve("drawable/$name.xml").exists())
                DataInputStream(res.resolve("drawable-nodpi/$name.png").inputStream()).use { png ->
                    // PNG signature, then the IHDR chunk and its pixel dimensions.
                    assertEquals(name, 0x89504E470D0A1A0AuL.toLong(), png.readLong())
                    assertEquals(name, 13, png.readInt())
                    assertEquals(name, 0x49484452, png.readInt())
                    assertEquals(name, 432, png.readInt())
                    assertEquals(name, 432, png.readInt())
                }
            }
        }
        for (name in listOf("ic_launcher_monochrome", "ic_stat_kin_bead", "avd_splash_bead")) {
            val xml = res.resolve("drawable/$name.xml").readText()
            assertTrue(name, xml.contains("android:fillType=\"evenOdd\""))
            assertTrue(name, xml.contains("android:fillColor=\"#FFFFFF\""))
        }
    }
}
