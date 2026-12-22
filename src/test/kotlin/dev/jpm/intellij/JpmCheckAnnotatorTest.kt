package dev.jpm.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path

/** Asks a real jpm (on this machine, or JPM_TEST_EXE) about a manifest; skipped where there is none. */
class JpmCheckAnnotatorTest : BasePlatformTestCase() {
    private fun found(manifest: String): List<JpmCheckAnnotator.Found>? {
        System.getenv("JPM_TEST_EXE")?.let { JpmSettings.get().state.jpmPath = it }
        if (Jpm.executable() == null) {
            println("Skipped: no jpm (install it, or set JPM_TEST_EXE)")
            return null
        }
        val dir: Path = Files.createTempDirectory("jpm-check")
        Files.writeString(dir.resolve(Jpm.MANIFEST), manifest)
        return JpmCheckAnnotator().doAnnotate(JpmCheckAnnotator.Input(dir.resolve(Jpm.MANIFEST), 1))
    }

    fun testADependencyThatCannotBeResolvedIsReported() {
        val repository = Files.createTempDirectory("jpm-empty-repository").toUri()
        val found = found("{\n  \"name\": \"app\",\n  \"repositories\": [\"$repository\"],\n  \"runtime\": { \"org.example.nope:gone\": \"1.0.0\" }\n}\n") ?: return
        assertTrue(found.joinToString { "${it.line}: ${it.message}" }, found.any { "org.example.nope:gone" in it.message })
    }

    fun testWhatTheLanguageServerFindsIsNotReportedTwice() {
        val found = found("{\n  \"name\": \"app\",\n  \"runtim\": {}\n}\n") ?: return
        assertEquals(emptyList<String>(), found.map { it.message })
    }
}
