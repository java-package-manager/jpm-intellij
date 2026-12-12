# 0004. Error reports go to FastStats, only when the user sends them

Status: accepted

## Decision

- The IDE's error dialog has a **Report to jpm** button (`JpmErrorReporter`). It sends the errors, the
  user's description and the plugin, IDE, OS and Java versions to the plugin's FastStats project
  (https://faststats.dev/project/jpm-intellij), then offers a prefilled GitHub issue.
- Nothing is sent without that click: no automatic error tracking and no usage metrics. Reporting data
  needs the user's consent, and the click is it. An installation id (a random UUID kept in the IDE's
  properties) tells apart how many installations hit an error; it identifies nothing else.
- `JpmFastStats` builds a FastStats context for each report and shuts it down right away, which sends
  the report at once. Its scheduler never runs, so no thread, timer or uncaught exception handler of
  the plugin outlives the report, and the plugin can still unload without a restart.
- The FastStats token is in the source, as in FastStats' own examples: every plugin build carries it,
  so keeping it out of the repository would hide nothing.

## Plugin verifier

FastStats has no platform for IntelliJ, so the plugin builds one from `dev.faststats.metrics:core` like
FastStats' own platforms do. That API (`PlatformLoggerFactory`, `SimpleContext.startSubmission`) is
marked `@ApiStatus.Internal`, and the plugin verifier cannot ignore single internal usages. So
`verifyPlugin` does not fail on internal usages itself; after the verifier it fails on every internal
usage in its reports that is not FastStats', and IntelliJ's internal API stays forbidden. The FastStats
version is pinned, and `JpmFastStatsTest` sends a report to a local server, so an SDK change that
breaks reports fails the tests.
