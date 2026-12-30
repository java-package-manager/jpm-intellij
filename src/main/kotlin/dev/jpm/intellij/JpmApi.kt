package dev.jpm.intellij

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import dev.jpm.api.client.JpmClient
import dev.jpm.api.client.JpmError
import dev.jpm.api.client.JpmNotInstalled
import dev.jpm.api.client.ProtocolMismatch
import dev.jpm.api.client.Results
import dev.jpm.api.model.Classpaths
import dev.jpm.api.model.Module
import dev.jpm.api.model.Package
import dev.jpm.api.model.Project
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Talks to jpm over its protocol (`jpm api`) with jpm's client, dev.jpm:jpm-api, and turns its answers into the
 * plugin's model. A connection lives for one call: jpm reads the project afresh every time.
 */
object JpmApi {
    /** This plugin's version, from the plugin.xml the build stamps it into (the platform's lookups are internal API). */
    private val pluginVersion: String by lazy {
        val xml = JpmApi::class.java.getResourceAsStream("/META-INF/plugin.xml")?.use { String(it.readAllBytes(), Charsets.UTF_8) }.orEmpty()
        Regex("<version>\\s*([^<\\s]+)\\s*</version>").find(xml)?.groupValues?.get(1) ?: "unknown"
    }

    private const val CALL_SECONDS = 120L

    /** Asks jpm, and ends it when it takes longer than [seconds] (null for no limit) or the caller is cancelled. */
    private fun <T> connect(dir: Path, seconds: Long? = CALL_SECONDS, block: (JpmClient) -> T): T = interruptible(seconds) { connected(dir, block) }

    /**
     * Runs [work] on a pooled thread and waits for it. When the caller's progress is cancelled, or after [seconds], the
     * thread is interrupted, on which the client ends its jpm.
     */
    internal fun <T> interruptible(seconds: Long?, work: () -> T): T {
        val future = ApplicationManager.getApplication().executeOnPooledThread(Callable { work() })
        val start = System.nanoTime()
        try {
            while (true) {
                ProgressManager.checkCanceled()
                try {
                    return future.get(50, TimeUnit.MILLISECONDS)
                } catch (e: TimeoutException) {
                    if (seconds != null && System.nanoTime() - start > TimeUnit.SECONDS.toNanos(seconds)) {
                        throw JpmSync.LoadException("jpm did not answer within $seconds seconds")
                    }
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw ProcessCanceledException(e)
                }
            }
        } finally {
            future.cancel(true)
        }
    }

    private fun <T> connected(dir: Path, block: (JpmClient) -> T): T {
        val exe = Jpm.executable() ?: throw JpmNotFoundException()
        val client = try {
            JpmClient.start(listOf(exe.toString(), "api"), dir, mapOf("JPM_COLOR" to "0"), "jpm-intellij", pluginVersion)
        } catch (e: JpmNotInstalled) {
            throw JpmNotFoundException()
        } catch (e: ProtocolMismatch) {
            throw JpmSync.LoadException(e.message ?: "jpm speaks another protocol version")
        } catch (e: JpmError) {
            throw JpmSync.LoadException("jpm api failed: " + e.message)
        }
        return client.use(block)
    }

    /**
     * The project at [dir], with its classpaths, as the plugin's model. When jpm answers only in part, the
     * [JpmSync.LoadException] has what it did tell: on top of [previous], the last load, when the project itself is
     * what jpm cannot load, so that updated dependencies reach the IDE all the same. jpm is asked not to compile the
     * workspace for it, which jpm knows since protocol 1.10. [progress] gets what jpm says it is doing.
     */
    fun load(dir: Path, previous: JpmProjectInfo? = null, progress: (String) -> Unit = {}): JpmProjectInfo = connect(dir, null) { client ->
        client.onLog { level, message -> if (level == "info") progress(message.trim()) }
        val path = dir.toAbsolutePath().toString()
        val failures = LinkedHashSet<String>()
        fun <R> ask(call: () -> R): R? = try {
            call()
        } catch (e: JpmError) {
            failures.add(describe(e))
            null
        }
        val project = ask { Results.project(client.call("project/load", mapOf("dir" to path, "sources" to true, "compile" to false))) }
        val classpaths = if (project != null || previous != null) ask { classpaths(client.call("project/classpaths", mapOf("dir" to path, "compile" to false))) } else null
        val info = when {
            project != null -> info(project, classpaths ?: emptyMap(), client.jpmVersion())
            previous != null && classpaths != null -> withClasspaths(previous, classpaths)
            else -> null
        }
        if (project != null) {
            val extensions = ask { client.extensions(dir) }
            info?.extensionList = extensions?.map(::extension) ?: previous?.extensionList.orEmpty()
        }
        if (failures.isNotEmpty()) throw JpmSync.LoadException(failures.joinToString("\n"), info)
        info!!
    }

    @Suppress("UNCHECKED_CAST")
    private fun classpaths(answer: Map<String, Any?>): Map<String, Classpaths> =
        (answer["modules"] as? Map<String, Map<String, Any?>>).orEmpty().mapValues { (_, m) -> Results.classpaths(m) }

    /** [last] with the packages of [classpaths]; a module that jpm does not tell about keeps what it had. */
    fun withClasspaths(last: JpmProjectInfo, classpaths: Map<String, Classpaths>): JpmProjectInfo = last.copy().apply {
        modules = last.modules.map { m ->
            val cp = classpaths[m.name] ?: return@map m
            val sources = m.ideDependencies.orEmpty().associate { (it.id to it.version) to it.sources }
            m.copy().apply {
                ideDependencies = ideDependencies(cp) { p -> sources[p.id() to p.version()] }
                graph = graph(cp)
            }
        }
    }

    /** jpm's version, its global extensions and, with protocol 1.6, the JDKs it finds ([JpmMachine]). */
    fun machine(): JpmMachine.Info = connect(Path.of(System.getProperty("user.home"))) { client ->
        val extensions = client.extensions(null).filter { it.source() == "global" }.map { it.id() ?: it.key().orEmpty() }.filter { it.isNotEmpty() }
        val jdks = if (client.supports("jvm/list")) JpmMachine.jdks(client.call("jvm/list", emptyMap())) else null
        JpmMachine.Info(client.jpmVersion(), extensions, jdks)
    }

    fun extension(e: dev.jpm.api.model.Extension) = JpmExtensionInfo(e.id() ?: e.key().orEmpty(), e.key(), e.source(), e.version(), e.description(),
        e.commands().orEmpty().map(::command), e.after().orEmpty(),
        e.checks().orEmpty().map { JpmExtensionCheck(it.id(), it.description()) },
        e.settings()?.let { JpmExtensionSettings(it.file(), it.schema(), it.schemaIsUrl()) })

    private fun command(c: dev.jpm.api.model.Extension.Command) = JpmExtensionCommand(c.name(), c.description(), c.aliases().orEmpty(),
        c.arguments().orEmpty().map { JpmCommandArgument(it.name(), it.argument(), it.description(), it.repeatable(), it.required()) },
        c.options().orEmpty().map { JpmCommandOption(it.name(), it.argument(), it.repeatable(), it.description(), it.shortName()) },
        c.requires().orEmpty(), c.parallel())

    /**
     * The versions of these Maven dependencies, oldest first, and the newest release of each, from jpm's
     * `dependencies/versions` (protocol 1.1). Empty when this jpm does not have it.
     */
    @Suppress("UNCHECKED_CAST")
    fun versions(dir: Path, keys: List<String>): Map<String, JpmVersions.Known> = connect(dir) { client ->
        if (!client.supports("dependencies/versions") || keys.isEmpty()) return@connect emptyMap()
        val r = try {
            client.call("dependencies/versions", mapOf("dir" to dir.toAbsolutePath().toString(), "keys" to keys))
        } catch (e: JpmError) {
            return@connect emptyMap()
        }
        val out = LinkedHashMap<String, JpmVersions.Known>()
        (r["versions"] as? Map<String, Any?>)?.forEach { (k, v) ->
            val m = v as? Map<String, Any?> ?: return@forEach
            out[k] = JpmVersions.Known((m["versions"] as? List<Any?>).orEmpty().map { it.toString() }, m["latest"]?.toString())
        }
        out
    }

    /**
     * Maven packages whose coordinates match [query], from jpm's `dependencies/search` (protocol 1.2): what jpm's
     * cache has, then what Maven Central's search finds. Empty when this jpm does not have it or cannot search.
     */
    @Suppress("UNCHECKED_CAST")
    fun search(dir: Path, query: String, limit: Int): List<JpmCoordinates.Hit> = connect(dir) { client ->
        if (!client.supports("dependencies/search")) return@connect emptyList()
        val r = try {
            client.call("dependencies/search", mapOf("query" to query, "limit" to limit))
        } catch (e: JpmError) {
            return@connect emptyList()
        }
        (r["results"] as? List<Any?>).orEmpty().mapNotNull { it as? Map<String, Any?> }
            .mapNotNull { m -> m["key"]?.toString()?.let { JpmCoordinates.Hit(it, m["latest"]?.toString()) } }
    }

    /** jpm's quick checks of the project at [dir] (no compiling, no tests): its problems. */
    fun check(dir: Path, checks: List<String>): List<dev.jpm.api.model.Problem> = connect(dir) { client ->
        try {
            client.check(dir, checks, false).problems()
        } catch (e: JpmError) {
            val p = e.problem() ?: throw JpmSync.LoadException(describe(e))
            listOf(p)
        }
    }

    /** The JSON Schema of project.jsonc that the installed jpm reads, as JSON text. */
    fun manifestSchema(dir: Path): String = connect(dir) { client -> dev.jpm.api.json.Jsonc.write(client.manifestSchema()) }

    private fun describe(e: JpmError): String {
        val p = e.problem() ?: return e.message ?: "jpm could not load the project"
        val at = p.file()?.let { f -> " (" + f + (p.line()?.let { ":$it" } ?: "") + ")" } ?: ""
        return p.message() + at + (p.hint()?.let { "\n  hint: $it" } ?: "")
    }

    fun info(p: Project, classpaths: Map<String, Classpaths>, jpmVersion: String?): JpmProjectInfo = JpmProjectInfo().apply {
        this.jpmVersion = jpmVersion
        projectDir = p.dir().toString()
        name = p.name()
        version = p.version()
        workspace = p.workspace()
        scripts = p.scripts().map { it.name() }
        modules = p.modules().map { module(it, classpaths[it.name()]) }
    }

    private fun module(m: Module, cp: Classpaths?): JpmModuleInfo = JpmModuleInfo().apply {
        name = m.name()
        group = m.group()
        version = m.version()
        dir = m.dir().toString()
        relativeDir = m.relativeDir()
        main = m.main()
        layout = m.layout()
        val f = m.folders()
        sourceDir = f.sources().firstOrNull()?.toString().orEmpty()
        resourceDir = f.resources().firstOrNull()?.toString().orEmpty()
        testDir = f.tests().firstOrNull()?.toString()
        testResourceDir = f.testResources().firstOrNull()?.toString()
        generatedSourceDir = f.generatedSources().firstOrNull()?.toString()
        excludeDirs = f.exclude().map { it.toString() }
        scripts = m.scripts().map { it.name() }
        java = m.jdk().spec()
        javaHome = m.jdk().home()?.toString()
        javaError = m.jdk().error()
        release = m.jdk().release()
        javacOptions = javacOptions(m.javacArgs().orEmpty(), m.modulePath()?.options().orEmpty())
        dependencies = m.dependencies().map { d ->
            JpmDependencyInfo().apply {
                key = d.key()
                kind = d.kind()
                scope = d.scope()
                spec = d.spec()
                resolved = d.resolved()
                module = d.module()
            }
        }
        ideDependencies = cp?.let { ideDependencies(m, it) } ?: ideDependencies(m.packages().orEmpty())
        graph = cp?.let { graph(it) }.orEmpty()
    }

    /** The javac options IntelliJ sets itself, from the module's dependencies, folders, language level and encoding. */
    private val IDE_OPTIONS = setOf("--module-path", "-p", "--class-path", "-classpath", "-cp", "--processor-path", "-processorpath",
        "--processor-module-path", "--upgrade-module-path", "--system", "-d", "-s", "-h", "--source-path", "-sourcepath",
        "--release", "-source", "--source", "-target", "--target", "-encoding")

    /**
     * The module's [javacArgs] followed by jpm's module path [modulePathOptions], without the options that name
     * paths or that IntelliJ sets itself ([IDE_OPTIONS]), and without repeats.
     */
    fun javacOptions(javacArgs: List<String>, modulePathOptions: List<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<Pair<String, String?>>()
        for (args in listOf(javacArgs, modulePathOptions)) {
            var i = 0
            while (i < args.size) {
                val arg = args[i]
                val name = arg.substringBefore('=')
                val takesValue = arg.startsWith("-") && '=' !in arg && i + 1 < args.size && !args[i + 1].startsWith("-")
                val value = if (takesValue) args[i + 1] else null
                i += if (takesValue) 2 else 1
                if (name in IDE_OPTIONS || !seen.add(arg to value)) continue
                out.add(arg)
                value?.let(out::add)
            }
        }
        return out
    }

    /** Every package on the module's classpaths with its version and the packages it depends on. */
    fun graph(cp: Classpaths): Map<String, JpmGraphNode> {
        val out = LinkedHashMap<String, JpmGraphNode>()
        for (p in cp.compile() + cp.runtime() + cp.testCompile() + cp.testRuntime() + cp.processor()) {
            if (p.id() !in out) out[p.id()] = JpmGraphNode(p.version(), p.dependencies().orEmpty())
        }
        return out
    }

    /**
     * Every package on the module's classpaths with the narrowest scope it is needed in: on both the compile and
     * the runtime classpath it is compile, on the compile one only provided, on the runtime one only runtime,
     * otherwise test.
     */
    fun ideDependencies(m: Module, cp: Classpaths): List<JpmIdeDependency> {
        val sources = m.packages().associate { it.id() to it.sources() }
        return ideDependencies(cp) { p -> sources[p.id()]?.toString() }
    }

    private fun ideDependencies(cp: Classpaths, sources: (Package) -> String?): List<JpmIdeDependency> {
        val compile = cp.compile().map { it.id() }.toSet()
        val runtime = cp.runtime().map { it.id() }.toSet()
        val seen = LinkedHashMap<String, Package>()
        for (p in cp.compile() + cp.runtime() + cp.testCompile() + cp.testRuntime()) seen.putIfAbsent(p.id(), p)
        return seen.values.mapNotNull { p ->
            val scope = when {
                p.id() in compile && p.id() in runtime -> "compile"
                p.id() in compile -> "provided"
                p.id() in runtime -> "runtime"
                else -> "test"
            }
            ideDependency(p, scope, p.sources()?.toString() ?: sources(p))
        }
    }

    /** The IDE's dependencies from a module's [packages] alone, for when jpm cannot tell its classpaths. */
    fun ideDependencies(packages: List<Package>): List<JpmIdeDependency> =
        packages.mapNotNull { p -> ideDependency(p, p.scope() ?: "compile", p.sources()?.toString()) }

    private fun ideDependency(p: Package, scope: String, sources: String?): JpmIdeDependency? = when {
        p.module() != null -> JpmIdeDependency().apply { id = p.id(); this.scope = scope; module = p.module() }
        p.jars().orEmpty().isEmpty() -> null
        else -> JpmIdeDependency().apply {
            id = p.id()
            this.scope = scope
            version = p.version()
            jars = p.jars().map { it.toString() }
            this.sources = sources
        }
    }
}
