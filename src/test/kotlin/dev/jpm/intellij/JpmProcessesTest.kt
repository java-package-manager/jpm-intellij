package dev.jpm.intellij

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.SystemInfo
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The jpm processes the plugin starts end with what they were started for. */
class JpmProcessesTest : BasePlatformTestCase() {
    /** A script that starts another process, as a jpm does that hands over to the one a project pins, and hangs. */
    private fun hanging(test: (CapturingProcessHandler, () -> ProcessHandle) -> Unit) {
        if (SystemInfo.isWindows) return
        val pid = Files.createTempFile("jpm-child", ".pid")
        try {
            val handler = CapturingProcessHandler(GeneralCommandLine("/bin/sh", "-c", "sleep 120 & echo $! > '$pid'; wait"))
            test(handler) { child(pid) }
        } finally {
            Files.deleteIfExists(pid)
        }
    }

    private fun child(pid: Path): ProcessHandle {
        repeat(200) {
            val text = Files.readString(pid).trim()
            if (text.isNotEmpty()) return ProcessHandle.of(text.toLong()).orElseThrow()
            Thread.sleep(50)
        }
        throw AssertionError("the script did not start its child")
    }

    fun testAFormatterThatHangsIsEndedWithWhatItStarted() = hanging { handler, child ->
        val started = child()
        assertTrue(JpmFormatOnSave.run(handler, "x".repeat(1_000_000), 500).isTimeout)
        started.onExit().get(10, TimeUnit.SECONDS)
        handler.process.onExit().get(10, TimeUnit.SECONDS)
    }

    fun testACancelledSaveEndsItsFormatter() = hanging { handler, child ->
        val started = child()
        val save = Thread { runCatching { JpmFormatOnSave.run(handler, "class A {}", 60_000) } }
        save.start()
        Thread.sleep(300)
        save.interrupt()
        started.onExit().get(10, TimeUnit.SECONDS)
        handler.process.onExit().get(10, TimeUnit.SECONDS)
    }

    fun testCancellingInterruptsTheConnection() {
        val indicator = EmptyProgressIndicator()
        val running = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val caller = Thread {
            running.await()
            indicator.cancel()
        }
        caller.start()
        try {
            ProgressManager.getInstance().runProcess({
                JpmApi.interruptible(null) { hang(running, interrupted) }
            }, indicator)
            fail("not cancelled")
        } catch (_: ProcessCanceledException) {
        }
        assertTrue(interrupted.await(10, TimeUnit.SECONDS))
    }

    fun testAConnectionThatHangsIsInterrupted() {
        val interrupted = CountDownLatch(1)
        try {
            JpmApi.interruptible(1) { hang(CountDownLatch(1), interrupted) }
            fail("no timeout")
        } catch (e: JpmSync.LoadException) {
            assertEquals("jpm did not answer within 1 seconds", e.message)
        }
        assertTrue(interrupted.await(10, TimeUnit.SECONDS))
    }

    private fun hang(running: CountDownLatch, interrupted: CountDownLatch) {
        running.countDown()
        try {
            Thread.sleep(60_000)
        } catch (e: InterruptedException) {
            interrupted.countDown()
            throw e
        }
    }
}
