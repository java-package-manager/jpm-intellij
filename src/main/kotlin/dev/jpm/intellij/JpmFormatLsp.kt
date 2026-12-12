package dev.jpm.intellij

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspDiagnosticsCustomizer
import com.intellij.platform.lsp.api.customization.LspDiagnosticsSupport
import org.eclipse.lsp4j.Diagnostic
import java.nio.file.Path

/**
 * Starts jpm-format's language server, `jpm format lsp`, for the files opened in a jpm project that declares
 * jpm-format in its `"extensions"`, unless [JpmSettingsState.languageServer] is off: one server for each such project
 * folder, which gets the files whose innermost jpm project that folder is. The server decides what it handles: Java
 * and every file type jpm-format formats (Properties, JSON, XML, Markdown, YAML, TOML and those its `"files"` give
 * steps); it leaves the others alone. Its findings are the editor's warnings and errors, with their fixes as quick
 * fixes.
 */
class JpmFormatLspProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (!JpmSettings.get().state.languageServer || !file.isInLocalFileSystem) return
        val sync = JpmSync.get(project)
        val dir = serverRoot(file.toNioPath(), sync.infos.orEmpty(), sync.roots()) ?: return
        val root = LocalFileSystem.getInstance().findFileByNioFile(dir) ?: return
        clientStarter.ensureClientStarted(JpmFormatLspDescriptor(project, root, dir))
    }

    companion object {
        /**
         * The folder of the jpm project whose server gets [file]: its innermost jpm project among [roots], if that
         * declares jpm-format; else null.
         */
        fun serverRoot(file: Path, infos: List<JpmProjectInfo>, roots: List<Path>): Path? {
            val dir = JpmFormatOnSave.rootFor(file, roots) ?: return null
            return dir.takeIf { JpmFormatOnSave.declaresJpmFormat(file, infos) }
        }

        /** The folders that have a server: each of [roots] that declares jpm-format. */
        fun serverRoots(infos: List<JpmProjectInfo>, roots: List<Path>): Set<Path> =
            roots.filter { JpmFormatOnSave.declaresJpmFormat(it, infos) }.toSet()

        /** Stops the servers and starts those the open files need now, in every open project. */
        fun restartAll() {
            for (project in ProjectManager.getInstance().openProjects) restart(project)
        }

        fun restart(project: Project) {
            if (!project.isDisposed) LspClientManager.getInstance(project).stopAndRestartClientsIfNeeded(JpmFormatLspProvider::class.java)
        }
    }
}

class JpmFormatLspDescriptor(project: Project, root: VirtualFile, private val dir: Path) :
    LspClientDescriptor(project, "jpm-format", root) {
    override fun isSupportedFile(file: VirtualFile): Boolean {
        if (!file.isInLocalFileSystem) return false
        val sync = JpmSync.get(project)
        return JpmFormatLspProvider.serverRoot(file.toNioPath(), sync.infos.orEmpty(), sync.roots()) == dir
    }

    override fun createCommandLine(): GeneralCommandLine = try {
        Jpm.commandLine(dir, listOf(JpmFormatOnSave.FORMAT_COMMAND, "lsp"))
    } catch (e: JpmNotFoundException) {
        throw ExecutionException(e.message, e)
    }

    override val lspCustomization: LspCustomization = object : LspCustomization() {
        override val diagnosticsCustomizer: LspDiagnosticsCustomizer = JpmFormatDiagnostics()
    }
}

/**
 * The server's diagnostics, without jpm's own problems with a project.jsonc (source `jpm`), which
 * [JpmCheckAnnotator] already shows.
 */
class JpmFormatDiagnostics : LspDiagnosticsSupport() {
    override fun createAnnotation(holder: AnnotationHolder, diagnostic: Diagnostic, textRange: TextRange, quickFixes: List<IntentionAction>) {
        if (diagnostic.source == JPM_SOURCE) return
        super.createAnnotation(holder, diagnostic, textRange, quickFixes)
    }

    companion object {
        const val JPM_SOURCE = "jpm"
    }
}

/**
 * Restarts the servers when a reload changes which jpm projects declare jpm-format, so a project that adds it gets
 * a server and one that drops it loses it.
 */
class JpmFormatLspRestarter(private val project: Project) : JpmSync.Listener {
    @Volatile
    private var served: Set<Path>? = null

    override fun changed() {
        val sync = JpmSync.get(project)
        val now = JpmFormatLspProvider.serverRoots(sync.infos.orEmpty(), sync.roots())
        if (now == served) return
        served = now
        JpmFormatLspProvider.restart(project)
    }
}
