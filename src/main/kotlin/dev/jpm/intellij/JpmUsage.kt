package dev.jpm.intellij

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * How often each feature was used since the usage statistics were last sent (`feature_uses`). Only counts are
 * kept, never what a feature was used on. [sent] takes away what a successful submission carried, so uses
 * counted while it was on its way stay for the next one.
 */
object JpmUsage {
    private val builtIns = setOf("init", "add", "remove", "install", "update", "why", "info", "import", "license", "check",
        "build", "start", "dev", "test", "run", "clean", "audit", "sbom", "patch", "jvm", "cache", "doctor", "upgrade")

    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile
    private var pending: Map<String, Int> = emptyMap()

    fun count(feature: String) {
        if (!JpmSettings.get().sendsAdditionalStatistics()) return
        counts.computeIfAbsent(feature) { AtomicInteger() }.incrementAndGet()
    }

    /** A jpm command run from the IDE: `run_build`, `run_test`, ...; an extension's command is `run_extension`. */
    fun countRun(args: List<String>) {
        val word = args.firstOrNull { !it.startsWith("-") } ?: return
        count(if (word in builtIns) "run_$word" else "run_extension")
    }

    /** The counts to send, or null when nothing was used; remembered until [sent]. */
    fun snapshot(): Map<String, Int>? {
        val now = counts.mapValues { it.value.get() }.filterValues { it > 0 }
        pending = now
        return now.takeIf { it.isNotEmpty() }
    }

    fun sent() {
        for ((feature, n) in pending) counts[feature]?.addAndGet(-n)
        pending = emptyMap()
    }

    fun clear() {
        counts.clear()
        pending = emptyMap()
    }
}
