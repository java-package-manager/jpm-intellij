package dev.jpm.intellij

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path

class JpmLspTest {
    private fun project(dir: String, jpm: String? = "0.35.0", format: String? = null) = JpmProjectInfo().apply {
        projectDir = dir
        jpmVersion = jpm
        extensionList = listOfNotNull(format).map { JpmExtensionInfo(JpmFormatOnSave.FORMAT_ID, null, "project", it, null, emptyList()) }
    }

    @Test
    fun eachFileGoesToTheServerOfItsInnermostProject() {
        val infos = listOf(project("/w"), project("/w/core"))
        val roots = listOf(Path.of("/w"), Path.of("/w/core"), Path.of("/w/broken"))
        assertEquals(Path.of("/w/core"), JpmLspProvider.serverRoot(Path.of("/w/core/README.md"), infos, roots))
        assertEquals(Path.of("/w"), JpmLspProvider.serverRoot(Path.of("/w/project.jsonc"), infos, roots))
        assertNull(JpmLspProvider.serverRoot(Path.of("/w/broken/A.java"), infos, roots))
        assertNull(JpmLspProvider.serverRoot(Path.of("/elsewhere/A.java"), infos, roots))
    }

    @Test
    fun onlyAJpmWithALanguageServerIsStarted() {
        val infos = listOf(project("/old", "0.34.0"), project("/unknown", null), project("/new", "0.35.0"), project("/newer", "0.100.0"))
        assertEquals(setOf(Path.of("/new"), Path.of("/newer")), JpmLspProvider.servers(infos).keys)
    }

    @Test
    fun anotherVersionOfAnExtensionNeedsAnotherServer() {
        val before = JpmLspProvider.servers(listOf(project("/w", format = "0.20.0")))
        assertEquals(before, JpmLspProvider.servers(listOf(project("/w", format = "0.20.0"))))
        assertNotEquals(before, JpmLspProvider.servers(listOf(project("/w", format = "0.21.0"))))
        assertNotEquals(before, JpmLspProvider.servers(listOf(project("/w"))))
    }
}
