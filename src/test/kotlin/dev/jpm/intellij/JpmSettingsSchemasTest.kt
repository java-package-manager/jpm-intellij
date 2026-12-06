package dev.jpm.intellij

import dev.jpm.api.model.Extension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Path

class JpmSettingsSchemasTest {
    private val formatSchema = "/home/me/.jpm/git-src/java-package-manager/jpm-format/abc/jpm-format.schema.json"
    private val format = JpmExtensionSettings("jpm-format.jsonc", formatSchema, false)
    private val publish = JpmExtensionSettings("mc-publish.jsonc", "https://example.org/mc-publish.schema.json", true)

    private fun ext(id: String, settings: JpmExtensionSettings?, source: String = "project") =
        JpmExtensionInfo(id, null, source, "1.0.0", null, emptyList(), settings = settings)

    private fun project(dir: String, modules: List<String>, vararg extensions: JpmExtensionInfo) = JpmProjectInfo().apply {
        projectDir = dir
        this.modules = modules.map { m -> JpmModuleInfo().apply { name = Path.of(m).fileName.toString(); this.dir = m } }
        extensionList = extensions.toList()
    }

    private fun n(path: String) = JpmSettingsSchemas.normalize(path)

    @Test
    fun mapsJpmsSettingsToTheModel() {
        val e = JpmApi.extension(Extension("java-package-manager/jpm-format", "github:java-package-manager/jpm-format", "0.3.0",
            "project", null, null, null, null, Extension.Settings("jpm-format.jsonc", formatSchema)))
        assertEquals(format, e.settings)
        val url = JpmApi.extension(Extension("a/b", null, "1.0.0", "global", null, null, null, null,
            Extension.Settings("b.jsonc", "https://example.org/b.schema.json")))
        assertEquals(JpmExtensionSettings("b.jsonc", "https://example.org/b.schema.json", true), url.settings)
    }

    @Test
    fun anExtensionWithoutSettingsOrAnOlderJpmHasNone() {
        assertNull(JpmApi.extension(Extension("a/b", null, "1.0.0", "project", null, null, null, null, null)).settings)
        assertNull(JpmApi.extension(Extension("a/b", null, "1.0.0", "project", null, null, null, null)).settings)
    }

    @Test
    fun eachSettingsFileGetsItsProjectsAndModulesFolders() {
        val infos = listOf(project("/work/app", listOf("/work/app/core", "/work/app/plugin"),
            ext("java-package-manager/jpm-format", format), ext("someone/tool", null), ext("java-package-manager/mc-publish", publish, "global")))
        val schemas = JpmSettingsSchemas.of(infos)
        assertEquals(listOf("jpm-format.jsonc", "mc-publish.jsonc"), schemas.map { it.file })
        val f = schemas[0]
        assertEquals(formatSchema, f.schema)
        assertFalse(f.isUrl)
        assertEquals(setOf(n("/work/app"), n("/work/app/core"), n("/work/app/plugin")), f.folders)
        assertEquals(listOf("java-package-manager/jpm-format"), f.extensions)
        assertTrue(schemas[1].isUrl)
    }

    @Test
    fun theSameSchemaInSeveralProjectsIsOneEntry() {
        val infos = listOf(project("/work/a", listOf("/work/a"), ext("java-package-manager/jpm-format", format)),
            project("/work/b", listOf("/work/b"), ext("java-package-manager/jpm-format", format, "global")))
        val schemas = JpmSettingsSchemas.of(infos)
        assertEquals(1, schemas.size)
        assertEquals(setOf(n("/work/a"), n("/work/b")), schemas[0].folders)
    }

    @Test
    fun anotherVersionsSchemaIsAnotherEntry() {
        val older = format.copy(schema = "/home/me/.jpm/git-src/java-package-manager/jpm-format/old/jpm-format.schema.json")
        val infos = listOf(project("/work/a", listOf("/work/a"), ext("java-package-manager/jpm-format", format)),
            project("/work/b", listOf("/work/b"), ext("java-package-manager/jpm-format", older)))
        val schemas = JpmSettingsSchemas.of(infos)
        assertEquals(2, schemas.size)
        assertTrue(schemas[0].matches("jpm-format.jsonc", "/work/a"))
        assertFalse(schemas[0].matches("jpm-format.jsonc", "/work/b"))
        assertTrue(schemas[1].matches("jpm-format.jsonc", "/work/b"))
    }

    @Test
    fun onlyFilesOfThatNameDirectlyInAProjectOrModuleFolderMatch() {
        val s = JpmSettingsSchemas.of(listOf(project("/work/app", listOf("/work/app/core"), ext("java-package-manager/jpm-format", format))))[0]
        assertTrue(s.matches("jpm-format.jsonc", "/work/app"))
        assertTrue(s.matches("jpm-format.jsonc", "/work/app/core"))
        assertTrue(s.matches("jpm-format.jsonc", "/work/app/core/"))
        assertFalse(s.matches("jpm-format.jsonc", "/work/app/core/src"))
        assertFalse(s.matches("jpm-format.jsonc", "/work"))
        assertFalse(s.matches("other.jsonc", "/work/app"))
        assertFalse(s.matches("jpm-format.jsonc", null))
    }

    @Test
    fun noExtensionsNoSchemas() {
        assertEquals(emptyList<JpmSettingsSchemas.SettingsSchema>(), JpmSettingsSchemas.of(listOf(project("/work/app", listOf("/work/app")))))
    }

    @Test
    fun theProviderServesALocalFileOrAUrl() {
        val schemas = JpmSettingsSchemas.of(listOf(project("/work/app", listOf("/work/app"),
            ext("java-package-manager/jpm-format", format), ext("java-package-manager/mc-publish", publish))))
        val local = JpmSettingsSchemaProvider(schemas[0])
        assertEquals(com.jetbrains.jsonSchema.extension.SchemaType.embeddedSchema, local.schemaType)
        assertNull(local.remoteSource)
        assertEquals("jpm-format", local.presentableName)
        val remote = JpmSettingsSchemaProvider(schemas[1])
        assertEquals(com.jetbrains.jsonSchema.extension.SchemaType.remoteSchema, remote.schemaType)
        assertEquals("https://example.org/mc-publish.schema.json", remote.remoteSource)
    }
}
