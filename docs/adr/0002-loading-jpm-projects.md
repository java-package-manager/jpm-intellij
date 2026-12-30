# 0002. Loading jpm projects into the IDE

Status: accepted

## Decision

- The plugin reads a project over the jpm protocol (`jpm api`) with jpm's client, `dev.jpm:jpm-api`:
  `project/load` with sources, and `project/classpaths` for each package's scope (`JpmApi`). One `jpm api`
  runs per load, so a jpm upgraded in between is picked up. It replaced `jpm info --json --ide`.
- The plugin asks jpm not to compile the workspace for a load (`compile: false`, protocol 1.10). jpm otherwise compiles the
  modules that a named module is compiled with, which after a changed dependency is most of a workspace, and IntelliJ
  compiles them itself. An older jpm ignores it. What jpm says it is doing shows below the progress (`JpmApi.load`).
- The schema of `project.jsonc` comes from the jpm that loads the project, because another jpm may have
  another schema (`JpmSync`, `JpmSettings`).
- A project that jpm can only read in part still updates the IDE. Code that does not compile, often after a library
  update with breaking changes, must not keep the old library on the classpath, since the editor would then not show the
  errors. New jpm versions load such a project; with older ones the plugin puts the new classpaths into the last load, or
  takes the packages of the load when there are no classpaths (`JpmApi.load`, `JpmSync.LoadException.partial`).
- A failed load shows in the jpm tool window, not in a notification: manifests are often broken for a moment while they are
  edited, and every reload would send another one (`JpmSync.error`).
- jpm's client blocks and does not know the IDE's progress. Each connection therefore runs on a pooled thread, which is
  interrupted when the caller is cancelled, the project closes or the plugin is unloaded; the client then ends its jpm.
  Calls other than a load, which may download a lot, also end after two minutes (`JpmApi.interruptible`). Format on save
  ends its jpm the same way (`JpmFormatOnSave.run`).
- Loading may write `project.lock`; that is part of the load, not a new change to react to (`JpmSync`).
- A `project.jsonc`, or a folder that may hold one, appearing, going or moving changes which projects
  there are (`JpmStartup`). `JpmFileListener` reloads a project when a manifest or the lockfile changes,
  for example after a run configuration ran jpm (`JpmRunConfiguration`).
- The project JDK and language level are those of the first module; jpm builds every module with its own
  (`JpmProjectSetup`).
- IntelliJ module names are jpm's. A name that another jpm project already uses is prefixed with that
  project's name.
- Modules jpm-intellij made earlier that are gone are removed, and so are modules IntelliJ made for these
  folders on its own.
- Workspace dependencies refer to modules of the same jpm project.
- Inside a workspace's folder only the modules its `"workspace"` list names are loaded. Any other
  `project.jsonc` there (a scratch folder, a fixture) is not part of the workspace as jpm sees it, so the
  IDE does not load it either (`JpmSync.collectInfos`).
- IntelliJ's own builder writes elsewhere than jpm, so the two never trip over each other.
