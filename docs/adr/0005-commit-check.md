# 0005. jpm check before a commit

Status: accepted

## Decision

- The commit options of jpm projects have **Run jpm check**. It is off by default, because `jpm check` compiles
  and runs the tests, and it is remembered per IDE project, because that is worth the wait in some only
  (`JpmCommitCheck`).
- It runs `jpm check` itself rather than the protocol's quick checks, so a commit passes here when it passes in
  CI. jpm's exit code decides; warnings do not stop a commit, as in CI.
- Only the jpm projects that hold a changed file are checked, each file counting for the innermost project.
- It runs after the checks that change files, such as reformatting, on what is on disk. Changes left out of the
  commit are checked too; checking the commit alone would need a second checkout.
