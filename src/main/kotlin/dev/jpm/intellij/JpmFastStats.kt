package dev.jpm.intellij

import com.intellij.ide.plugins.cl.PluginAwareClassLoader
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.ProjectManager
import com.intellij.util.concurrency.AppExecutorUtil
import dev.faststats.Attributes
import dev.faststats.Config
import dev.faststats.ErrorTracker
import dev.faststats.data.Metric
import dev.faststats.SimpleContext
import dev.faststats.internal.Logger
import dev.faststats.internal.PlatformLoggerFactory
import java.util.UUID

/**
 * The plugin's FastStats project (https://faststats.dev/project/jpm-intellij): error reports the user sends
 * from the IDE's error dialog, and anonymous usage statistics unless they are turned off in the settings.
 *
 * Both send FastStats' built-in data: the plugin version, the IDE (`server_type`) and its version
 * (`platform_version`), and the SDK's Java, OS and core count; and what jpm says about the machine
 * ([JpmMachine]): its version, and in the statistics the JDKs it finds, which have debug symbols, and the
 * extensions installed globally. The statistics also carry the extensions the open projects declare, the names
 * of the changed settings, and how often each feature was used ([JpmUsage]). Each error report builds a context and shuts
 * it down, which sends it at once; [JpmAnalytics] keeps one context for the statistics while they are on.
 */
object JpmFastStats {
    const val TOKEN = "6e985337d3514c5ab1086be57df86f14"
    private const val INSTALLATION_ID = "dev.jpm.faststats.id"
    private val log = logger<JpmFastStats>()

    class Report(val error: Throwable, val description: String?)

    fun pluginVersion(): String? = (JpmFastStats::class.java.classLoader as? PluginAwareClassLoader)?.pluginDescriptor?.version

    fun send(reports: List<Report>, pluginVersion: String?, jpmVersion: String?) {
        if (reports.isEmpty()) return
        val tracker = ErrorTracker.contextUnaware()
        jpmVersion?.let { tracker.getAttributes().put("jpm_version", it) }
        val context = builder(pluginVersion, metrics = false)
            .scheduler { _, _, _, _ -> Runnable {} }
            .errorTrackerService(tracker)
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

    fun builder(pluginVersion: String?, metrics: Boolean): SimpleContext.Builder = SimpleContext.Builder("intellij")
        .loggerFactory(PlatformLoggerFactory(::print))
        .config(FastStatsConfig(installationId(), metrics))
        .projectName("jpm-intellij")
        .token(TOKEN)
        .clientApplication(true)
        .defaultMetrics { _, data ->
            val app = ApplicationInfo.getInstance()
            data.addProperty("plugin_version", pluginVersion ?: "unknown")
            data.addProperty("server_type", app.versionName)
            data.addProperty("platform_version", app.fullVersion)
        }
        .onReady { (it as SimpleContext).startSubmission() }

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

    private class FastStatsConfig(private val id: UUID, private val metrics: Boolean) : Config {
        override fun serverId() = id
        override fun enabled() = true
        override fun submitMetrics() = metrics && JpmSettings.get().sendsStatistics()
        override fun errorTracking() = true
        override fun additionalMetrics() = metrics && JpmSettings.get().sendsAdditionalStatistics()
        override fun debug() = false
    }
}

/**
 * Sends anonymous usage statistics while the "Usage statistics" setting is on (the default), and the additional
 * statistics with them while "Additional statistics" is on too; the SDK reads both at every submission.
 * The SDK sends them about 30 seconds after the start and every 30 minutes after that, on the IDE's own
 * scheduler. Turning the setting off or unloading the plugin stops them at once, without sending more.
 */
@Service(Service.Level.APP)
class JpmAnalytics : Disposable {
    private var context: SimpleContext? = null

    @Synchronized
    fun update() {
        val wanted = JpmSettings.get().sendsStatistics() && allowed()
        val running = context
        if (wanted && running == null) {
            context = JpmFastStats.builder(JpmFastStats.pluginVersion(), metrics = true)
                .scheduler { task, initialDelay, period, unit ->
                    val future = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(task, initialDelay, period, unit)
                    Runnable { future.cancel(false) }
                }
                .metrics { factory ->
                    factory.addMetric(Metric.string("jpm_version") { JpmMachine.info()?.version })
                        .addMetric(Metric.stringArray("jdks") { JpmMachine.info()?.jdks?.map { it.name }?.toTypedArray() })
                        .addMetric(Metric.stringArray("jdks_debug_symbols") { JpmMachine.info()?.jdks?.filter { it.debugSymbols }?.map { it.name }?.toTypedArray() })
                        .addMetric(Metric.stringArray("extensions") { JpmMachine.info()?.extensions?.toTypedArray() })
                        .addMetric(Metric.stringArray("project_extensions") { projectExtensions().toTypedArray() })
                        .addMetric(Metric.stringArray("changed_settings") { JpmSettings.get().changed().toTypedArray() })
                        .addMetric(Metric.numberMap("feature_uses") { JpmUsage.snapshot() })
                        .onFlush(JpmUsage::sent)
                        .create()
                }
                .build()
                .also { it.ready() }
        } else if (!wanted && running != null) {
            running.stopSubmission()
            context = null
        }
        if (!JpmSettings.get().sendsAdditionalStatistics()) JpmUsage.clear()
    }

    private fun projectExtensions(): List<String> = ProjectManager.getInstance().openProjects
        .filterNot { it.isDisposed }
        .flatMap { project -> JpmSync.get(project).infos.orEmpty().flatMap { it.extensionList } }
        .filter { it.source == "project" }.map { it.id }.distinct().sorted()

    val isRunning: Boolean
        @Synchronized get() = context != null

    @Synchronized
    override fun dispose() {
        context?.stopSubmission()
        context = null
    }

    private fun allowed() = !ApplicationManager.getApplication().isUnitTestMode || System.getProperty("faststats.metrics-server") != null

    companion object {
        fun get(): JpmAnalytics = service()
    }
}
