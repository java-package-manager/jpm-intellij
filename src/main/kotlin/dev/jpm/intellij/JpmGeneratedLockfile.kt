package dev.jpm.intellij

import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.GeneratedSourcesFilter
import com.intellij.openapi.vfs.VirtualFile

/** Marks project.lock as generated, so the editor warns before someone edits what the next `jpm install` rewrites. */
class JpmGeneratedLockfile : GeneratedSourcesFilter() {
    override fun isGeneratedSource(file: VirtualFile, project: Project): Boolean =
        file.name == Jpm.LOCKFILE && file.parent?.findChild(Jpm.MANIFEST) != null
}
