package dev.jpm.intellij

/** A jpm project as the plugin uses it, made by [JpmApi] from jpm's protocol answers. */
class JpmProjectInfo {
    var jpmVersion: String? = null
    var projectDir: String = ""
    var name: String = ""
    var version: String? = null
    var workspace: Boolean = false
    var scripts: List<String>? = null
    var modules: List<JpmModuleInfo> = emptyList()
    /** The extensions this project can run: the ones it declares, then the global ones (jpm's extensions/list). */
    var extensionList: List<JpmExtensionInfo> = emptyList()

    fun copy(): JpmProjectInfo = JpmProjectInfo().also {
        it.jpmVersion = jpmVersion
        it.projectDir = projectDir
        it.name = name
        it.version = version
        it.workspace = workspace
        it.scripts = scripts
        it.modules = modules
        it.extensionList = extensionList
    }
}

/**
 * An extension as its manifest (the `"extension"` block of its own project.jsonc) describes it: [id] such as
 * `java-package-manager/jpm-format`, [source] `project` or `global`, its commands, the built-in commands it runs
 * [after], its checks, and the [settings] file it reads.
 */
class JpmExtensionInfo(val id: String, val key: String?, val source: String, val version: String?, val description: String?,
                       val commands: List<JpmExtensionCommand>, val after: List<String> = emptyList(),
                       val checks: List<JpmExtensionCheck> = emptyList(), val settings: JpmExtensionSettings? = null) {
    /** The last part of [id], which names the extension in `ext:<name>/...` and in the tool window. */
    val shortName: String get() = id.substringAfterLast('/')
}

/**
 * A command of an extension: [name] is what follows `jpm`, such as `mc-publish` or `format check`; [aliases] are
 * shared names that other extensions may take too, such as `publish`.
 */
class JpmExtensionCommand(val name: String, val description: String?, val aliases: List<String> = emptyList(),
                          val arguments: List<JpmCommandArgument> = emptyList(), val options: List<JpmCommandOption> = emptyList(),
                          val requires: List<String> = emptyList(), val parallel: Boolean = false)

/** An argument of a command, given without a flag; [argument] is the kind of value, as for [JpmCommandOption]. */
class JpmCommandArgument(val name: String, val argument: String?, val description: String?, val repeatable: Boolean, val required: Boolean)

/**
 * An option of a command, such as `--module`; [argument] is the kind of value it takes (`module`, `file`, `dir` or
 * any other word), or null for a flag. [shortName] is its short form, such as `-m`, which jpm 0.24 accepts in its
 * place (jpm's ADR 0025).
 */
class JpmCommandOption(val name: String, val argument: String?, val repeatable: Boolean, val description: String?,
                       val shortName: String? = null) {
    /** The option as help shows it: `-m, --module`, or `--module` without a short form. */
    val label: String get() = if (shortName == null) name else "$shortName, $name"

    /** Whether [word] is this option, by either form. */
    fun named(word: String): Boolean = word == name || word == shortName
}

/** A check an extension adds to `jpm check`. */
class JpmExtensionCheck(val id: String, val description: String?)

/**
 * The settings file an extension reads, such as `jpm-format.jsonc`: [file] is a file name, looked for in the project's
 * folder and its modules' folders; [schema] is that file's JSON Schema, the absolute path of a file in the extension's
 * checkout or, when [schemaIsUrl], an https URL (jpm's ADR 0026, protocol 1.5).
 */
data class JpmExtensionSettings(val file: String, val schema: String, val schemaIsUrl: Boolean)

class JpmModuleInfo {
    var name: String = ""
    var group: String? = null
    var version: String? = null
    var dir: String = ""
    var relativeDir: String? = null
    var main: Map<String, String>? = null
    var layout: String? = null
    var sourceDir: String = ""
    var resourceDir: String = ""
    var testDir: String? = null
    var testResourceDir: String? = null
    var generatedSourceDir: String? = null
    var excludeDirs: List<String>? = null
    var scripts: List<String>? = null
    var java: String? = null
    var javaHome: String? = null
    var javaError: String? = null
    var release: Int? = null
    /**
     * The javac options that change what the module's code may use, such as `--add-reads`: its own `javacArgs`,
     * then the ones jpm adds for a named module. Paths are left out; IntelliJ derives them from the dependencies.
     */
    var javacOptions: List<String>? = null
    var dependencies: List<JpmDependencyInfo>? = null
    var ideDependencies: List<JpmIdeDependency>? = null
    /** Every package on the module's classpaths with the packages it depends on, for the dependency tree. */
    var graph: Map<String, JpmGraphNode>? = null

    /** Whether the module has test sources; worked out by the plugin after loading, not reported by jpm. */
    @Transient
    var hasTests: Boolean = false

    fun copy(): JpmModuleInfo = JpmModuleInfo().also {
        it.name = name
        it.group = group
        it.version = version
        it.dir = dir
        it.relativeDir = relativeDir
        it.main = main
        it.layout = layout
        it.sourceDir = sourceDir
        it.resourceDir = resourceDir
        it.testDir = testDir
        it.testResourceDir = testResourceDir
        it.generatedSourceDir = generatedSourceDir
        it.excludeDirs = excludeDirs
        it.scripts = scripts
        it.java = java
        it.javaHome = javaHome
        it.javaError = javaError
        it.release = release
        it.javacOptions = javacOptions
        it.dependencies = dependencies
        it.ideDependencies = ideDependencies
        it.graph = graph
        it.hasTests = hasTests
    }
}

/** A dependency as declared in project.jsonc. */
class JpmDependencyInfo {
    var key: String = ""
    var kind: String? = null
    var scope: String? = null
    var spec: String? = null
    var resolved: String? = null
    var module: String? = null
}

/** A package on the module's classpaths, with the narrowest scope it is needed in. */
class JpmIdeDependency {
    var id: String = ""
    /** compile, provided, runtime or test. */
    var scope: String = "compile"
    /** Set for workspace modules. */
    var module: String? = null
    var version: String? = null
    var jars: List<String>? = null
    var sources: String? = null
}

/** A package in a module's dependency graph: its version and the packages it depends on. */
class JpmGraphNode(val version: String?, val dependencies: List<String>)

/** A module's dependency tree, as `jpm why` and `gradle dependencies` show it. */
object JpmDependencyTree {
    /** A line of the tree: a package, its version, and whether it was shown above already (and is not expanded again). */
    class Line(val id: String, val version: String?, val repeated: Boolean, val children: List<Line>)

    /** The tree below one package; each package is expanded the first time it appears, and marked as repeated after that. */
    fun below(graph: Map<String, JpmGraphNode>, id: String, seen: MutableSet<String> = HashSet()): Line {
        val node = graph[id]
        if (!seen.add(id)) return Line(id, node?.version, true, emptyList())
        return Line(id, node?.version, false, node?.dependencies.orEmpty().map { below(graph, it, seen) })
    }
}
