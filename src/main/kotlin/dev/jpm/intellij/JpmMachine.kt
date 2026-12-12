package dev.jpm.intellij

import com.intellij.openapi.diagnostic.logger

/**
 * What jpm says about this machine, for the usage statistics and error reports, over jpm's protocol: its version,
 * the extensions installed globally (`extensions/list`), and the JDKs it finds with whether they have the
 * vendor's debug symbols (`jvm/list`, protocol 1.6). A jpm without `jvm/list` gives no JDKs.
 */
object JpmMachine {
    class Jdk(val name: String, val debugSymbols: Boolean)

    class Info(val version: String?, val extensions: List<String>, val jdks: List<Jdk>?)

    private val log = logger<JpmMachine>()
    private const val FRESH_MS = 60_000L

    var read: () -> Info = { JpmApi.machine() }

    @Volatile
    private var cached: Pair<Long, Info?>? = null

    /** What jpm said in the last minute, so the statistics ask jpm once per submission; null without jpm. */
    fun info(): Info? {
        cached?.let { (at, info) -> if (System.currentTimeMillis() - at < FRESH_MS) return info }
        val info = try {
            read()
        } catch (e: Exception) {
            log.info("Could not ask jpm about this machine: ${e.message}")
            null
        }
        cached = System.currentTimeMillis() to info
        return info
    }

    fun forget() {
        cached = null
    }

    @Suppress("UNCHECKED_CAST")
    fun jdks(result: Map<String, Any?>): List<Jdk> = (result["jdks"] as? List<Any?>).orEmpty().mapNotNull { entry ->
        val jdk = entry as? Map<String, Any?> ?: return@mapNotNull null
        val name = jdk["name"] as? String ?: return@mapNotNull null
        Jdk(name, jdk["debugSymbols"] == true)
    }
}
