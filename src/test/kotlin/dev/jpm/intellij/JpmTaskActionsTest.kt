package dev.jpm.intellij

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.keymap.KeymapManager
import com.intellij.openapi.keymap.KeymapUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.TestActionEvent
import java.nio.file.Path

class JpmTaskActionsTest : BasePlatformTestCase() {
    private fun workspace(base: Path) = JpmProjectInfo().apply {
        projectDir = base.toString()
        name = "p"
        workspace = true
        modules = listOf(JpmModuleInfo().apply { name = "app"; dir = base.resolve("apps/app").toString(); main = mapOf("main" to "a.App") })
    }

    fun testIdsNameTheCommandAndItsFolder() {
        val tasks = JpmTaskActions.tasks(Path.of("/p"), listOf(workspace(Path.of("/p"))))
        assertEquals(Path.of("/p"), tasks.getValue("Jpm.Task.build").dir)
        assertEquals(listOf("build", "--release"), tasks.getValue("Jpm.Task.build --release").args)
        assertEquals(Path.of("/p/apps/app"), tasks.getValue("Jpm.Task.build@apps/app").dir)
        assertEquals("jpm build --release", JpmTaskActions.text("Jpm.Task.build --release"))
        assertEquals("jpm start (apps/app)", JpmTaskActions.text("Jpm.Task.start@apps/app"))
    }

    fun testAShortcutSurvivesRegisteringTheActionAgain() {
        val id = "Jpm.Task.build"
        val shortcut = KeyboardShortcut.fromString("ctrl alt shift F11")
        val keymap = KeymapManager.getInstance().activeKeymap
        try {
            JpmTaskActions.register(listOf(id))
            JpmTaskActions.register(listOf(id))
            keymap.addShortcut(id, shortcut)
            JpmTaskActions.unregister()
            assertNull(ActionManager.getInstance().getAction(id))
            JpmTaskActions.register(listOf(id))
            assertEquals(listOf(shortcut), keymap.getShortcuts(id).toList())
            assertNotEmpty(listOf(KeymapUtil.getFirstKeyboardShortcutText(id)).filter { it.isNotEmpty() })
        } finally {
            keymap.removeShortcut(id, shortcut)
            JpmTaskActions.unregister()
        }
    }

    fun testAnActionIsOnlyThereInProjectsThatHaveTheTask() {
        val sync = JpmSync.get(project)
        try {
            sync.infos = listOf(workspace(Jpm.baseDir(project)!!))
            fun visible(id: String): Boolean {
                val action = JpmTaskAction(id)
                val event = TestActionEvent.createTestEvent(action) { if (com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT.`is`(it)) project else null }
                action.update(event)
                return event.presentation.isEnabledAndVisible
            }
            assertTrue(visible("Jpm.Task.check"))
            assertTrue(visible("Jpm.Task.start@apps/app"))
            assertFalse(visible("Jpm.Task.run gone"))
        } finally {
            sync.infos = null
        }
    }
}
