package dev.jpm.intellij

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.util.execution.ParametersListUtil
import java.nio.file.Path

/**
 * An IDE action for every task of the tool window, so the keymap can give it a shortcut. An action's id names the
 * command and the folder it runs in, relative to the IDE project, so one shortcut runs `jpm build` in every project.
 */
object JpmTaskActions {
    const val PREFIX = "Jpm.Task."

    /** The tasks of these jpm projects by action id; [base] is the IDE project's folder. */
    fun tasks(base: Path, infos: List<JpmProjectInfo>): Map<String, JpmTask> {
        val folders = HashMap<Path, String>()
        val out = LinkedHashMap<String, JpmTask>()
        for (info in infos) {
            val tasks = JpmTasks.forProject(info).flatMap { it.tasks } +
                if (info.workspace) info.modules.flatMap { JpmTasks.forModule(info, it) } else emptyList()
            for (t in tasks) {
                val folder = folders.getOrPut(t.dir) { real(base).relativize(real(t.dir)).joinToString("/") }
                out.putIfAbsent(PREFIX + ParametersListUtil.join(t.args) + if (folder.isEmpty()) "" else "@$folder", t)
            }
        }
        return out
    }

    fun tasks(project: Project): Map<String, JpmTask> {
        val base = Jpm.baseDir(project) ?: return emptyMap()
        return tasks(base, JpmSync.get(project).infos.orEmpty())
    }

    private fun real(dir: Path): Path = try { dir.toRealPath() } catch (e: java.io.IOException) { dir.toAbsolutePath().normalize() }

    /** Makes the actions for these ids that do not exist yet. */
    fun register(ids: Collection<String>) {
        val manager = ActionManager.getInstance()
        for (id in ids) if (manager.getActionOrStub(id) == null) manager.registerAction(id, JpmTaskAction(id), PluginId.getId(JpmUnloader.PLUGIN_ID))
    }

    /** Removes every task action; the keymap keeps their shortcuts for the next time they are registered. */
    fun unregister() {
        val manager = ActionManager.getInstance()
        for (id in manager.getActionIdList(PREFIX)) manager.unregisterAction(id)
    }

    /** What the keymap calls an action: `jpm build`, or `jpm build (app)` for one that runs in a folder below the project. */
    fun text(id: String): String {
        val task = id.removePrefix(PREFIX)
        val at = task.lastIndexOf('@')
        return if (at < 0) "jpm $task" else "jpm ${task.substring(0, at)} (${task.substring(at + 1)})"
    }
}

/** Runs the task with this action id in the current project; hidden in projects that do not have it. */
class JpmTaskAction(private val id: String) : DumbAwareAction() {
    init {
        templatePresentation.setText(JpmTaskActions.text(id), false)
    }

    private fun task(e: AnActionEvent): JpmTask? = e.project?.let { JpmTaskActions.tasks(it)[id] }

    override fun actionPerformed(e: AnActionEvent) {
        val task = task(e) ?: return
        JpmConfigurationType.run(e.project ?: return, task.args, task.dir)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = task(e) != null
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}

/** Registers the actions of a project's tasks whenever jpm projects were loaded. */
class JpmTaskActionRegistrar(private val project: Project) : JpmSync.Listener {
    override fun changed() = JpmTaskActions.register(JpmTaskActions.tasks(project).keys)
}
