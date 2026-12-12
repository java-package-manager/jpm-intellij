# 0004. Error reports and usage statistics go to FastStats

Status: accepted

## Decision

- The IDE's error dialog has a **Report to jpm** button (`JpmErrorReporter`). It sends the errors, the
  user's description and the plugin, IDE, OS and Java versions to the plugin's FastStats project
  (https://faststats.dev/project/jpm-intellij), then offers a prefilled GitHub issue.
- Errors are only sent on that click: there is no automatic error tracking, since a stack trace can
  carry paths and names from the user's projects.
- Everything is on by default. The settings' Privacy group has a main switch, "Share data with the jpm team",
  that turns all of it off, and under it a toggle each for usage statistics, additional statistics (under
  usage statistics: FastStats sends custom metrics only with a metrics submission) and error reports; with
  error reports off, the error dialog's button only opens the GitHub issue. The FastStats config reads the
  toggles at every submission, so they apply without a restart.
- Usage statistics (`JpmAnalytics`) are
  FastStats' built-in data and nothing else, under the names FastStats' Minecraft platforms use so the
  dashboards read them: `plugin_version`; `server_type`, the IDE (as Fabric's client says "Fabric Client");
  `platform_version`, the IDE's version; `client` is true; and the SDK's Java, OS and core count. The
  Minecraft-only `game_version`, `online_mode` and `player_count` have no counterpart and are left out.
- The additional statistics are what jpm says about the machine over its protocol (`JpmMachine`): `jpm_version` (also on
  error reports), `extensions`, the extensions installed globally (`extensions/list`), and `jdks` and
  `jdks_debug_symbols`, every JDK jpm finds and those with jpm's debug symbols (`jvm/list`, protocol 1.6;
  an older jpm sends no JDKs rather than the plugin reading `jpm jvm list`'s output). jpm is asked at most
  once a minute; and what the plugin knows itself: `project_extensions`, the extensions the open projects declare;
  `changed_settings`, the names (never the values) of the jpm settings that differ from their defaults;
  and `feature_uses`, how often each feature was used since the last successful send (`JpmUsage`:
  `project_load`, `reload_action`, `migration`, `new_project`, `new_module`, `format_on_save`,
  `run_<command>` for jpm's built-in commands and `run_extension` for extensions', `jpm_install`,
  `updates_install`, `error_report`). Counts are taken away only once a send succeeded, and not kept while the
  additional statistics are off.
- An installation id (a random UUID kept in the IDE's properties) tells apart installations; it
  identifies nothing else.
- `JpmFastStats` builds a FastStats context for each report and shuts it down right away, which sends
  the report at once; its scheduler never runs. The statistics' context runs on the IDE's scheduler,
  and turning them off or unloading the plugin stops it without sending more. So no thread, timer or
  uncaught exception handler of the plugin outlives either, and the plugin can still unload without a
  restart.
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
