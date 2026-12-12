# jpm for IntelliJ IDEA

Adds support for [jpm](https://github.com/java-package-manager/jpm) projects in IntelliJ IDEA: project setup and reloads, `project.jsonc` completion and validation, dependency and task views, run configurations, and project migration from Maven or Gradle. It can also format files on save when the project uses jpm-format, and runs jpm-format's language server there, so its findings in Java and every other file type it formats show up as you type, with their fixes as quick fixes.

Requires IntelliJ IDEA 2026.1 or newer and jpm 0.24.0 or newer. The plugin can offer to install jpm if it is missing.

## Install

In IntelliJ, open **Settings | Plugins | ⚙ | Manage Plugin Repositories**, add this repository, then search for and install **jpm**:

```text
https://github.com/java-package-manager/jpm-intellij/releases/latest/download/updatePlugins.xml
```

IntelliJ will check this repository for plugin updates. To install a release ZIP manually, choose **Settings | Plugins | ⚙ | Install Plugin from Disk** and select the ZIP from [GitHub Releases](https://github.com/java-package-manager/jpm-intellij/releases).

## Reporting errors and usage statistics

When the plugin fails, IntelliJ shows the error in its error dialog (the red icon in the status bar). **Report to jpm** there sends the error, your description, and the plugin, IDE, OS and Java versions to jpm's [FastStats](https://faststats.dev) project, then offers to open a prefilled GitHub issue. Errors are only sent when you click it.

The plugin also sends anonymous usage statistics to FastStats every 30 minutes: the plugin, IDE, Java and OS versions, the number of CPU cores, the jpm version, and the JDKs `jpm jvm list` finds with whether they have debug symbols, with a random installation ID, and nothing about your projects. Error reports carry the jpm version too. Turn them off in **Settings | Build, Execution, Deployment | Build Tools | jpm | Privacy**.
