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
    private val saved = JpmSettingsState()
    private val jpm = JpmMachine.read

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
        System.setProperty("faststats.initial-delay", "1")
        saved.copyFrom(JpmSettings.get().state)
        JpmSettings.get().state.copyFrom(JpmSettingsState())
        JpmMachine.read = {
            JpmMachine.Info("0.29.2", listOf("jpm-format", "maven-publish"), JpmMachine.jdks(JVM_LIST))
        }
        JpmMachine.forget()
        JpmUsage.clear()
    }

    override fun tearDown() {
        try {
            JpmSettings.get().state.telemetry = false
            JpmAnalytics.get().update()
            JpmSettings.get().state.copyFrom(saved)
            JpmMachine.read = jpm
            JpmMachine.forget()
            JpmUsage.clear()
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

    private fun collected(): String {
        val deadline = System.currentTimeMillis() + 10_000
        while (requests.none { it.path == "/v1/collect" } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        return requests.first { it.path == "/v1/collect" }.body
    }

    fun testUsageStatisticsAreSentWithTheBuiltInNames() {
        JpmSettings.get().state.telemetry = true
        JpmAnalytics.get().update()
        val body = collected()
        for (name in listOf("plugin_version", "server_type", "platform_version", "java_version", "os_name", "core_count")) {
            assertTrue("$name in $body", body.contains("\"$name\":"))
        }
        assertTrue(body, body.contains("\"client\":true"))
        assertFalse(body, body.contains("player_count"))
        assertTrue(body, body.contains("\"jpm_version\":\"0.29.2\""))
        assertTrue(body, body.contains("\"jdks\":[\"mandrel-21.0.8\",\"corretto-25.0.5.1\",\"temurin-25.0.5.1\",\"openjdk-21.0.13.1\"]"))
        assertTrue(body, body.contains("\"jdks_debug_symbols\":[\"temurin-25.0.5.1\"]"))
    }

    fun testExtensionsChangedSettingsAndFeatureUsesAreSent() {
        JpmSettings.get().state.canary = true
        JpmUsage.count("migration")
        JpmUsage.countRun(listOf("build", "--release"))
        JpmUsage.countRun(listOf("build"))
        JpmUsage.countRun(listOf("format", "check"))
        JpmSettings.get().state.telemetry = true
        JpmAnalytics.get().update()
        val body = collected()
        assertTrue(body, body.contains("\"extensions\":[\"jpm-format\",\"maven-publish\"]"))
        assertTrue(body, body.contains("\"project_extensions\":[]"))
        assertTrue(body, body.contains("\"changed_settings\":[\"canary\"]"))
        assertTrue(body, body.contains("\"migration\":1"))
        assertTrue(body, body.contains("\"run_build\":2"))
        assertTrue(body, body.contains("\"run_extension\":1"))
        val flushed = System.currentTimeMillis() + 10_000
        while (JpmUsage.snapshot() != null && System.currentTimeMillis() < flushed) Thread.sleep(50)
        assertNull("sent uses are not sent again", JpmUsage.snapshot())
    }

    fun testUsesCountedWhileASubmissionIsUnderWayStay() {
        JpmUsage.count("migration")
        assertEquals(mapOf("migration" to 1), JpmUsage.snapshot())
        JpmUsage.count("migration")
        JpmUsage.sent()
        assertEquals(mapOf("migration" to 1), JpmUsage.snapshot())
    }

    fun testJdksAreReadFromJvmList() {
        val jdks = JpmMachine.jdks(JVM_LIST)
        assertEquals(listOf("mandrel-21.0.8", "corretto-25.0.5.1", "temurin-25.0.5.1", "openjdk-21.0.13.1"), jdks.map { it.name })
        assertEquals(listOf("temurin-25.0.5.1"), jdks.filter { it.debugSymbols }.map { it.name })
    }

    fun testTurningTheSettingOffStopsTheStatistics() {
        JpmSettings.get().state.telemetry = true
        JpmAnalytics.get().update()
        assertTrue(JpmAnalytics.get().isRunning)
        JpmSettings.get().state.telemetry = false
        JpmAnalytics.get().update()
        assertFalse(JpmAnalytics.get().isRunning)
    }

    fun testTheMainSwitchTurnsEverythingOff() {
        val settings = JpmSettings.get()
        assertTrue(settings.sendsStatistics() && settings.sendsAdditionalStatistics() && settings.sendsErrorReports())
        settings.state.telemetry = false
        assertFalse(settings.sendsStatistics() || settings.sendsAdditionalStatistics() || settings.sendsErrorReports())
        JpmUsage.count("migration")
        assertNull("nothing is counted", JpmUsage.snapshot())
    }

    fun testEachKindHasItsOwnToggle() {
        val settings = JpmSettings.get()
        settings.state.usageStatistics = false
        assertFalse(settings.sendsStatistics())
        assertFalse("additional statistics travel with the usage statistics", settings.sendsAdditionalStatistics())
        assertTrue(settings.sendsErrorReports())
        JpmAnalytics.get().update()
        assertFalse(JpmAnalytics.get().isRunning)
        settings.state.usageStatistics = true
        settings.state.errorReports = false
        assertTrue(settings.sendsStatistics() && settings.sendsAdditionalStatistics())
        assertFalse(settings.sendsErrorReports())
    }

    fun testWithoutAdditionalStatisticsOnlyTheBuiltInDataIsSent() {
        JpmSettings.get().state.additionalStatistics = false
        JpmAnalytics.get().update()
        val body = collected()
        assertTrue(body, body.contains("\"plugin_version\":"))
        assertTrue(body, body.contains("\"java_version\":"))
        for (name in listOf("jpm_version", "jdks", "extensions", "project_extensions", "changed_settings", "feature_uses")) {
            assertFalse("$name in $body", body.contains("\"$name\""))
        }
    }

    companion object {
        val JVM_LIST: Map<String, Any?> = mapOf("jdks" to listOf(
            mapOf("name" to "mandrel-21.0.8", "nativeImage" to true, "debugSymbols" to false),
            mapOf("name" to "corretto-25.0.5.1", "default" to true, "debugSymbols" to false),
            mapOf("name" to "temurin-25.0.5.1", "debugSymbols" to true),
            mapOf("name" to "openjdk-21.0.13.1", "origin" to "system", "debugSymbols" to false),
        ))
    }
}
