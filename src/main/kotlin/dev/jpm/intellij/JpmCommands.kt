package dev.jpm.intellij

/**
 * A name that runs extensions: a command of one extension (`jpm mc-publish`), or an alias that runs every command
 * on it (`jpm publish`). An alias takes no arguments, and the options of all its commands, each with the short form
 * that every command declaring it agrees on.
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
            val options = aliasOptions(commands)
            val names = commands.map { it.name }.distinct()
            out[a] = JpmRunnable(a, "runs " + names.joinToString(", "), emptyList(), options, names, true)
        }
        return out.values.toList()
    }

    /**
     * The options of an alias that runs [commands]: each long option once, with a short form when every command
     * declaring the option gives it the same one and no other option of the alias has it, then [ALIAS_OPTIONS].
     */
    private fun aliasOptions(commands: List<JpmExtensionCommand>): List<JpmCommandOption> {
        val declared = commands.flatMap { it.options }
        val shorts = declared.groupBy { it.name }.mapValues { (_, os) -> os.map { it.shortName }.distinct().singleOrNull() }
        val taken = shorts.values.filterNotNull().groupingBy { it }.eachCount()
        val options = declared.distinctBy { it.name }.map { o ->
            val short = shorts[o.name]?.takeIf { taken[it] == 1 }
            JpmCommandOption(o.name, o.argument, o.repeatable, o.description, short)
        }
        return (options + ALIAS_OPTIONS).distinctBy { it.name }
    }

    /**
     * The words that can follow [words] in a `jpm` call, starting with [prefix]: command names (of [runnables] and
     * [builtins]) first, so a word that names a subcommand is the subcommand, then a command's options, and the
     * values of an option or argument whose kind is `module` (the names in [modules]). Options are offered for
     * `--name=` and `-m=` too, and their short forms when [prefix] starts with a single `-`; an option that is not
     * repeatable is not offered again once it was given by either form.
     */
    fun complete(runnables: List<JpmRunnable>, builtins: List<String>, modules: List<String>, words: List<String>,
                 prefix: String): List<String> {
        val out = LinkedHashSet<String>()
        val names = runnables.map { it.words } + builtins.map { listOf(it) }
        for (n in names) {
            if (n.size > words.size && n.subList(0, words.size) == words) out.add(n[words.size])
        }
        val r = runnable(runnables, words)
        if (r != null) {
            val rest = words.drop(r.words.size)
            val pending = rest.lastOrNull()?.let { last -> r.options.find { it.named(last) && it.argument != null } }
            val eq = prefix.indexOf('=')
            when {
                pending != null -> out.addAll(values(pending, modules))
                prefix.startsWith("-") && eq > 0 -> {
                    val o = r.options.find { it.named(prefix.substring(0, eq)) && it.argument != null }
                    if (o != null) values(o, modules).forEach { out.add(prefix.substring(0, eq + 1) + it) }
                }
                prefix.isEmpty() || prefix.startsWith("-") -> {
                    val used = rest.map { it.substringBefore('=') }.toSet()
                    val short = prefix.startsWith("-") && !prefix.startsWith("--")
                    for (o in r.options) {
                        if (!o.repeatable && (o.name in used || o.shortName in used)) continue
                        if (short) o.shortName?.let { out.add(it) }
                        out.add(o.name)
                    }
                    if (prefix.isEmpty()) argument(r, rest)?.let { out.addAll(values(it.argument, modules)) }
                }
                else -> argument(r, rest)?.let { out.addAll(values(it.argument, modules)) }
            }
        }
        return out.filter { it.startsWith(prefix) }
    }

    /**
     * The options of the runnable that [words] call, by each of their forms (`-m` and `--module`), so completion can
     * show `-m, --module` and the description; the options of every runnable when [words] call none.
     */
    fun optionsByWord(runnables: List<JpmRunnable>, words: List<String>): Map<String, JpmCommandOption> {
        val r = runnable(runnables, words)
        val out = LinkedHashMap<String, JpmCommandOption>()
        for (o in r?.options ?: runnables.flatMap { it.options }) {
            out.putIfAbsent(o.name, o)
            o.shortName?.let { out.putIfAbsent(it, o) }
        }
        return out
    }

    private fun runnable(runnables: List<JpmRunnable>, words: List<String>): JpmRunnable? =
        runnables.filter { it.words.size <= words.size && words.subList(0, it.words.size) == it.words }.maxByOrNull { it.words.size }

    /** The argument of [r] that the next word fills, after the words [rest]; a repeatable last one fills the rest. */
    private fun argument(r: JpmRunnable, rest: List<String>): JpmCommandArgument? {
        var count = 0
        var i = 0
        while (i < rest.size) {
            val w = rest[i]
            if (w.startsWith("-")) {
                if (!w.contains('=') && r.options.any { it.named(w) && it.argument != null }) i++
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
