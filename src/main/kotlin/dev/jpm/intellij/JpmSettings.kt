package dev.jpm.intellij

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.selected
import com.intellij.ui.layout.and
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.panel

class JpmSettingsState : BaseState() {
    /** Path of the jpm executable; empty finds it in ~/.jpm/bin or on PATH. */
    var jpmPath by string("")

    /** Reload the project when project.jsonc or project.lock change. */
    var autoReload by property(true)

    /** Keep a run configuration for every main entry and script. */
    var runConfigurations by property(true)

    /** Run `jpm format` on files when they are saved, in projects that declare jpm-format. */
    var formatOnSave by property(true)

    /** Run jpm-format's language server (`jpm format lsp`) in projects that declare jpm-format. */
    var languageServer by property(true)

    /** Install jpm upgrades and global extension updates found when the IDE starts, instead of offering them. */
    var autoUpdate by property(false)

    /** Take jpm's prereleases too (`jpm upgrade --canary`). */
    var canary by property(false)

    /** Share data with the plugin's FastStats project at all; off, none of the three below is sent. */
    var telemetry by property(true)

    /** Usage statistics: the plugin, IDE, OS and Java versions ([JpmAnalytics]). */
    var usageStatistics by property(true)

    /** Additional statistics with the usage statistics: jpm, its JDKs and extensions, changed settings, feature uses. */
    var additionalStatistics by property(true)

    /** Error reports from the IDE's error dialog; off, its button only opens a prefilled GitHub issue. */
    var errorReports by property(true)
}

@State(name = "JpmSettings", storages = [Storage("jpm.xml")])
class JpmSettings : SimplePersistentStateComponent<JpmSettingsState>(JpmSettingsState()) {
    fun sendsStatistics(): Boolean = state.telemetry && state.usageStatistics

    fun sendsAdditionalStatistics(): Boolean = sendsStatistics() && state.additionalStatistics

    fun sendsErrorReports(): Boolean = state.telemetry && state.errorReports

    /** The names of the settings that differ from their defaults, for the usage statistics; never their values. */
    fun changed(): List<String> {
        val defaults = JpmSettingsState()
        val now = state
        return listOfNotNull(
            "jpmPath".takeIf { !now.jpmPath.isNullOrBlank() },
            "autoReload".takeIf { now.autoReload != defaults.autoReload },
            "runConfigurations".takeIf { now.runConfigurations != defaults.runConfigurations },
            "formatOnSave".takeIf { now.formatOnSave != defaults.formatOnSave },
            "languageServer".takeIf { now.languageServer != defaults.languageServer },
            "autoUpdate".takeIf { now.autoUpdate != defaults.autoUpdate },
            "canary".takeIf { now.canary != defaults.canary },
            "errorReports".takeIf { now.errorReports != defaults.errorReports },
        )
    }

    companion object {
        fun get(): JpmSettings = service()
    }
}

class JpmConfigurable : BoundConfigurable("jpm") {
    override fun createPanel(): DialogPanel {
        val state = JpmSettings.get().state
        return panel {
            row("jpm executable:") {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor().withTitle("jpm Executable"))
                    .bindText({ state.jpmPath ?: "" }, { state.jpmPath = it.trim() })
                    .columns(COLUMNS_LARGE)
                    .comment("Leave empty to use ${Jpm.defaultLocationHint()}")
            }
            row {
                checkBox("Reload the project when project.jsonc or project.lock change")
                    .bindSelected({ state.autoReload }, { state.autoReload = it })
            }
            row {
                checkBox("Make a run configuration for every main entry and script")
                    .bindSelected({ state.runConfigurations }, { state.runConfigurations = it })
            }
            row {
                checkBox("Run jpm format on files when they are saved")
                    .bindSelected({ state.formatOnSave }, { state.formatOnSave = it })
                    .comment("In projects that declare jpm-format in their \"extensions\"")
            }
            row {
                checkBox("Show jpm format's findings as you type")
                    .bindSelected({ state.languageServer }, { state.languageServer = it })
                    .comment("Runs jpm format lsp in projects that declare jpm-format, for every file type it formats")
            }
            group("Updates") {
                row {
                    checkBox("Install jpm upgrades and global extension updates by themselves")
                        .bindSelected({ state.autoUpdate }, { state.autoUpdate = it })
                        .comment("When the IDE starts, the plugin checks for them; when this is off, it offers them in a notification")
                }
                row("Release channel:") {
                    comboBox(listOf(false, true), SimpleListCellRenderer.create("") { if (it) "Canary (prereleases)" else "Stable" })
                        .bindItem({ state.canary }, { state.canary = it ?: false })
                        .comment("Canary takes jpm's prereleases too, like jpm upgrade --canary")
                }
            }
            group("Privacy") {
                lateinit var all: Cell<JBCheckBox>
                lateinit var usage: Cell<JBCheckBox>
                row {
                    all = checkBox("Share data with the jpm team")
                        .bindSelected({ state.telemetry }, { state.telemetry = it })
                        .comment("Sent anonymously to FastStats, never anything about your code; turn this off to send nothing")
                }
                indent {
                    row {
                        usage = checkBox("Usage statistics")
                            .bindSelected({ state.usageStatistics }, { state.usageStatistics = it })
                            .comment("The plugin, IDE, Java and OS versions, every 30 minutes")
                    }.enabledIf(all.selected)
                    indent {
                        row {
                            checkBox("Additional statistics")
                                .bindSelected({ state.additionalStatistics }, { state.additionalStatistics = it })
                                .comment("The jpm version, installed JDKs and jpm extensions, the names of changed settings, and how often features are used")
                        }.enabledIf(all.selected.and(usage.selected))
                    }
                    row {
                        checkBox("Error reports")
                            .bindSelected({ state.errorReports }, { state.errorReports = it })
                            .comment("What Report to jpm in the IDE's error dialog sends; when this is off, it only opens a GitHub issue")
                    }.enabledIf(all.selected)
                }
            }
        }
    }

    override fun apply() {
        val before = JpmSettings.get().state.jpmPath
        val server = JpmSettings.get().state.languageServer
        super.apply()
        JpmAnalytics.get().update()
        if (JpmSettings.get().state.jpmPath != before || JpmSettings.get().state.languageServer != server) {
            JpmFormatLspProvider.restartAll()
        }
        if (JpmSettings.get().state.jpmPath != before) {
            JpmSchemaProvider.forget()
            com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread { JpmSchemaProvider.update() }
        }
    }
}
