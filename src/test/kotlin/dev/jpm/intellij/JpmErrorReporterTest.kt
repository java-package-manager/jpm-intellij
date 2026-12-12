package dev.jpm.intellij

import junit.framework.TestCase
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class JpmErrorReporterTest : TestCase() {
    private fun query(url: String): Map<String, String> = url.substringAfter('?').split('&').associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), StandardCharsets.UTF_8)
    }

    fun testTheIssueCarriesTheErrorTheDescriptionAndTheEnvironment() {
        val trace = "java.lang.IllegalStateException: broken\n\tat dev.jpm.intellij.JpmSync.load(JpmSync.kt:10)"
        val url = JpmErrorReporter.issueUrl(trace, "Reloading the project", listOf("Plugin: 1.0"))
        assertTrue(url.startsWith(JpmErrorReporter.NEW_ISSUE + "?"))
        val query = query(url)
        assertEquals("Error: java.lang.IllegalStateException: broken", query["title"])
        val body = query.getValue("body")
        assertTrue(body.startsWith("Reloading the project"))
        assertTrue(body.contains("- Plugin: 1.0"))
        assertTrue(body.contains("JpmSync.kt:10"))
    }

    fun testALongTraceIsCutToFitTheUrl() {
        val trace = "java.lang.RuntimeException: deep\n" + (1..2000).joinToString("\n") { "\tat dev.jpm.Frame$it.call(Frame.kt:$it)" }
        val url = JpmErrorReporter.issueUrl(trace, null, emptyList())
        assertTrue(url.length <= JpmErrorReporter.MAX_URL)
        val body = query(url).getValue("body")
        assertTrue(body.contains("Frame1.call"))
        assertFalse(body.contains("Frame2000.call"))
        assertTrue(body.contains("...\n```"))
    }
}
