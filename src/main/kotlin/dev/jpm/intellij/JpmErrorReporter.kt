package dev.jpm.intellij

import com.intellij.ide.BrowserUtil
import com.intellij.ide.DataManager
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.ErrorReportSubmitter
import com.intellij.openapi.diagnostic.IdeaLoggingEvent
import com.intellij.openapi.diagnostic.SubmittedReportInfo
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.Consumer
import java.awt.Component
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class JpmErrorReporter : ErrorReportSubmitter() {
    override fun getReportActionText(): String =
        JpmBundle.message(if (JpmSettings.get().sendsErrorReports()) "error.report.action" else "error.report.action.github")

    override fun submit(
        events: Array<out IdeaLoggingEvent>,
        additionalInfo: String?,
        parentComponent: Component,
        consumer: Consumer<in SubmittedReportInfo>,
    ): Boolean {
        val event = events.firstOrNull() ?: return false
        val version = pluginDescriptor?.version
        val environment = listOf(
            "Plugin: ${version ?: "unknown"}",
            "IDE: ${ApplicationInfo.getInstance().fullApplicationName} (${ApplicationInfo.getInstance().build})",
            "OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})",
            "Java: ${SystemInfo.JAVA_RUNTIME_VERSION}",
        )
        JpmUsage.count("error_report")
        val issue = issueUrl(event.throwableText.ifBlank { event.message.orEmpty() }, additionalInfo, environment)
        if (!JpmSettings.get().sendsErrorReports()) {
            BrowserUtil.browse(issue)
            consumer.consume(SubmittedReportInfo(SubmittedReportInfo.SubmissionStatus.NEW_ISSUE))
            return true
        }
        val reports = events.mapNotNull { e -> e.throwable?.let { JpmFastStats.Report(it, additionalInfo) } }
        val project = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(parentComponent))
        object : Task.Backgroundable(project, JpmBundle.message("error.report.sending"), false) {
            override fun run(indicator: ProgressIndicator) = JpmFastStats.send(reports, version, JpmMachine.info()?.version)

            override fun onSuccess() {
                consumer.consume(SubmittedReportInfo(SubmittedReportInfo.SubmissionStatus.NEW_ISSUE))
                NotificationGroupManager.getInstance().getNotificationGroup("jpm")
                    .createNotification(JpmBundle.message("error.report.sent"), NotificationType.INFORMATION)
                    .addAction(NotificationAction.createSimpleExpiring(JpmBundle.message("error.report.github")) { BrowserUtil.browse(issue) })
                    .notify(project)
            }

            override fun onThrowable(error: Throwable) {
                log.warn("Could not send the error report to FastStats", error)
                consumer.consume(SubmittedReportInfo(SubmittedReportInfo.SubmissionStatus.FAILED))
            }
        }.queue()
        return true
    }

    companion object {
        const val NEW_ISSUE = "https://github.com/java-package-manager/jpm-intellij/issues/new"
        const val MAX_URL = 8000
        private val log = logger<JpmErrorReporter>()

        fun issueUrl(trace: String, description: String?, environment: List<String>): String {
            val firstLine = trace.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            val title = "Error: " + firstLine.take(120)
            fun url(lines: List<String>, cut: Boolean): String {
                val body = buildString {
                    append(description?.takeIf { it.isNotBlank() }?.trim() ?: "<!-- What were you doing when this happened? -->")
                    append("\n\n### Environment\n\n")
                    environment.forEach { append("- ").append(it).append('\n') }
                    append("\n### Stack trace\n\n```\n")
                    lines.forEach { append(it).append('\n') }
                    if (cut) append("...\n")
                    append("```\n")
                }
                return "$NEW_ISSUE?title=${encode(title)}&body=${encode(body)}"
            }
            val lines = trace.trimEnd().lines()
            var keep = lines.size
            var result = url(lines, false)
            while (result.length > MAX_URL && keep > 1) {
                keep = maxOf(1, keep - maxOf(1, keep / 8))
                result = url(lines.take(keep), true)
            }
            return result
        }

        private fun encode(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20")
    }
}
