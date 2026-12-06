package dev.jpm.intellij

import dev.jpm.api.model.Extension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JpmCommandsTest {
    private val module = JpmCommandOption("--module", "module", true, "the module to publish", "-m")
    private val dryRun = JpmCommandOption("--dry-run", null, false, "only show what would happen", "-n")
    private val token = JpmCommandOption("--token", "token", false, null, "-t")

    private val extensions = listOf(
        JpmExtensionInfo("java-package-manager/maven-publish", null, "project", "0.3.0", null, listOf(
            JpmExtensionCommand("maven-publish", "to Maven", aliases = listOf("publish"),
                arguments = listOf(JpmCommandArgument("repository", "name", null, false, false)), options = listOf(module, dryRun)))),
        JpmExtensionInfo("java-package-manager/mc-publish", null, "global", "0.4.0", null, listOf(
            JpmExtensionCommand("mc-publish", "to Modrinth", aliases = listOf("publish"),
                options = listOf(JpmCommandOption("--module", "module", true, "another description", "-m"), token,
                    JpmCommandOption("--dry-run", null, false, null))))),
        JpmExtensionInfo("java-package-manager/jpm-format", null, "project", "0.2.0", null, listOf(
            JpmExtensionCommand("format", null, arguments = listOf(JpmCommandArgument("files", "file", null, true, false))),
            JpmExtensionCommand("format check", null),
            JpmExtensionCommand("format test", null))),
        JpmExtensionInfo("someone/tool", null, "project", "1.0.0", null, listOf(
            JpmExtensionCommand("tool", null, arguments = listOf(JpmCommandArgument("target", "module", null, false, true))))),
        JpmExtensionInfo("someone/deploy", null, "project", "1.0.0", null, listOf(
            JpmExtensionCommand("deploy", null, arguments = listOf(JpmCommandArgument("target", "module", null, false, true)),
                options = listOf(JpmCommandOption("--profile", "name", false, null, "-p")))))
    )

    private val runnables = JpmCommands.runnables(extensions)
    private val modules = listOf("core", "plugin")

    private fun complete(line: String): List<String> {
        val words = line.split(" ")
        return JpmCommands.complete(runnables, listOf("build", "test"), modules, words.dropLast(1), words.last())
    }

    @Test
    fun theProtocolsRecordsBecomeTheModel() {
        val e = JpmApi.extension(Extension("java-package-manager/mc-publish", "github:java-package-manager/mc-publish", "0.4.0",
            "project", "Publish to Modrinth", listOf(Extension.Command("mc-publish", "to Modrinth", listOf("publish"),
                listOf(Extension.Argument("store", "name", "the store", true, false)),
                listOf(Extension.Option("--module", "module", true, "the module", "-m"), Extension.Option("--dry-run", null, false, null)),
                listOf("build --bundle"), true)), listOf("test"), listOf(Extension.Check("config", "mc-publish.jsonc is valid"))))
        assertEquals("java-package-manager/mc-publish", e.id)
        assertEquals("mc-publish", e.shortName)
        assertEquals("github:java-package-manager/mc-publish", e.key)
        assertEquals(listOf("test"), e.after)
        assertEquals(listOf("config"), e.checks.map { it.id })
        val c = e.commands.single()
        assertEquals(listOf("publish"), c.aliases)
        assertEquals(listOf("build --bundle"), c.requires)
        assertTrue(c.parallel)
        assertEquals("name", c.arguments.single().argument)
        assertTrue(c.arguments.single().repeatable)
        assertEquals(listOf("module", null), c.options.map { it.argument })
        assertEquals(listOf("-m", null), c.options.map { it.shortName })
        assertEquals(listOf("-m, --module", "--dry-run"), c.options.map { it.label })
        val old = JpmApi.extension(Extension(null, "github:someone/tool", "1.0.0", "global", null, null, null, null))
        assertEquals("github:someone/tool", old.id)
        assertEquals(emptyList<JpmExtensionCommand>(), old.commands)
    }

    @Test
    fun aliasesRunEveryCommandOnThemWithTheirOptionsAndNoArguments() {
        assertEquals(listOf("maven-publish", "mc-publish", "format", "format check", "format test", "tool", "deploy", "publish"),
            runnables.map { it.name })
        val publish = runnables.single { it.name == "publish" }
        assertTrue(publish.alias)
        assertEquals(listOf("maven-publish", "mc-publish"), publish.commands)
        assertEquals(emptyList<JpmCommandArgument>(), publish.arguments)
        assertEquals(listOf("--module", "--dry-run", "--token", "--fail-fast", "--parallel"), publish.options.map { it.name })
        assertEquals("the module to publish", publish.options.first().description)
        assertFalse(runnables.single { it.name == "maven-publish" }.alias)
    }

    @Test
    fun anAliasHasAShortFormOnlyWhenEveryCommandDeclaringTheOptionAgreesOnIt() {
        val publish = runnables.single { it.name == "publish" }
        assertEquals(listOf("-m", null, "-t", null, null), publish.options.map { it.shortName })
        val clash = JpmCommands.runnables(listOf(
            JpmExtensionInfo("a/changeset", null, "project", "1.0.0", null, listOf(JpmExtensionCommand("changeset", null,
                aliases = listOf("release"), options = listOf(JpmCommandOption("--message", "summary", false, null, "-m"))))),
            JpmExtensionInfo("b/publish", null, "project", "1.0.0", null, listOf(JpmExtensionCommand("b", null,
                aliases = listOf("release"), options = listOf(module))))))
        assertEquals(listOf(null, null, null, null), clash.single { it.name == "release" }.options.map { it.shortName })
    }

    @Test
    fun completionShowsBothFormsOfAnOption() {
        val options = JpmCommands.optionsByWord(runnables, listOf("publish"))
        assertEquals("-m, --module", options.getValue("-m").label)
        assertEquals("-m, --module", options.getValue("--module").label)
        assertEquals("--dry-run", options.getValue("--dry-run").label)
        assertEquals("only show what would happen", JpmCommands.optionsByWord(runnables, listOf("maven-publish")).getValue("-n").description)
    }

    @Test
    fun completesCommandsAndAliases() {
        assertEquals(listOf("maven-publish", "mc-publish"), complete("m").sorted())
        assertEquals(listOf("publish"), complete("pu"))
        assertTrue(complete("").containsAll(listOf("build", "test", "format", "publish", "tool")))
        assertEquals(listOf("check", "test"), complete("format ").filter { !it.startsWith("-") })
    }

    @Test
    fun completesOptionsAndModuleValues() {
        assertEquals(listOf("--module", "--dry-run", "--token", "--fail-fast", "--parallel"), complete("publish --"))
        assertEquals(listOf("core", "plugin"), complete("publish --module "))
        assertEquals(listOf("plugin"), complete("mc-publish --module p"))
        assertEquals(listOf("--module=core"), complete("maven-publish --module=c"))
        assertEquals(emptyList<String>(), complete("mc-publish --token "))
        assertEquals(listOf("--module"), complete("maven-publish --dry-run --"))
    }

    @Test
    fun completesShortFormsAfterASingleDash() {
        assertEquals(listOf("-m", "--module", "-n", "--dry-run"), complete("maven-publish -"))
        assertEquals(listOf("--module", "--dry-run"), complete("maven-publish --"))
        assertEquals(listOf("-n"), complete("maven-publish -n"))
        assertEquals(listOf("-m", "--module", "--dry-run", "-t", "--token", "--fail-fast", "--parallel"), complete("publish -"))
        assertFalse(complete("maven-publish ").contains("-m"))
    }

    @Test
    fun completesTheValueOfAShortOptionLikeItsLongForm() {
        assertEquals(listOf("core", "plugin"), complete("maven-publish -m "))
        assertEquals(listOf("plugin"), complete("mc-publish -m p"))
        assertEquals(listOf("-m=core"), complete("maven-publish -m=c"))
        assertEquals(listOf("core", "plugin"), complete("deploy -p staging "))
        assertEquals(listOf("core", "plugin"), complete("deploy --profile=staging "))
    }

    @Test
    fun doesNotOfferAnOptionAgainByEitherForm() {
        assertEquals(listOf("-m", "--module"), complete("maven-publish -n -"))
        assertEquals(listOf("-m", "--module"), complete("maven-publish --dry-run -"))
        assertEquals(listOf("-m", "--module", "-n", "--dry-run"), complete("maven-publish -m core -"))
        assertEquals(listOf("-m", "--module", "--dry-run"), complete("mc-publish -t=x -"))
        assertEquals(listOf("--module", "--dry-run"), complete("mc-publish --token x --"))
    }

    @Test
    fun completesArgumentsByTheirKind() {
        assertEquals(listOf("core", "plugin"), complete("tool "))
        assertEquals(listOf("core"), complete("tool c"))
        assertEquals(emptyList<String>(), complete("tool core "))
        assertEquals(emptyList<String>(), complete("format src/A.java "))
    }
}
