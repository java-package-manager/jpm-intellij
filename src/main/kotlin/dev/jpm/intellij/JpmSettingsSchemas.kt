package dev.jpm.intellij

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.jetbrains.jsonSchema.extension.JsonSchemaFileProvider
import com.jetbrains.jsonSchema.extension.JsonSchemaProviderFactory
import com.jetbrains.jsonSchema.extension.SchemaType
import com.jetbrains.jsonSchema.ide.JsonSchemaService
import com.jetbrains.jsonSchema.remote.JsonFileResolver
import java.nio.file.Path

/**
 * Completion, documentation and validation for the settings files of extensions (`jpm-format.jsonc`,
 * `mc-publish.jsonc`, ...), from the schema each extension declares (jpm's ADR 0026), as jpm's extensions/list reports
 * it (protocol 1.5, jpm 0.26). A settings file gets its schema in the folder of a loaded jpm project or of one of its
 * modules, where the extension reads it; elsewhere a file of that name is left alone. A file's own `"$schema"` still
 * wins, as IntelliJ decides.
 */
class JpmSettingsSchemaProviderFactory : JsonSchemaProviderFactory, DumbAware {
    override fun getProviders(project: Project): List<JsonSchemaFileProvider> =
        project.serviceIfCreated<JpmSettingsSchemas>()?.schemas.orEmpty().map(::JpmSettingsSchemaProvider)
}

/** The settings files of the extensions of a project's loaded jpm projects, and their schemas. */
@Service(Service.Level.PROJECT)
class JpmSettingsSchemas(private val project: Project) {
    @Volatile
    var schemas: List<SettingsSchema> = emptyList()
        private set

    /**
     * A settings file and its schema: files named [file] directly inside one of [folders] (system-independent
     * absolute paths) get [schema], a local path or, when [isUrl], an https URL. [extensions] names who declares it.
     */
    data class SettingsSchema(val file: String, val schema: String, val isUrl: Boolean, val folders: Set<String>,
                              val extensions: List<String>) {
        fun matches(name: String, folder: String?): Boolean = name == file && folder != null && normalize(folder) in folders
    }

    /** Serves the settings schemas of [infos], jpm's last load, and has the editor pick them up when they changed. */
    fun update(infos: List<JpmProjectInfo>) {
        val found = of(infos)
        for (s in found) if (!s.isUrl) LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(s.schema))
        if (found == schemas) return
        schemas = found
        ApplicationManager.getApplication().invokeLater({ JsonSchemaService.Impl.get(project).reset() }, project.disposed)
    }

    companion object {
        fun get(project: Project): JpmSettingsSchemas = project.service()

        /**
         * The settings schemas of the extensions of [infos]: each extension's settings file in its project's folder
         * and its modules' folders. The same file and schema from several projects or extensions become one entry.
         */
        fun of(infos: List<JpmProjectInfo>): List<SettingsSchema> {
            class Acc(val folders: LinkedHashSet<String> = LinkedHashSet(), val extensions: LinkedHashSet<String> = LinkedHashSet())
            val out = LinkedHashMap<Triple<String, String, Boolean>, Acc>()
            for (info in infos) {
                val folders = (listOf(info.projectDir) + info.modules.map { it.dir }).filter { it.isNotEmpty() }.map(::normalize)
                for (e in info.extensionList) {
                    val s = e.settings ?: continue
                    if (s.file.isEmpty() || s.schema.isEmpty()) continue
                    val acc = out.getOrPut(Triple(s.file, s.schema, s.schemaIsUrl)) { Acc() }
                    acc.folders.addAll(folders)
                    acc.extensions.add(e.id)
                }
            }
            return out.map { (k, v) -> SettingsSchema(k.first, k.second, k.third, v.folders, v.extensions.toList()) }
        }

        /** [path] as an absolute, normalized, system-independent path, as [VirtualFile.getPath] gives it. */
        fun normalize(path: String): String = FileUtil.toSystemIndependentName(Path.of(path).toAbsolutePath().normalize().toString())
    }
}

/** Gives the files of one [JpmSettingsSchemas.SettingsSchema] their schema, a local file or a remote one. */
class JpmSettingsSchemaProvider(val settings: JpmSettingsSchemas.SettingsSchema) : JsonSchemaFileProvider {
    override fun isAvailable(file: VirtualFile): Boolean {
        val parent = file.parent ?: return false
        return settings.matches(file.name, parent.path) || settings.matches(file.name, parent.canonicalPath)
    }

    override fun getName(): String = "jpm " + settings.file

    override fun getPresentableName(): String = settings.extensions.joinToString { it.substringAfterLast('/') }

    override fun getSchemaFile(): VirtualFile? =
        if (settings.isUrl) JsonFileResolver.urlToFile(settings.schema)
        else LocalFileSystem.getInstance().findFileByNioFile(Path.of(settings.schema))

    override fun getSchemaType(): SchemaType = if (settings.isUrl) SchemaType.remoteSchema else SchemaType.embeddedSchema

    override fun getRemoteSource(): String? = if (settings.isUrl) settings.schema else null
}
