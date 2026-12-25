# Nook Launcher

| Before | Read |
| --- | --- |
| Changing anything | `CONTRIBUTING.md` |
| Changing how a feature works, stored data or the service | `ARCHITECTURE.md` (clubs: also `CLUBS.md`) |
| Changing anything on screen or on the web page | `DESIGN.md` |
| Relying on how the device behaves | `NOOK.md` |
| Building, installing, releasing | `README.md` |

These must hold even if nothing else is read:

- The EPUB files on the Nook and in `backup/` must never be lost, and the launcher never changes one.
- Notes, marks, shelves, tags, highlights and places in books exist nowhere else. Every database upgrade keeps them.
- Nothing of ours runs while the screen is off: no alarms, no repeating timers, locks only in `system/Awake.kt`.
- Android 4.4 (API 19) and no `.java` files, as there is no JDK here.
- Draw through `host.change`, `turnPage` and `nextUpdate`. No popups, scrolling or animation on the Nook.
- Never stop `com.nook.partner` while it runs: it crashes over and over until a restart.
- The secrets of the online service (`WEB_KEY`, `FIRST_CODE`, `MAILBOX_PASS`) and the pass of the mailbox: never in git, on GitHub, in logs or chat. Only the address of the online service is public.
- The repository on GitHub is public and begins at 1.0. The older history (branch `before-github`, tag `v1.0`) stays on this computer: never push it.

Before each commit, run `sh scripts/check`. When a change makes a line in a document untrue, fix it in the same commit.

When Dan asks to add a to-do item, write it in `TODO.private.md` (git ignores it; create it if it's missing), or in `TODO.md`, which
is committed, only if he asks for a public one. Not your own task list, memory, a code comment or another document. Don't start on it:
act on items in either file only when he asks, and add them only when he asks. Never copy a private item into a tracked file or a
commit message.
