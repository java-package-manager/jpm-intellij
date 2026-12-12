package dev.jpm.intellij

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.logger
import dev.faststats.Attributes
import dev.faststats.Config
import dev.faststats.ErrorTracker
import dev.faststats.SimpleContext
import dev.faststats.internal.Logger
import dev.faststats.internal.PlatformLoggerFactory
import java.util.UUID

/**
 * Sends error reports to the plugin's FastStats project (https://faststats.dev/project/jpm-intellij).
 *
 * Only the IDE's error dialog calls this, when the user chooses to report an error: nothing is collected
 * or sent otherwise. Each report builds a FastStats context, records the errors and shuts the context down,
 * which sends them at once; no thread or uncaught exception handler stays behind.
 */
object JpmFastStats {
    const val TOKEN = "6e985337d3514c5ab1086be57df86f14"
    private const val INSTALLATION_ID = "dev.jpm.faststats.id"
    private val log = logger<JpmFastStats>()

    class Report(val error: Throwable, val description: String?)

    fun send(reports: List<Report>, pluginVersion: String?) {
        if (reports.isEmpty()) return
        val tracker = ErrorTracker.contextUnaware()
        val context = SimpleContext.Builder("intellij")
            .loggerFactory(PlatformLoggerFactory(::print))
            .config(ReportConfig(installationId()))
            .projectName("jpm-intellij")
            .token(TOKEN)
            .scheduler { _, _, _, _ -> Runnable {} }
            .defaultMetrics { _, data ->
                val app = ApplicationInfo.getInstance()
                data.addProperty("plugin_version", pluginVersion ?: "unknown")
                data.addProperty("ide", app.fullApplicationName)
                data.addProperty("ide_build", app.build.asString())
            }
            .errorTrackerService(tracker)
            .onReady { (it as SimpleContext).startSubmission() }
            .build()
        context.ready()
        try {
            for (report in reports) {
                val tracked = tracker.trackError(report.error).handled(false)
                report.description?.takeIf { it.isNotBlank() }?.let { tracked.attributes(Attributes.empty().put("description", it.trim())) }
            }
        } finally {
            context.shutdown()
        }
    }

    private fun installationId(): UUID {
        val properties = PropertiesComponent.getInstance()
        properties.getValue(INSTALLATION_ID)?.let { runCatching { return UUID.fromString(it) } }
        return UUID.randomUUID().also { properties.setValue(INSTALLATION_ID, it.toString()) }
    }

    private fun print(level: Logger.LogLevel, error: Throwable?, message: String) {
        when (level) {
            Logger.LogLevel.INFO -> log.debug(message, error)
            else -> log.warn("FastStats: $message", error)
        }
    }

    private class ReportConfig(private val id: UUID) : Config {
        override fun serverId() = id
        override fun enabled() = true
        override fun submitMetrics() = false
        override fun errorTracking() = true
        override fun additionalMetrics() = false
        override fun debug() = false
    }
}
