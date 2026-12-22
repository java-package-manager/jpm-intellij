# 0006. jpm's language server is the only one

Status: accepted

## Decision

- The plugin starts `jpm lsp` (jpm 0.35) for each jpm project. That server finds the problems of `project.jsonc` and
  starts the language servers extensions declare, so the plugin knows no extension's server by name.
- jpm decides which extensions take part: since jpm 0.36 only the project's, before that the global ones too. Format on
  save still asks that the project declares jpm-format, because it changes files.
- Completion and hover of the server are off. The IDE has both from the same JSON Schema, and the plugin completes
  versions from the repositories, where the server only knows cached ones.
- The server does not resolve dependencies, so `JpmCheckAnnotator` still asks jpm for that one check after a save.
- The server reads the extensions once, when it starts. A reload that finds other extensions or versions restarts it.
