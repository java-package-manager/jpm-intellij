package dev.jpm.intellij

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Path

class JpmFormatOnSaveTest {
    private fun apply(old: String, new: String): String {
        val e = JpmFormatOnSave.edit(old, new)
        return old.substring(0, e.start) + e.replacement + old.substring(e.end)
    }

    @Test
    fun editReplacesOnlyWhatChanged() {
        val old = "class A {\n  int x;\n}\n"
        val new = "class A {\n    int x;\n}\n"
        assertEquals(JpmFormatOnSave.Edit(12, 12, "  "), JpmFormatOnSave.edit(old, new))
        for ((a, b) in listOf(old to new, "aaa" to "aa", "aa" to "aaa", "" to "x", "x" to "", "abc" to "xyz", "abba" to "aba")) {
            assertEquals(b, apply(a, b))
        }
    }

    @Test
    fun theInnermostProjectHoldingTheFileRunsTheFormatter() {
        val roots = listOf(Path.of("/w"), Path.of("/w/core"), Path.of("/other"))
        assertEquals(Path.of("/w/core"), JpmFormatOnSave.rootFor(Path.of("/w/core/src/A.java"), roots))
        assertEquals(Path.of("/w"), JpmFormatOnSave.rootFor(Path.of("/w/cores/A.java"), roots))
        assertNull(JpmFormatOnSave.rootFor(Path.of("/elsewhere/A.java"), roots))
    }

    private fun project(dir: String, vararg extensions: JpmExtensionInfo) = JpmProjectInfo().apply {
        projectDir = dir
        extensionList = extensions.toList()
    }

    private fun ext(id: String, source: String, vararg commands: String) =
        JpmExtensionInfo(id, null, source, "1.0.0", null, commands.map { JpmExtensionCommand(it, null) })

    @Test
    fun aProjectThatDeclaresJpmFormatUsesIt() {
        val format = JpmFormatOnSave.FORMAT_ID
        val infos = listOf(project("/w", ext(format, "project", "format", "format check")),
            project("/w/tools", ext(format, "global", "format")),
            project("/other", ext("java-package-manager/maven-publish", "project", "maven-publish")),
            project("/fork", ext("someone/jpm-format", "project", "format")),
            project("/renamed", ext(format, "project")))
        assertTrue(JpmFormatOnSave.declaresJpmFormat(Path.of("/w/core/src/A.java"), infos))
        assertFalse(JpmFormatOnSave.declaresJpmFormat(Path.of("/w/tools/src/A.java"), infos))
        assertFalse(JpmFormatOnSave.declaresJpmFormat(Path.of("/other/src/A.java"), infos))
        assertTrue(JpmFormatOnSave.declaresJpmFormat(Path.of("/fork/src/A.java"), infos))
        assertTrue(JpmFormatOnSave.declaresJpmFormat(Path.of("/renamed/src/A.java"), infos))
        assertFalse(JpmFormatOnSave.declaresJpmFormat(Path.of("/elsewhere/A.java"), infos))
    }
}
