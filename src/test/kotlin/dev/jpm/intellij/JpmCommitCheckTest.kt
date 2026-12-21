package dev.jpm.intellij

import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.vcs.AbstractVcs
import com.intellij.openapi.vcs.LocalFilePath
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.changes.CommitContext
import com.intellij.openapi.vcs.changes.CommitExecutor
import com.intellij.openapi.vcs.changes.SimpleContentRevision
import com.intellij.openapi.vcs.checkin.CommitInfo
import com.intellij.openapi.vcs.checkin.CommitProblemWithDetails
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path

class JpmCommitCheckTest : BasePlatformTestCase() {
    private lateinit var dir: Path
    private var before: String? = null

    override fun setUp() {
        super.setUp()
        dir = Files.createTempDirectory("jpm-commit-check")
        before = JpmSettings.get().state.jpmPath
    }

    override fun tearDown() {
        try {
            JpmSettings.get().state.jpmPath = before
            JpmCommitCheck.setEnabled(project, false)
            dir.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    override fun runInDispatchThread(): Boolean = false

    private fun commit(vararg files: Path) = object : CommitInfo {
        override val commitContext = CommitContext()
        override val isVcsCommit = true
        override val executor: CommitExecutor? = null
        override val commitActionText = "Commit"
        override val commitMessage = "m"
        override val affectedVcses = emptyList<AbstractVcs>()
        override val committedChanges = files.map { Change(null, SimpleContentRevision("", LocalFilePath(it, false), "1")) }
    }

    fun testACommitIsStoppedOnlyForTheProjectsItChanges() {
        if (SystemInfo.isWindows) return
        jpm("echo 'error: jpm check found problems' >&2; exit 1")
        val sync = JpmSync.get(project)
        try {
            sync.infos = listOf(JpmProjectInfo().apply { projectDir = dir.toString() })
            val check = JpmCommitCheck(project)
            val problem = runBlocking(Dispatchers.Default) { check.runCheck(commit(dir.resolve("src/A.java"))) }
            assertEquals("jpm check found problems", problem?.text)
            assertInstanceOf(problem, CommitProblemWithDetails::class.java)
            assertNull(runBlocking(Dispatchers.Default) { check.runCheck(commit(Path.of("/elsewhere/B.java"))) })
        } finally {
            sync.infos = null
        }
    }

    private fun jpm(script: String) {
        val exe = Files.writeString(dir.resolve("jpm"), "#!/bin/sh\n$script\n")
        exe.toFile().setExecutable(true)
        JpmSettings.get().state.jpmPath = exe.toString()
    }

    fun testItIsOffUntilTurnedOn() {
        assertFalse(JpmCommitCheck(project).isEnabled())
        JpmCommitCheck.setEnabled(project, true)
        assertTrue(JpmCommitCheck(project).isEnabled())
    }

    fun testOnlyTheProjectsWithChangesAreChecked() {
        val projects = listOf("/p", "/p/examples/a", "/q").map(Path::of)
        val files = listOf("/p/src/A.java", "/p/src/B.java", "/p/examples/a/src/C.java", "/elsewhere/D.java").map(Path::of)
        assertEquals(listOf("/p", "/p/examples/a").map(Path::of), JpmCommitCheck.dirs(files, projects))
    }

    fun testAFailedCheckIsReportedWithItsLastLine() {
        if (SystemInfo.isWindows) return
        jpm("test \"\$1\" = check || exit 0; echo 'App.java:1: error: oops' >&2; echo 'error: jpm check found problems (1 error)' >&2; exit 1")
        val result = runBlocking(Dispatchers.Default) { JpmCommitCheck.check(dir) }!!
        assertEquals("jpm check found problems (1 error)", result.summary)
        assertTrue(result.output, result.output.contains("App.java:1: error: oops"))
    }

    fun testAPassedCheckLetsTheCommitThrough() {
        if (SystemInfo.isWindows) return
        jpm("exit 0")
        assertNull(runBlocking(Dispatchers.Default) { JpmCommitCheck.check(dir) })
    }

    fun testCancellingTheCommitStopsJpm() {
        if (SystemInfo.isWindows) return
        jpm("echo \$\$ > '$dir/pid'; exec sleep 60")
        runBlocking(Dispatchers.Default) {
            val job = launch { JpmCommitCheck.check(dir) }
            withTimeout(20_000) {
                while (!Files.exists(dir.resolve("pid")) || Files.readString(dir.resolve("pid")).isBlank()) delay(20)
                job.cancel()
                val pid = Files.readString(dir.resolve("pid")).trim().toLong()
                while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false)) delay(20)
            }
        }
    }
}
