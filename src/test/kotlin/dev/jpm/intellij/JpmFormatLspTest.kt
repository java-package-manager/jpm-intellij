package dev.jpm.intellij

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path

class JpmFormatLspTest {
    private fun project(dir: String, vararg extensions: JpmExtensionInfo) = JpmProjectInfo().apply {
        projectDir = dir
        extensionList = extensions.toList()
    }

    private fun format(source: String = "project") =
        JpmExtensionInfo(JpmFormatOnSave.FORMAT_ID, null, source, "1.0.0", null, listOf(JpmExtensionCommand("format", null)))

    private val infos = listOf(project("/w", format()), project("/w/core", format()), project("/w/tools", format("global")),
        project("/plain"))
    private val roots = listOf(Path.of("/w"), Path.of("/w/core"), Path.of("/w/tools"), Path.of("/plain"))

    @Test
    fun eachFileGoesToTheServerOfItsInnermostProject() {
        assertEquals(Path.of("/w/core"), JpmFormatLspProvider.serverRoot(Path.of("/w/core/README.md"), infos, roots))
        assertEquals(Path.of("/w"), JpmFormatLspProvider.serverRoot(Path.of("/w/docs/notes.yaml"), infos, roots))
        assertNull(JpmFormatLspProvider.serverRoot(Path.of("/w/tools/src/A.java"), infos, roots))
        assertNull(JpmFormatLspProvider.serverRoot(Path.of("/plain/pom.xml"), infos, roots))
        assertNull(JpmFormatLspProvider.serverRoot(Path.of("/elsewhere/A.java"), infos, roots))
    }

    @Test
    fun theProjectsThatDeclareJpmFormatHaveAServer() {
        assertEquals(setOf(Path.of("/w"), Path.of("/w/core")), JpmFormatLspProvider.serverRoots(infos, roots))
    }
}
