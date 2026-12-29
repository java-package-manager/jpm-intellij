package dev.jpm.intellij

import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.ide.actionsOnSave.impl.ActionsOnSaveFileDocumentManagerListener
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.execution.process.ProcessOutput
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.edtWriteAction
import com.intellij.openapi.application.readAction
import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.Callable

/**
 * Runs `jpm format --stdin <file>` on every file saved in a jpm project that declares jpm-format in its
 * `"extensions"`, unless [JpmSettingsState.formatOnSave] is off, and puts jpm-format's output into the document.
 * jpm-format decides what to do with a file: one it does not format comes back as it was.
 */
class JpmFormatOnSave : ActionsOnSaveFileDocumentManagerListener.DocumentUpdatingActionOnSave() {
    override val presentableName: String = "jpm format"

    override fun isEnabledForProject(project: Project): Boolean =
        JpmSettings.get().state.formatOnSave && Jpm.isJpmProject(project)

    override suspend fun updateDocument(project: Project, document: Document) {
        val (path, text, stamp) = readAction {
            val file = FileDocumentManager.getInstance().getFile(document) ?: return@readAction null
            if (!file.isInLocalFileSystem) return@readAction null
            Triple(file.toNioPath(), document.text, document.modificationStamp)
        } ?: return
        val sync = JpmSync.get(project)
        if (!declaresJpmFormat(path, sync.infos.orEmpty())) return
        val dir = rootFor(path, sync.roots()) ?: return
        val formatted = runInterruptible(Dispatchers.IO) { format(project, dir, path, text) } ?: return
        if (formatted == text) return
        edtWriteAction {
            if (document.modificationStamp != stamp || project.isDisposed) return@edtWriteAction
            val edit = edit(text, formatted)
            CommandProcessor.getInstance().executeCommand(project, {
                document.replaceString(edit.start, edit.end, edit.replacement)
            }, "jpm format", null)
        }
    }

    private fun format(project: Project, dir: Path, path: Path, text: String): String? {
        JpmUsage.count("format_on_save")
        val cmd = try {
            Jpm.commandLine(dir, listOf("format", "--stdin", path.toString()))
        } catch (e: JpmNotFoundException) {
            warnOnce(project, e.message.orEmpty())
            return null
        }
        val out = run(CapturingProcessHandler(cmd), text, TIMEOUT_MS)
        if (out.isTimeout || out.isCancelled) return null
        if (out.exitCode == 0) return out.stdout
        if (out.stdout.isEmpty() && text.isNotEmpty()) {
            log.info("jpm format --stdin $path exited with ${out.exitCode}: ${out.stderr}")
            warnOnce(project, out.stderr)
        }
        return null
    }

    private fun warnOnce(project: Project, message: String) {
        if (warned) return
        warned = true
        NotificationGroupManager.getInstance().getNotificationGroup("jpm")
            .createNotification("jpm format on save failed", notificationText(message), NotificationType.WARNING)
            .notify(project)
    }

    /** One replacement that turns [old] into [new]: the part between their common prefix and suffix. */
    data class Edit(val start: Int, val end: Int, val replacement: String)

    companion object {
        private val log = logger<JpmFormatOnSave>()
        private const val TIMEOUT_MS = 30_000

        @Volatile
        private var warned = false

        /** jpm-format's id, and the command it runs files through. */
        const val FORMAT_ID = "java-package-manager/jpm-format"
        const val FORMAT_COMMAND = "format"

        /** The innermost jpm project folder among [roots] that holds [file], or null when none does. */
        fun rootFor(file: Path, roots: List<Path>): Path? =
            roots.filter { file.startsWith(it) }.maxByOrNull { it.nameCount }

        /**
         * Whether the innermost loaded project that holds [file] declares jpm-format in its `"extensions"`: an
         * extension of the project with jpm-format's id or the `format` command.
         */
        fun declaresJpmFormat(file: Path, infos: List<JpmProjectInfo>): Boolean =
            infos.filter { it.projectDir.isNotEmpty() && file.startsWith(Path.of(it.projectDir)) }
                .maxByOrNull { Path.of(it.projectDir).nameCount }
                ?.extensionList.orEmpty()
                .any { e -> e.source == "project" && (e.id == FORMAT_ID || e.commands.any { it.name == FORMAT_COMMAND }) }

        /**
         * Gives [input] to the process and waits for its output. The process, with those it started, does not outlive the
         * call: not when it takes longer than [timeout], nor when the thread is interrupted because the save was cancelled
         * (the handler itself waits uninterruptibly, hence the other thread).
         */
        fun run(handler: CapturingProcessHandler, input: String, timeout: Int): ProcessOutput {
            try {
                ApplicationManager.getApplication().executeOnPooledThread {
                    try {
                        handler.processInput.use { it.write(input.toByteArray(StandardCharsets.UTF_8)) }
                    } catch (e: IOException) {
                        log.debug(e)
                    }
                }
                return ApplicationManager.getApplication().executeOnPooledThread(Callable { handler.runProcess(timeout) }).get()
            } finally {
                val process = handler.process
                if (process.isAlive) {
                    process.descendants().forEach { it.destroy() }
                    process.destroy()
                }
            }
        }

        fun edit(old: String, new: String): Edit {
            var prefix = 0
            val max = minOf(old.length, new.length)
            while (prefix < max && old[prefix] == new[prefix]) prefix++
            var suffix = 0
            while (suffix < max - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
            return Edit(prefix, old.length - suffix, new.substring(prefix, new.length - suffix))
        }
    }
}
