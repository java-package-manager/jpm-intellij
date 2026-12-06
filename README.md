# jpm for IntelliJ IDEA

Opens [jpm](https://github.com/java-package-manager/jpm) projects in IntelliJ IDEA (2026.1 and newer) and keeps them set
up: open a folder with a `project.jsonc` and it is ready to code in, with nothing to configure.

## What it does

- **Project setup.** One module per jpm module (and one for a workspace root), with `src/` as sources,
  `src/assets/` as resources, `test/` and `test/assets/` as test sources and resources, and `.cache/` and
  `dist/` excluded. Generated sources (the `BuildConfig` class from defines) are added too, so they resolve
  without a build.
- **Dependencies with sources.** Every package jpm resolved becomes a library with its sources jar, in the
  scope it is needed in: runtime dependencies as compile, `dev` as provided, `runtimeOnly` as runtime,
  `test` as test. Workspace modules depend on each other as modules.
- **JDK, automatically.** Each module gets the JDK jpm builds it with, registered in IntelliJ when it is not
  yet, and its language level from `"target"`. A JDK the project asks for that is not installed is
  installed by jpm, as on the command line.
- **Editing `project.jsonc`.** Completion, documentation and validation from the JSON Schema of the jpm you
  have installed, so the editor knows exactly the fields that jpm reads, offline and without a `"$schema"`
  line: unknown fields, wrong dependency keys, misspelled options and invalid values are underlined as you
  type. Ctrl+click on a value goes to what it names: the class of `main` and `defineClass`, the folders of
  `workspace`, `sources` and `resources`, patch and script files, the script a hook runs, the packages
  `relocate` moves, the license file, the JDK of `java`, the resources a `filter` glob matches, the library
  (under External Libraries) of a dependency or an `exclude` entry, the module of a `workspace:` dependency, and,
  for a value in `define` for a dependency, the define in the dependency's own `project.jsonc`. Renaming or moving those updates `project.jsonc`. A value that names a
  file or folder that does not exist (workspace modules, `sources`, `resources`, patches, script files) gets a
  warning. A dependency whose version is a range shows what `project.lock` resolved it to next to it. Versions
  complete with what the repositories have, newest first, and a dependency with a newer release is marked,
  with fixes that write the new version or run `jpm update <dependency> --latest` (needs jpm 0.13, which
  answers `dependencies/versions`). Dependency keys complete too: typing `org.example:mo` or a word such as
  `guava` offers the matching coordinates, from jpm's download cache first and then Maven Central's search, each
  with its newest version (needs a jpm that answers `dependencies/search`, protocol 1.2). When the file is
  saved, jpm's own warnings and errors about the manifest, its dependencies and its license (what `jpm check`
  reports) are highlighted at the line they are about.
- **Extension settings files.** The settings file of each extension the project can run, such as
  `jpm-format.jsonc` or `mc-publish.jsonc`, gets completion, documentation and validation from the schema the
  extension declares, without a `"$schema"` line, in the project's folder and its modules' folders, where the
  extension reads it. The schema comes from the installed version of the extension (or from the URL it names),
  so it describes the settings that version reads. Needs jpm 0.26.0 or newer (protocol 1.5).
- **Nested projects.** Every jpm project in the opened folder is loaded: the folder's own, projects nested
  inside it (test fixtures, examples), and projects in subfolders of a folder that is not one (a monorepo, a
  backend next to a frontend). A workspace's modules load with their workspace; inside a workspace's folder
  only the modules its `"workspace"` list names are loaded, and any other `project.jsonc` there is ignored.
  Each project gets its own
  section in the tool window, and its commands run in its folder. Hidden folders and build output are not
  searched. A nested project that fails to load (a deliberately broken fixture, say) keeps its last loaded
  state and is reported, without holding up the others.
- **Automatic reload.** Changes to `project.jsonc` or `project.lock` (from the editor, `jpm add`, a `git
  pull`) reload the project, and IntelliJ indexes what changed. **Tools | Reload jpm Project** reloads by
  hand.
- **A jpm tool window** on the right, shown for projects containing a `project.jsonc`, like Gradle's and Maven's,
  with the commands that can actually run:
  build, clean, release builds and the dependency commands always; test when there are tests; start and
  dev (one per entry point) and native builds when there is a `main`; bundles always (flat jars for modules
  without a `main`, such as plugins); the commands of the extensions the project can run, as their manifests
  describe them, each under the last part of the extension's id (`maven-publish`, `mc-publish`), and under
  **Aliases** the names several extensions share, such as `publish`, which runs all of them; and your scripts. In a workspace each module also gets its own tasks, run in its folder so jpm acts on that module
  only, next to its dependencies. Double-click to run; output goes to the Run window, where the command can
  be rerun or stopped. Commands can also be saved as **jpm** run configurations, whose command completes the
  extensions' commands and aliases, their options, and workspace module names where an option or argument takes
  a module (`jpm publish --module <module>`). An option with a short form is shown as `-m, --module`; after a
  single `-` the short forms are offered too, `-m <module>` completes like `--module <module>`, and an option
  given once (by either form) is not offered again unless it may repeat. Each module's dependencies expand
  into the packages they bring in, as a tree (a package shown higher up is marked instead of expanded
  again), and **Why Is It Here?** runs `jpm why` on the selected one.
- **Run configurations** for every `main` entry (`jpm start`, `jpm start <entry>`) and every script
  (`jpm run <script>`), named after their module in a workspace, and kept in step with `project.jsonc` on
  every reload. Edit one and it becomes yours: it is no longer updated or removed. Settings can turn them off.
- **Maven and Gradle migration.** Opening a Maven or Gradle project offers to move it to jpm (also
  **Tools | Migrate to jpm…**). The dialog lists what does not carry over first, then shows each
  `project.jsonc` that `jpm import` would write in an editor, highlighted, to change before it is written.
  It can also move the sources from the Maven layout to jpm's (`src/`, `src/assets/`, `test/`, `test/assets/`)
  and drop `"layout": "maven"`, and delete the old build (build files, wrappers, `gradle/`, `build/` and
  `target/`); by default the Maven or Gradle files are not touched. Afterwards it lists what still uses
  Gradle or Maven, such as CI workflows, Dockerfiles, scripts, Renovate or Dependabot settings, `.gitignore`
  entries and run configurations; double-click one to open it. See
  [MIGRATION.md](https://github.com/java-package-manager/jpm/blob/main/MIGRATION.md).
- **Format on save.** In a jpm project that declares
  [jpm-format](https://github.com/java-package-manager/jpm-format) in the `"extensions"` of its `project.jsonc`
  (`jpm add format`; jpm-format's id is `java-package-manager/jpm-format`, and it provides the `format` command),
  saving a file formats it with `jpm format --stdin`, with
  the project's own formatter settings. jpm-format decides which files it formats; a file it does not format, or
  one that does not parse, is saved as it is. **Run jpm format on files when they are saved** in the jpm settings
  turns it off.
- **New projects and modules.** jpm is a build system in the Java wizard, next to IntelliJ, Maven and
  Gradle (**File | New | Project** or **File | New | Module**, Java, Build system: jpm), and **File | New |
  Project | jpm** is there too; both run `jpm init`, and there is no JDK to pick. A new module inside a jpm
  workspace is added to the workspace's `"workspace"` list (comments and layout of `project.jsonc` are kept);
  elsewhere it becomes a jpm project of its own, which the plugin loads as a nested project.
- **Updates.** When the IDE starts, the plugin asks jpm whether it has a newer release (`jpm upgrade --check`)
  and whether the global extensions have newer releases in their ranges (`jpm update -g --check`, from jpm
  0.17), and offers them in a notification. With **Install jpm upgrades and global extension updates by
  themselves** on in the jpm settings, it installs them instead. The **Release channel** setting **Canary**
  takes jpm's prereleases too, like `jpm upgrade --canary`.

## Installing

Add the plugin's update site once, and IntelliJ installs it and keeps it up to date like any other plugin:
**Settings | Plugins | ⚙ | Manage Plugin Repositories… | +**, then

```
https://github.com/java-package-manager/jpm-intellij/releases/latest/download/updatePlugins.xml
```

and search for **jpm** on the Marketplace tab. Each release's zip can also be installed by hand with
**Settings | Plugins | ⚙ | Install Plugin from Disk…**.

## Requirements

jpm 0.24.0 or newer (for the jpm protocol, `jpm api`, the extension manifests of jpm's ADR 0023, and the short
options of its ADR 0025), installed in `~/.jpm/bin` by the jpm install script or
on `PATH`. Without jpm, the plugin offers to install it.
Another location can be set in **Settings | Build, Execution, Deployment | Build Tools | jpm**, which also
turns automatic reload off.

## How it works

The plugin starts `jpm api` and asks it for the project over the jpm protocol, with jpm's client
(`dev.jpm:jpm-api`), then applies what jpm reports. jpm stays the
source of truth: the plugin never reads `project.jsonc` itself, so it understands every manifest jpm does.
IntelliJ's own build (Build | Build Project, running classes and tests from the gutter, debugging) works on
the configured modules and writes to `.cache/idea/`, apart from jpm's output.

## The schema

The plugin does not bundle jpm's schema. It asks jpm for the schema built into it (`schema/manifest`), keeps
it in the IDE's system folder, and serves that file for every `project.jsonc` (also for manifests whose
`"$schema"` names jpm's published schema). jpm is asked again when
the project reloads after jpm was upgraded, or when its path changes in the settings.

Extensions' settings schemas are not bundled either: jpm's `extensions/list` names each extension's settings
file and the schema file in the extension's checkout (or a URL), and the plugin serves it for files of that name
in the folders of the loaded projects and modules. It follows every reload, so adding, updating or removing an
extension changes the schema.

## Building

```sh
./gradlew test buildPlugin     # build/distributions/jpm-intellij-<version>.zip
./gradlew runIde               # an IDE with the plugin installed
```

Install the zip with **Settings | Plugins | ⚙ | Install Plugin from Disk…**.

## Releasing

Change `pluginVersion` in `gradle.properties` and push to `main`: a version that has no release yet is
tagged (plain, no `v` prefix) and released by that run; there is no tag to push by hand. A version is
never released twice, and versions like `1.0.0-rc1` become GitHub prereleases.

CI tests and verifies the plugin, then publishes a GitHub release with the zip, `SHA256SUMS` and the
`updatePlugins.xml` that installed IDEs update from. With a `JETBRAINS_MARKETPLACE_TOKEN` secret it also
publishes to the JetBrains Marketplace (the first upload has to be made by hand on the Marketplace), signed
when `PLUGIN_SIGNING_CERTIFICATE_CHAIN`, `PLUGIN_SIGNING_PRIVATE_KEY` and
`PLUGIN_SIGNING_PRIVATE_KEY_PASSWORD` are set.

## License

MIT, see [LICENSE](LICENSE).
