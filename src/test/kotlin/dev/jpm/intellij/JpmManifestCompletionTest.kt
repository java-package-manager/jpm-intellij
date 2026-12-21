package dev.jpm.intellij

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.JavaCodeInsightFixtureTestCase

class JpmManifestCompletionTest : JavaCodeInsightFixtureTestCase() {
    private val graph = mapOf(
        "com.example:lib" to JpmGraphNode("1.0", listOf("org.a:one", "org.a:two", "workspace:core")),
        "org.a:one" to JpmGraphNode("1.1", listOf("com.example:lib")),
        "org.a:two" to JpmGraphNode("1.2", emptyList()),
        "workspace:core" to JpmGraphNode(null, listOf("org.b:three", "github:x/y")),
        "org.b:three" to JpmGraphNode("3.0", emptyList()),
        "github:x/y" to JpmGraphNode("4.0", emptyList()),
        "org.t:test" to JpmGraphNode("5.0", listOf("org.t:brought")),
        "org.t:brought" to JpmGraphNode("5.1", emptyList()),
    )

    private fun module(dir: String) = JpmModuleInfo().apply {
        name = "a"
        this.dir = dir
        graph = this@JpmManifestCompletionTest.graph
        dependencies = listOf("com.example:lib" to "runtime", "org.t:test" to "test").map { (k, s) -> JpmDependencyInfo().apply { key = k; scope = s } }
    }

    private fun complete(manifest: String): List<String> {
        val file: VirtualFile = myFixture.addFileToProject(Jpm.MANIFEST, manifest).virtualFile
        JpmSync.get(project).infos = listOf(JpmProjectInfo().apply { projectDir = file.parent.path; modules = listOf(module(file.parent.path)) })
        myFixture.configureFromExistingVirtualFile(file)
        myFixture.completeBasic()
        return myFixture.lookupElementStrings.orEmpty()
    }

    fun testADependencysExclusionsAreWhatItBringsIn() {
        assertEquals(listOf("org.a:one", "org.a:two", "org.b:three", "org.a:*"),
            complete("{ \"runtime\": { \"com.example:lib\": { \"version\": \"1\", \"exclude\": [\"<caret>\"] } } }"))
    }

    fun testListedExclusionsAreNotSuggestedAgain() {
        assertEquals(listOf("org.a:two", "org.a:*"),
            complete("{ \"runtime\": { \"com.example:lib\": { \"version\": \"1\", \"exclude\": [\"org.a:one\", \"org.a:<caret>\"] } } }"))
    }

    fun testTheManifestsOwnExclusionsLeaveOutTestDependencies() {
        assertEquals(listOf("org.a:one", "org.a:two", "org.b:three", "com.example:lib", "org.a:*").sorted(),
            complete("{ \"exclude\": [\"<caret>\"] }").sorted())
    }

    fun testAFilterCompletesWithTextResources() {
        myFixture.addFileToProject("src/assets/plugin.yml", "v: 1")
        myFixture.addFileToProject("src/assets/lang/en.properties", "a=1")
        myFixture.addFileToProject("src/assets/logo.png", "x")
        assertEquals(listOf("lang/en.properties", "plugin.yml"), complete("{ \"filter\": [\"<caret>\"] }"))
    }

    fun testAChosenFileReplacesWhatWasTyped() {
        myFixture.addFileToProject("src/assets/lang/en.properties", "a=1")
        complete("{ \"filter\": [\"lang/e<caret>\"] }")
        myFixture.checkResult("{ \"filter\": [\"lang/en.properties\"] }")
    }

    fun testProjectLockIsGenerated() {
        val lock = myFixture.addFileToProject("app/project.lock", "{}").virtualFile
        val filter = JpmGeneratedLockfile()
        assertFalse(filter.isGeneratedSource(lock, project))
        val manifest = myFixture.addFileToProject("app/project.jsonc", "{}").virtualFile
        assertTrue(com.intellij.openapi.roots.GeneratedSourcesFilter.isGeneratedSourceByAnyFilter(lock, project))
        assertFalse(filter.isGeneratedSource(manifest, project))
    }
}
