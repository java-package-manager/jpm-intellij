package dev.jpm.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream

class JpmFastStatsTest : BasePlatformTestCase() {
    private class Request(val path: String, val authorization: String?, val body: String)

    private val requests = CopyOnWriteArrayList<Request>()
    private lateinit var server: HttpServer

    override fun setUp() {
        super.setUp()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = GZIPInputStream(exchange.requestBody).readAllBytes().toString(Charsets.UTF_8)
            requests.add(Request(exchange.requestURI.path, exchange.requestHeaders.getFirst("Authorization"), body))
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        System.setProperty("faststats.error-tracker-server", "http://127.0.0.1:${server.address.port}")
    }

    override fun tearDown() {
        try {
            System.clearProperty("faststats.error-tracker-server")
            server.stop(0)
        } finally {
            super.tearDown()
        }
    }

    fun testAReportIsSentAtOnceWithTheErrorAndTheDescription() {
        JpmFastStats.send(listOf(JpmFastStats.Report(IllegalStateException("sync broke"), "Reloading the project")), "1.2.3")
        val request = requests.single()
        assertEquals("/v1/error", request.path)
        assertEquals("Bearer ${JpmFastStats.TOKEN}", request.authorization)
        assertTrue(request.body, request.body.contains("sync broke"))
        assertTrue(request.body, request.body.contains("Reloading the project"))
        assertTrue(request.body, request.body.contains("\"plugin_version\":\"1.2.3\""))
        assertTrue(request.body, request.body.contains("\"project_name\":\"jpm-intellij\""))
    }

    fun testNothingIsSentWithoutAnError() {
        JpmFastStats.send(emptyList(), "1.2.3")
        assertEmpty(requests)
    }
}
