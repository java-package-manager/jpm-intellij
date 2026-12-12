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
    private var analytics = true
    private val jpm = JpmMachine.run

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
        val url = "http://127.0.0.1:${server.address.port}"
        System.setProperty("faststats.error-tracker-server", url)
        System.setProperty("faststats.metrics-server", url)
        System.setProperty("faststats.initial-delay", "0")
        analytics = JpmSettings.get().state.analytics
        JpmMachine.run = { args ->
            when (args) {
                listOf("--version") -> "jpm 0.29.2\n"
                listOf("jvm", "list") -> JVM_LIST
                else -> null
            }
        }
    }

    override fun tearDown() {
        try {
            JpmSettings.get().state.analytics = false
            JpmAnalytics.get().update()
            JpmSettings.get().state.analytics = analytics
            JpmMachine.run = jpm
            listOf("faststats.error-tracker-server", "faststats.metrics-server", "faststats.initial-delay").forEach(System::clearProperty)
            server.stop(0)
        } finally {
            super.tearDown()
        }
    }

    fun testAReportIsSentAtOnceWithTheErrorAndTheDescription() {
        JpmFastStats.send(listOf(JpmFastStats.Report(IllegalStateException("sync broke"), "Reloading the project")), "1.2.3", "0.29.2")
        val request = requests.single()
        assertEquals("/v1/error", request.path)
        assertEquals("Bearer ${JpmFastStats.TOKEN}", request.authorization)
        assertTrue(request.body, request.body.contains("sync broke"))
        assertTrue(request.body, request.body.contains("Reloading the project"))
        assertTrue(request.body, request.body.contains("\"plugin_version\":\"1.2.3\""))
        assertTrue(request.body, request.body.contains("\"project_name\":\"jpm-intellij\""))
        assertTrue(request.body, request.body.contains("\"client\":true"))
        assertTrue(request.body, request.body.contains("\"jpm_version\":\"0.29.2\""))
    }

    fun testNothingIsSentWithoutAnError() {
        JpmFastStats.send(emptyList(), "1.2.3", null)
        assertEmpty(requests)
    }

    fun testUsageStatisticsAreSentWithTheBuiltInNames() {
        JpmSettings.get().state.analytics = true
        JpmAnalytics.get().update()
        val deadline = System.currentTimeMillis() + 10_000
        while (requests.none { it.path == "/v1/collect" } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val body = requests.first { it.path == "/v1/collect" }.body
        for (name in listOf("plugin_version", "server_type", "platform_version", "java_version", "os_name", "core_count")) {
            assertTrue("$name in $body", body.contains("\"$name\":"))
        }
        assertTrue(body, body.contains("\"client\":true"))
        assertFalse(body, body.contains("player_count"))
        assertTrue(body, body.contains("\"jpm_version\":\"0.29.2\""))
        assertTrue(body, body.contains("\"jdks\":[\"mandrel-21.0.8\",\"corretto-25.0.5.1\",\"temurin-25.0.5.1\",\"openjdk-21.0.13.1\"]"))
        assertTrue(body, body.contains("\"jdks_debug_symbols\":[\"temurin-25.0.5.1\"]"))
    }

    fun testJdksAreReadFromJvmList() {
        val jdks = JpmMachine.parseJdks(JVM_LIST)
        assertEquals(listOf("mandrel-21.0.8", "corretto-25.0.5.1", "temurin-25.0.5.1", "openjdk-21.0.13.1"), jdks.map { it.name })
        assertEquals(listOf("temurin-25.0.5.1"), jdks.filter { it.debugSymbols }.map { it.name })
        assertEquals("0.29.2", JpmMachine.parseVersion("jpm 0.29.2\n"))
    }

    fun testTurningTheSettingOffStopsTheStatistics() {
        JpmSettings.get().state.analytics = true
        JpmAnalytics.get().update()
        assertTrue(JpmAnalytics.get().isRunning)
        JpmSettings.get().state.analytics = false
        JpmAnalytics.get().update()
        assertFalse(JpmAnalytics.get().isRunning)
    }

    companion object {
        val JVM_LIST = """
            ~/.jpm/jdks (jpm)
            ├──   mandrel-21.0.8     native-image                      mandrel-21
            ├── * corretto-25.0.5.1  (default)                         corretto-25.0.5.1+2
            └──   temurin-25.0.5.1   debug-symbols                     temurin-25.0.5.1+2
            /usr/lib/jvm (system)
            └──   openjdk-21.0.13.1                                    java-21-openjdk
            * what `java` runs here: the default
        """.trimIndent()
    }
}
