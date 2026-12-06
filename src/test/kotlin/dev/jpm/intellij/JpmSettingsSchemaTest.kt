package dev.jpm.intellij

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jetbrains.jsonSchema.ide.JsonSchemaService
import com.jetbrains.jsonSchema.impl.inspections.JsonSchemaComplianceInspection
import java.nio.file.Files
import java.nio.file.Path

/**
 * An extension's settings file gets the schema jpm reports for it (extensions/list, protocol 1.5) in the folders of
 * the loaded projects and their modules. The light fixture's files live in `/src`, which stands in for the project.
 */
class JpmSettingsSchemaTest : BasePlatformTestCase() {
    private lateinit var dir: Path
    private lateinit var schema: Path

    override fun setUp() {
        super.setUp()
        dir = Files.createTempDirectory("jpm-settings-schema")
        VfsRootAccess.allowRootAccess(testRootDisposable, dir.toString())
        schema = dir.resolve("git-src/java-package-manager/jpm-format/abc/jpm-format.schema.json")
        Files.createDirectories(schema.parent)
        Files.writeString(schema, SCHEMA)
        serve(listOf(JpmProjectInfo().apply {
            projectDir = "/src"
            modules = listOf(JpmModuleInfo().apply { name = "core"; this.dir = "/src/core" })
            extensionList = listOf(JpmExtensionInfo("java-package-manager/jpm-format", null, "project", "0.3.0", null, emptyList(),
                settings = JpmExtensionSettings("jpm-format.jsonc", schema.toString(), false)))
        }))
        myFixture.enableInspections(JsonSchemaComplianceInspection())
    }

    override fun tearDown() {
        try {
            serve(emptyList())
            dir.toFile().deleteRecursively()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    private fun serve(infos: List<JpmProjectInfo>) {
        JpmSettingsSchemas.get(project).update(infos)
        JsonSchemaService.Impl.get(project).reset()
    }

    private fun schemasOf(path: String, text: String) =
        JsonSchemaService.Impl.get(project).getSchemaFilesForFile(myFixture.addFileToProject(path, text).virtualFile)

    fun testTheSettingsFileInTheProjectFolderGetsTheExtensionsSchema() {
        assertTrue(schemasOf("jpm-format.jsonc", "{}").any { it.path == schema.toString().replace('\\', '/') })
    }

    fun testAModuleFolderToo() {
        assertTrue(schemasOf("core/jpm-format.jsonc", "{}").any { it.name == "jpm-format.schema.json" })
    }

    fun testOtherFoldersAndFilesAreLeftAlone() {
        assertFalse(schemasOf("core/src/jpm-format.jsonc", "{}").any { it.name == "jpm-format.schema.json" })
        assertFalse(schemasOf("other.jsonc", "{}").any { it.name == "jpm-format.schema.json" })
    }

    fun testMistakesAreFlaggedAndFieldsComplete() {
        myFixture.configureByText("jpm-format.jsonc", """{ "indent": "four" }""")
        val warnings = myFixture.doHighlighting(HighlightSeverity.WARNING).map { it.description.orEmpty() }
        assertTrue(warnings.toString(), warnings.any { "integer" in it.lowercase() || "number" in it.lowercase() })
        myFixture.configureByText("jpm-format.jsonc", """{ "<caret>" }""")
        myFixture.completeBasic()
        assertContainsElements(myFixture.lookupElementStrings.orEmpty(), "indent", "lineLength")
    }

    fun testRemovingTheExtensionRemovesTheSchema() {
        serve(emptyList())
        assertFalse(schemasOf("jpm-format.jsonc", "{}").any { it.name == "jpm-format.schema.json" })
    }

    companion object {
        private val SCHEMA = """
            {
              "${'$'}schema": "http://json-schema.org/draft-07/schema#",
              "type": "object",
              "additionalProperties": false,
              "properties": {
                "${'$'}schema": { "type": "string" },
                "indent": { "type": "integer", "description": "Spaces per level." },
                "lineLength": { "type": "integer" }
              }
            }
        """.trimIndent()
    }
}
