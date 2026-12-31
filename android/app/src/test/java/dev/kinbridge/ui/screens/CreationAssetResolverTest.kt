package dev.kinbridge.ui.screens

import org.junit.Assert.*
import org.junit.Test

class CreationAssetResolverTest {
    private val root = "https://kin.creation.local/"
    private fun resolve(url: String) = resolveCreationAssetPath("2026-garden/index.html", url)

    @Test fun assetsStayWithinTheirCreation() {
        assertEquals("2026-garden/style.css", resolve("${root}2026-garden/style.css?v=2"))
        assertEquals("2026-garden/images/花 1.png", resolve("${root}2026-garden/images/%E8%8A%B1%201.png"))
        assertEquals("2026-garden/js/app.js", resolve("${root}2026-garden/js/app.js"))
        assertNull(resolveCreationAssetPath("note.html", "${root}other.html"))
        assertNull(resolveCreationAssetPath("note.html", "${root}2026-garden/style.css"))
    }

    @Test fun siblingStepsWithinAPlanCannotReadEachOther() {
        val entry = "plan/step1/index.html"
        assertEquals("plan/step1/images/a.png", resolveCreationAssetPath(entry, root + "plan/step1/images/a.png"))
        assertNull(resolveCreationAssetPath(entry, root + "plan/step2/private.png"))
        assertNull(resolveCreationAssetPath(entry, root + "plan/step1/%2e%2E/step2/private.png"))
    }

    @Test fun rejectsEscapesAndOtherOrigins() {
        for (path in listOf("../x", "a/../x", "%2e%2e/x", "%252e%252e/x", "%5cfoo", "a\\b", "x%00", "/x", "")) {
            assertNull(path, resolve("${root}2026-garden/$path"))
        }
        for (url in listOf("${root}other/x", "${root}2026-garden2/x", "https://evil.example/2026-garden/x",
            "http://kin.creation.local/2026-garden/x", "https://kin.creation.local:8443/2026-garden/x",
            "content://kin.creation.local/2026-garden/x", "file:///etc/passwd")) assertNull(url, resolve(url))
    }
}
