package dev.jpm.intellij

import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.CapturingProcessAdapter
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessOutput
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.execution.ui.RunContentManager
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.CheckinProjectPanel
import com.intellij.openapi.vcs.changes.CommitContext
import com.intellij.openapi.vcs.changes.ui.BooleanCommitOption
import com.intellij.openapi.vcs.checkin.CheckinHandler
import com.intellij.openapi.vcs.checkin.CheckinHandlerFactory
import com.intellij.openapi.vcs.checkin.CommitCheck
import com.intellij.openapi.vcs.checkin.CommitInfo
import com.intellij.openapi.vcs.checkin.CommitProblem
import com.intellij.openapi.vcs.checkin.CommitProblemWithDetails
import com.intellij.openapi.vcs.ui.RefreshableOnComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.coroutines.resume

/** Adds "Run jpm check" to the commit options of jpm projects. */
class JpmCommitCheckFactory : CheckinHandlerFactory() {
    override fun createHandler(panel: CheckinProjectPanel, commitContext: CommitContext): CheckinHandler =
        if (Jpm.isJpmProject(panel.project)) JpmCommitCheck(panel.project) else CheckinHandler.DUMMY
}

/**
 * Runs `jpm check` before a commit, in each jpm project the commit changes files of, and stops the commit when it
 * finds problems. Off until turned on in the commit options; each IDE project remembers its own choice.
 */
class JpmCommitCheck(private val project: Project) : CheckinHandler(), CommitCheck, DumbAware {
    override fun getExecutionOrder(): CommitCheck.ExecutionOrder = CommitCheck.ExecutionOrder.LATE

    override fun isEnabled(): Boolean = enabled(project)

    override fun getBeforeCheckinConfigurationPanel(): RefreshableOnComponent =
        BooleanCommitOption.create(project, this, false, "Run jpm check", { enabled(project) }, { setEnabled(project, it) })

    override suspend fun runCheck(commitInfo: CommitInfo): CommitProblem? {
        val files = commitInfo.committedChanges.flatMap { listOfNotNull(it.beforeRevision, it.afterRevision) }.map { it.file.ioFile.toPath() }
        val sync = JpmSync.get(project)
        val projects = sync.infos?.map { Path.of(it.projectDir) } ?: sync.roots()
        withContext(Dispatchers.EDT) { FileDocumentManager.getInstance().saveAllDocuments() }
        val failed = ArrayList<Result>()
        for (dir in dirs(files, projects)) {
            JpmUsage.countRun(ARGS)
            val result = try {
                check(dir)
            } catch (e: JpmNotFoundException) {
                return Problem(listOf(Result(dir, "jpm is not installed", e.message.orEmpty())))
            } catch (e: com.intellij.execution.ExecutionException) {
                return Problem(listOf(Result(dir, "jpm check could not run", e.message.orEmpty())))
            }
            if (result != null) failed.add(result)
        }
        return if (failed.isEmpty()) null else Problem(failed)
    }

    /** A `jpm check` that failed in [dir]: its [summary] line and everything it printed. */
    class Result(val dir: Path, val summary: String, val output: String)

    private class Problem(private val results: List<Result>) : CommitProblemWithDetails {
        override val text: String = results.joinToString("\n") { if (results.size == 1) it.summary else "${it.dir.fileName}: ${it.summary}" }
        override val showDetailsAction: String = "Show Output"

        override fun showDetails(project: Project) {
            val console = TextConsoleBuilderFactory.getInstance().createBuilder(project).console
            val descriptor = RunContentDescriptor(console, null, console.component, "jpm check")
            RunContentManager.getInstance(project).showRunContent(DefaultRunExecutor.getRunExecutorInstance(), descriptor)
            for (r in results) {
                if (results.size > 1) console.print("${r.dir}\n", ConsoleViewContentType.SYSTEM_OUTPUT)
                console.print(r.output.trimEnd() + "\n", ConsoleViewContentType.NORMAL_OUTPUT)
            }
        }
    }

    companion object {
        private const val ENABLED = "dev.jpm.intellij.commit.check"
        val ARGS = listOf("check")

        fun enabled(project: Project): Boolean = PropertiesComponent.getInstance(project).getBoolean(ENABLED)

        fun setEnabled(project: Project, value: Boolean) = PropertiesComponent.getInstance(project).setValue(ENABLED, value)

        /** The jpm projects among [projects] that hold these files, each file counting for the innermost one. */
        fun dirs(files: List<Path>, projects: List<Path>): List<Path> = files.mapNotNull { JpmFormatOnSave.rootFor(it, projects) }.distinct()

        /** Runs `jpm check` in [dir], stopping it when the commit is cancelled; null when it found no errors. */
        suspend fun check(dir: Path): Result? {
            val out = withContext(Dispatchers.IO) { run(dir) }
            if (out.exitCode == 0) return null
            val text = out.stdout + out.stderr
            return Result(dir, summary(text), text)
        }

        private suspend fun run(dir: Path): ProcessOutput {
            val handler = OSProcessHandler(Jpm.commandLine(dir, ARGS))
            return suspendCancellableCoroutine { waiting ->
                handler.addProcessListener(object : CapturingProcessAdapter() {
                    override fun processTerminated(event: ProcessEvent) {
                        super.processTerminated(event)
                        waiting.resume(output)
                    }
                })
                waiting.invokeOnCancellation { handler.destroyProcess() }
                handler.startNotify()
            }
        }

        /** jpm's last line, which counts the problems. */
        fun summary(output: String): String =
            output.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }?.removePrefix("error: ") ?: "jpm check failed"
    }
}
