package dev.jpm.intellij

/**
 * A name that runs extensions: a command of one extension (`jpm mc-publish`), or an alias that runs every command
 * on it (`jpm publish`). An alias takes no arguments, and the options of all its commands.
 */
data class JpmRunnable(val name: String, val description: String?, val arguments: List<JpmCommandArgument>,
                       val options: List<JpmCommandOption>, val commands: List<String>, val alias: Boolean) {
    val words: List<String> get() = name.split(" ").filter { it.isNotEmpty() }
}

/** What the installed extensions let `jpm` run, as their manifests describe it, and completion of such calls. */
object JpmCommands {
    /** The options jpm itself takes on an alias call. */
    val ALIAS_OPTIONS = listOf(
        JpmCommandOption("--fail-fast", null, false, "stop at the first action that fails"),
        JpmCommandOption("--parallel", null, false, "run the actions at the same time when all of them may"),
    )

    /**
     * The commands of [extensions], then their aliases in the order jpm runs them: the order of [extensions]
     * (jpm's extensions/list: the project's, then the global ones). An alias that is also a command is left out.
     */
    fun runnables(extensions: List<JpmExtensionInfo>): List<JpmRunnable> {
        val out = LinkedHashMap<String, JpmRunnable>()
        for (e in extensions) for (c in e.commands) {
            out.putIfAbsent(c.name, JpmRunnable(c.name, c.description, c.arguments, c.options, listOf(c.name), false))
        }
        val aliases = LinkedHashMap<String, MutableList<JpmExtensionCommand>>()
        for (e in extensions) for (c in e.commands) for (a in c.aliases) {
            if (a !in out) aliases.getOrPut(a) { ArrayList() }.add(c)
        }
        for ((a, commands) in aliases) {
            val options = (commands.flatMap { it.options } + ALIAS_OPTIONS).distinctBy { it.name }
            val names = commands.map { it.name }.distinct()
            out[a] = JpmRunnable(a, "runs " + names.joinToString(", "), emptyList(), options, names, true)
        }
        return out.values.toList()
    }

    /**
     * The words that can follow [words] in a `jpm` call, starting with [prefix]: command names (of [runnables] and
     * [builtins]) first, so a word that names a subcommand is the subcommand, then a command's options, and the
     * values of an option or argument whose kind is `module` (the names in [modules]). Options are offered for
     * `--name=` too.
     */
    fun complete(runnables: List<JpmRunnable>, builtins: List<String>, modules: List<String>, words: List<String>,
                 prefix: String): List<String> {
        val out = LinkedHashSet<String>()
        val names = runnables.map { it.words } + builtins.map { listOf(it) }
        for (n in names) {
            if (n.size > words.size && n.subList(0, words.size) == words) out.add(n[words.size])
        }
        val r = runnables.filter { it.words.size <= words.size && words.subList(0, it.words.size) == it.words }
            .maxByOrNull { it.words.size }
        if (r != null) {
            val rest = words.drop(r.words.size)
            val pending = rest.lastOrNull()?.let { last -> r.options.find { it.name == last && it.argument != null } }
            val eq = prefix.indexOf('=')
            when {
                pending != null -> out.addAll(values(pending, modules))
                prefix.startsWith("--") && eq > 0 -> {
                    val o = r.options.find { it.name == prefix.substring(0, eq) && it.argument != null }
                    if (o != null) values(o, modules).forEach { out.add(prefix.substring(0, eq + 1) + it) }
                }
                prefix.isEmpty() || prefix.startsWith("-") -> {
                    val used = rest.map { it.substringBefore('=') }.toSet()
                    r.options.filter { it.repeatable || it.name !in used }.forEach { out.add(it.name) }
                    if (prefix.isEmpty()) argument(r, rest)?.let { out.addAll(values(it.argument, modules)) }
                }
                else -> argument(r, rest)?.let { out.addAll(values(it.argument, modules)) }
            }
        }
        return out.filter { it.startsWith(prefix) }
    }

    /** The argument of [r] that the next word fills, after the words [rest]; a repeatable last one fills the rest. */
    private fun argument(r: JpmRunnable, rest: List<String>): JpmCommandArgument? {
        var count = 0
        var i = 0
        while (i < rest.size) {
            val w = rest[i]
            if (w.startsWith("-")) {
                if (!w.contains('=') && r.options.any { it.name == w && it.argument != null }) i++
            } else {
                count++
            }
            i++
        }
        return r.arguments.getOrNull(count) ?: r.arguments.lastOrNull()?.takeIf { it.repeatable }
    }

    private fun values(o: JpmCommandOption, modules: List<String>): List<String> = values(o.argument, modules)

    private fun values(kind: String?, modules: List<String>): List<String> = if (kind == "module") modules else emptyList()
}
