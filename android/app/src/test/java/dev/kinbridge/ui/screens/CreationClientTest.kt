package dev.kinbridge.ui.screens

import dev.kinbridge.ui.Words
import dev.kinbridge.ui.parsePreview
import dev.kinbridge.ui.payload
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
        for (url in listOf("https://other.invalid/x", "http://other.invalid/x", "file://blocked.invalid/x", "content://blocked/x",
            root + "%2e%2e/private", root + "../private", root + "/private", root + "%252e%252e/private")) {
            for (main in listOf(true, false)) {
                val denied = requireNotNull(request(url, main))
                assertEquals(403, denied.status)
                assertEquals(-1, denied.stream.read())
                val offline = requireNotNull(interceptPreview("", OfflineOrigin, url, main, "GET", null))
                assertEquals(403, offline.status)
                assertEquals(-1, offline.stream.read())
            }
        }
        assertNull(interceptPreview("", OfflineOrigin, "data:image/png;base64,AA==", false, "GET", null))
        assertEquals(403, request(root + "app.js", true)?.status)
        assertEquals(403, interceptPreview("", OfflineOrigin, OfflineOrigin, true, "POST", null)?.status)
        assertEquals("text/css", request(root + "style.css")?.mime)
        assertEquals("garden/img/a.png", request(root + "img/a.png")?.stream?.readBytes()?.decodeToString())
        val asset = requireNotNull(request(root + "app.js"))
        assertEquals(200, asset.status)
        assertEquals("application/javascript", asset.mime)
        assertEquals("garden/app.js", asset.stream.readBytes().decodeToString())
        assertEquals(403, interceptPreview("", OfflineOrigin, root + "app.js", false, "GET", null)?.status)
    }

    @Test fun offlinePolicyPrecedesScripts() {
        val html = "<script>document.title='花'</script>"
        val page = previewHtml(Base64.getEncoder().encodeToString(html.toByteArray()), true, false)
        assertEquals(previewHtml(html, false, false), page)
        assertEquals("""<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; font-src data:; base-uri 'none'; form-action 'none'">""" + html, page)
    }

    @Test fun standardsModeAndUtf8SurviveLargeReports() {
        val doctype = "<!DoCtYpE html>"
        val body = "<html><head><style>main{display:flex}</style><script>document.title='花'</script></head>" +
            "<body><main>" + "花🌸".repeat(100_000) + "</main></body></html>"
        val html = "\uFEFF  " + doctype + body
        val page = previewHtml(html, false, false)
        assertEquals(page, previewHtml("data:text/html;base64," + Base64.getEncoder().encodeToString(html.toByteArray()), true, false))
        assertTrue(page.trimStart().startsWith(doctype))
        assertTrue(page.indexOf("Content-Security-Policy") in 1 until page.indexOf("<style>"))
        assertTrue(page.endsWith(body))
        val commented = previewHtml("<!-- report -->" + doctype + body, false, true)
        assertTrue(commented.indexOf("Content-Security-Policy") > commented.indexOf(doctype))
        val creation = previewHtml(html, false, true)
        assertTrue(creation.trimStart().startsWith(doctype))
        assertTrue(creation.indexOf("script-src 'self'") in 1 until creation.indexOf("<style>"))
        assertTrue(creation.endsWith(body))
    }

    @Test fun studioPayloadPreservesExplicitEncoding() {
        val raw = payload("""{"content":"<p>花</p>","base64":false}""").parsePreview("index.html")
        val encoded = payload("""{"base64":"PHA+6IqxPC9wPg=="}""").parsePreview("index.html")
        assertFalse(raw.base64)
        assertTrue(encoded.base64)
        assertEquals(previewHtml(raw.content, raw.base64, false), previewHtml(encoded.content, encoded.base64, false))
    }

    @Test fun readableNamesSurvive() {
        for (title in listOf("kin-mind", "v0.4.3", "Claude-Opus", "GPT-6.3", "iOS-18"))
            assertEquals(title, Words.prose(title))
        for (code in listOf("null", "undefined", "NaN", "mem_a", "src_b", "graph_c", "work_d", "share_e", "graph_event_abc", "view_image", "/example/file.py", "foo_bar"))
            assertNull(code, Words.prose(code))
    }
}
