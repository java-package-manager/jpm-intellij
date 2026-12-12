package dev.jpm.intellij

import com.intellij.openapi.diagnostic.logger
import java.nio.file.Path

/**
 * What jpm says about this machine, for the usage statistics and error reports: its version (`jpm --version`)
 * and the JDKs it finds (`jpm jvm list`), each with whether it has the vendor's debug symbols
 * (`jpm jvm install --debug-symbols`). jpm's protocol has neither, so these read the commands' output.
 */
object JpmMachine {
    class Jdk(val name: String, val debugSymbols: Boolean)

    private val log = logger<JpmMachine>()
    private val branches = listOf("├── ", "└── ")

    var run: (List<String>) -> String? = ::output

    fun version(): String? = run(listOf("--version"))?.let(::parseVersion)

    fun jdks(): List<Jdk>? = run(listOf("jvm", "list"))?.let(::parseJdks)

    fun parseVersion(output: String): String? =
        output.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("jpm ") }?.removePrefix("jpm ")?.trim()?.takeIf { it.isNotEmpty() }

    fun parseJdks(output: String): List<Jdk> = output.lines().mapNotNull { line ->
        val branch = branches.firstOrNull { line.startsWith(it) } ?: return@mapNotNull null
        val words = line.removePrefix(branch).removePrefix("*").trim().split(Regex("\\s+"))
        val name = words.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        Jdk(name, "debug-symbols" in words.drop(1))
    }

    private fun output(args: List<String>): String? {
        if (Jpm.executable() == null) return null
        return try {
            val out = Jpm.run(Path.of(System.getProperty("user.home")), args + "--color=never", null)
            if (out.exitCode == 0) out.stdout else null.also { log.info("jpm ${args.joinToString(" ")} exited with ${out.exitCode}") }
        } catch (e: Exception) {
            log.info("jpm ${args.joinToString(" ")} failed", e)
            null
        }
    }
}
