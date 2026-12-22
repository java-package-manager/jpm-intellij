package dev.jpm.intellij

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.customization.LspCompletionCustomizer
import com.intellij.platform.lsp.api.customization.LspCompletionDisabled
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspHoverCustomizer
import com.intellij.platform.lsp.api.customization.LspHoverDisabled
import com.intellij.util.text.VersionComparatorUtil
import java.nio.file.Path

/**
 * Starts jpm's language server, `jpm lsp`, for the files opened in a jpm project, unless [JpmSettingsState.languageServer]
 * is off: one server for each jpm project, which gets the files whose innermost jpm project that is. It finds the problems
 * of project.jsonc itself and passes other files on to the language servers of the extensions that are for them, such as
 * jpm-format's. What they find are the editor's warnings and errors, with their fixes as quick fixes.
 */
class JpmLspProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (!JpmSettings.get().state.languageServer || !file.isInLocalFileSystem) return
        val sync = JpmSync.get(project)
        val dir = serverRoot(file.toNioPath(), sync.infos.orEmpty(), sync.roots()) ?: return
        val root = LocalFileSystem.getInstance().findFileByNioFile(dir) ?: return
        clientStarter.ensureClientStarted(JpmLspDescriptor(project, root, dir))
    }

    companion object {
        /** The first jpm with `jpm lsp`. */
        const val SINCE = "0.35.0"

        /**
         * The folder of the jpm project whose server gets [file]: its innermost jpm project among [roots], if that is
         * loaded by a jpm that has a language server; else null.
         */
        fun serverRoot(file: Path, infos: List<JpmProjectInfo>, roots: List<Path>): Path? =
            JpmFormatOnSave.rootFor(file, roots)?.takeIf { it in servers(infos) }

        /**
         * The folders that have a server, each with what the server reads once, when it starts: jpm's version and the
         * extensions with theirs.
         */
        fun servers(infos: List<JpmProjectInfo>): Map<Path, List<String>> =
            infos.filter { it.projectDir.isNotEmpty() && VersionComparatorUtil.compare(it.jpmVersion, SINCE) >= 0 }
                .associate { info -> Path.of(info.projectDir) to listOf("${info.jpmVersion}") + info.extensionList.map { "${it.id} ${it.version}" } }

        /** Stops the servers and starts those the open files need now, in every open project. */
        fun restartAll() {
            for (project in ProjectManager.getInstance().openProjects) restart(project)
        }

        fun restart(project: Project) {
            if (!project.isDisposed) LspClientManager.getInstance(project).stopAndRestartClientsIfNeeded(JpmLspProvider::class.java)
        }
    }
}

/** Completion and documentation in project.jsonc stay the IDE's, from jpm's JSON Schema and the plugin's own completion. */
class JpmLspDescriptor(project: Project, root: VirtualFile, private val dir: Path) : LspClientDescriptor(project, "jpm", root) {
    override fun isSupportedFile(file: VirtualFile): Boolean {
        if (!file.isInLocalFileSystem) return false
        val sync = JpmSync.get(project)
        return JpmLspProvider.serverRoot(file.toNioPath(), sync.infos.orEmpty(), sync.roots()) == dir
    }

    override fun createCommandLine(): GeneralCommandLine = try {
        Jpm.commandLine(dir, listOf("lsp"))
    } catch (e: JpmNotFoundException) {
        throw ExecutionException(e.message, e)
    }

    override val lspCustomization: LspCustomization = object : LspCustomization() {
        override val completionCustomizer: LspCompletionCustomizer = LspCompletionDisabled
        override val hoverCustomizer: LspHoverCustomizer = LspHoverDisabled
    }
}

/** Restarts the servers when a reload changes which there are, or the extensions one of them has. */
class JpmLspRestarter(private val project: Project) : JpmSync.Listener {
    @Volatile
    private var served: Map<Path, List<String>>? = null

    override fun changed() {
        val now = JpmLspProvider.servers(JpmSync.get(project).infos.orEmpty())
        if (now == served) return
        served = now
        JpmLspProvider.restart(project)
    }
}
