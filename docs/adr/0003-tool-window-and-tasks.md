# 0003. The jpm tool window and its tasks

Status: accepted

## Decision

- Several jpm projects in nested folders get one section each in the tool window, and each section's
  commands run in its project's folder (`JpmToolWindow`).
- Only what can run is shown: no test without tests, no start or dev without a main, no publish without
  repositories.
- A module's own tasks run in its folder, so jpm acts on that module only.
- `jpm start` from the root needs one module to run: the project's, or the only one with a main
  (`JpmTasks`).
- Every task is an IDE action, so the keymap can give it a shortcut. Its id is the command and the folder
  relative to the IDE project, not the project's path: one shortcut then works in every project with that
  task, and the keymap does not fill up with one entry per project. Where the task does not exist the action
  is hidden (`JpmTaskActions`).
