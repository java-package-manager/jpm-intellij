package dev.jpm.intellij

import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.util.ProgressIndicatorBase
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class JpmCoordinatesTest : BasePlatformTestCase() {
    private val asked = ArrayList<String>()

    override fun setUp() {
        super.setUp()
        JpmCoordinates.clear()
        JpmCoordinates.search = { _, q ->
            asked.add(q)
            listOf(JpmCoordinates.Hit("org.example:money", "2.0.0"), JpmCoordinates.Hit("org.example:money-extra", null), JpmCoordinates.Hit("org.other:x", null))
        }
    }

    override fun tearDown() {
        try {
            JpmCoordinates.search = { _, _ -> emptyList() }
            JpmCoordinates.clear()
        } finally {
            super.tearDown()
        }
    }

    fun testADependencyKeyCompletesWithMatchingCoordinates() {
        myFixture.configureByText(Jpm.MANIFEST, "{ \"runtime\": { \"org.example:mo<caret>\": \"1.0\" } }")
        myFixture.completeBasic()
        assertEquals(listOf("org.example:money", "org.example:money-extra"), myFixture.lookupElementStrings.orEmpty().filter { it.contains(':') })
        assertEquals(listOf("org.example:mo"), asked)
    }

    fun testEachQueryIsAskedOnce() {
        myFixture.configureByText(Jpm.MANIFEST, "{ \"dev\": { \"org.example:mo<caret>\": \"1.0\" } }")
        myFixture.completeBasic()
        myFixture.completeBasic()
        assertEquals(listOf("org.example:mo"), asked)
    }

    fun testOtherKeysAndWorkspaceModulesAreNotCompleted() {
        myFixture.configureByText(Jpm.MANIFEST, "{ \"scripts\": { \"org.example:mo<caret>\": \"x\" } }")
        myFixture.completeBasic()
        myFixture.configureByText(Jpm.MANIFEST, "{ \"runtime\": { \"workspace:co<caret>\": \"*\" } }")
        myFixture.completeBasic()
        assertEquals(emptyList<String>(), asked)
    }

    fun testASlowSearchDoesNotHoldUpACancelledCaller() {
        val release = CountDownLatch(1)
        JpmCoordinates.search = answering(listOf("org.example:slow")) { release.await(10, TimeUnit.SECONDS) }
        try {
            findCancelled("org.example:sl")
            fail("a cancelled caller should not wait for the search")
        } catch (e: ProcessCanceledException) {
            release.countDown()
        }
        assertEquals(listOf("org.example:slow"), JpmCoordinates.find(Path.of("."), "org.example:sl").map { it.key })
        assertEquals(listOf("org.example:sl"), asked)
    }

    fun testAFailedSearchIsAskedAgain() {
        var offline = true
        JpmCoordinates.search = answering(listOf("org.example:x")) { if (offline) throw IllegalStateException("offline") }
        assertEquals(emptyList<JpmCoordinates.Hit>(), JpmCoordinates.find(Path.of("."), "org.ex"))
        offline = false
        assertEquals(listOf("org.example:x"), JpmCoordinates.find(Path.of("."), "org.ex").map { it.key })
        assertEquals(listOf("org.ex", "org.ex"), asked)
    }

    private fun answering(keys: List<String>, before: () -> Unit): (Path, String) -> List<JpmCoordinates.Hit> = { _, q ->
        asked.add(q)
        before()
        keys.map { JpmCoordinates.Hit(it, null) }
    }

    private fun findCancelled(query: String) {
        val indicator = ProgressIndicatorBase().apply { cancel() }
        ProgressManager.getInstance().runProcess({ JpmCoordinates.find(Path.of("."), query) }, indicator)
    }
}
