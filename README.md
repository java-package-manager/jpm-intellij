# jpm for IntelliJ IDEA

Adds support for [jpm](https://github.com/java-package-manager/jpm) projects in IntelliJ IDEA: project setup and reloads, `project.jsonc` completion and validation, dependency and task views, run configurations, and project migration from Maven or Gradle. A reload also hands each module's `javacArgs`, and the flags jpm adds for a named module such as `--add-reads`, to IntelliJ's compiler settings, so the editor reads the code the way jpm compiles it. It can also format files on save when the project uses jpm-format. It runs jpm's language server (`jpm lsp`), so problems in `project.jsonc`, and what extensions such as jpm-format find in Java and other files, show up as you type, with their fixes as quick fixes. Extensions installed with `jpm add -g` count in every jpm project.

Requires IntelliJ IDEA 2026.1 or newer and jpm 0.24.0 or newer; problems as you type need jpm 0.35.0, and jpm-format's a jpm-format newer than 0.20.0. The plugin can offer to install jpm if it is missing.

## Install

In IntelliJ, open **Settings | Plugins | ⚙ | Manage Plugin Repositories**, add this repository, then search for and install **jpm**:

```text
https://github.com/java-package-manager/jpm-intellij/releases/latest/download/updatePlugins.xml
```

IntelliJ will check this repository for plugin updates. To install a release ZIP manually, choose **Settings | Plugins | ⚙ | Install Plugin from Disk** and select the ZIP from [GitHub Releases](https://github.com/java-package-manager/jpm-intellij/releases).

## In the editor and the tool window

- In `project.jsonc`, the items of a dependency's `"exclude"` complete with the packages it brings in, the manifest's own `"exclude"` with what all runtime and dev dependencies bring in, and `"filter"` with the text files in the resource folders.
- `project.lock` counts as generated: the editor warns before you edit it.
- Loading a project does not compile it. jpm 0.41 and older still do that for modules with a `module-info.java`, which makes a reload after a changed dependency slow in a large workspace.
- A project that cannot be loaded is reported in the jpm tool window, without a notification, and keeps its last loaded state. When its code does not compile, for example after an update to a library with breaking changes, the editor still gets the updated dependencies and shows the errors.
- The jpm tool window lists the project's tasks, `jpm check` and the commands of extensions among them; a command with an `--all` flag is there with and without it, such as `lint` and `lint --all`. Right-click a task and choose **Assign Shortcut…** to give it a keyboard shortcut; the shortcut runs the same task in every jpm project that has it. All of them are in **Settings | Keymap | Plugins | jpm** too.
- **Run jpm check** in the commit options runs `jpm check`, tests included, before each commit, in every jpm project the commit changes files of, and stops the commit when it finds errors. It is off by default and set per project. It checks the files on disk, including changes that are not part of the commit.

## Reporting errors and usage statistics

The plugin shares anonymous data with the jpm team through [FastStats](https://faststats.dev), with a random installation ID and never anything about your code. All of it is on by default; **Settings | Build, Execution, Deployment | Build Tools | jpm | Privacy** turns each kind off, or all of them with **Share data with the jpm team**:

- **Usage statistics**, every 30 minutes: the plugin, IDE, Java and OS versions and the number of CPU cores.
- **Additional statistics**, sent with them: the jpm version, the JDKs jpm finds and which have debug symbols, the jpm extensions installed and those the open projects declare, the names of the jpm settings you changed (not their values), and how often each feature was used (project loads, migrations, new projects and modules, format on save, jpm commands run from the IDE, installs and updates).
- **Error reports**: when the plugin fails, IntelliJ shows the error in its error dialog (the red icon in the status bar). **Report to jpm** there sends the error, your description, and the plugin, IDE, OS, Java and jpm versions, then offers a prefilled GitHub issue. Errors are only sent when you click it; with error reports off, the button only opens the GitHub issue.
