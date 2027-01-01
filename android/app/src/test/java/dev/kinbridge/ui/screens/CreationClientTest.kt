package dev.kinbridge.ui.screens

import dev.kinbridge.ui.Words
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class CreationClientTest {
    private val root = "https://kin.creation.local/garden/"
    private val base = root + "index.html"
    private fun request(url: String, main: Boolean = false) =
        interceptPreview("garden/index.html", base, url, main, "GET") { path ->
            "text/plain" to path.toByteArray()
        }

    @Test fun syntheticDocumentsLoad() {
        for (url in listOf("data:image/svg+xml;base64,PHN2Zy8+", "about:blank", base))
            assertNull(request(url, true))
        assertNull(interceptPreview("", OfflineOrigin, OfflineOrigin, true, "GET", null))
    }

    @Test fun onlyLocalAssetsLoad() {
        for (url in listOf("https://other.invalid/x", root + "%2e%2e/private", root + "../private")) {
            for (main in listOf(true, false)) {
                val denied = requireNotNull(request(url, main))
                assertEquals(403, denied.status)
                assertEquals(-1, denied.stream.read())
            }
        }
        val asset = requireNotNull(request(root + "app.js"))
        assertEquals(200, asset.status)
        assertEquals("application/javascript", asset.mime)
        assertEquals("garden/app.js", asset.stream.readBytes().decodeToString())
        assertEquals(403, interceptPreview("", OfflineOrigin, root + "app.js", false, "GET", null)?.status)
    }

    @Test fun offlinePolicyPrecedesScripts() {
        val html = "<script>document.title='花'</script>"
        val page = standaloneHtml(Base64.getEncoder().encodeToString(html.toByteArray()), true)
        assertEquals(standaloneHtml(html, false), page)
        assertEquals("""<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; font-src data:; base-uri 'none'; form-action 'none'">""" + html, page)
    }

    @Test fun readableNamesSurvive() {
        for (title in listOf("kin-mind", "v0.4.3", "Claude-Opus", "GPT-6.3"))
            assertEquals(title, Words.prose(title))
        for (code in listOf("null", "undefined", "NaN", "mem_a", "src_b", "graph_c", "work_d", "share_e", "/tmp/example", "foo_bar"))
            assertNull(code, Words.prose(code))
    }
}
