# Nook Launcher

Read before changing anything:

- The [design doc](https://claude.ai/artifact/VPxHUv1Lqme3QHarchS6KH) (a Claude Doc): visual design, code practices, how the features work, what we know about the Nook, and in the last tab what isn't built yet. Read the tab for what you touch, and "Code practices" always.
- `README.md`: building, installing, the status bar app and the online service.

These must hold even if you can't open the doc:

- The EPUB files on the Nook and in `backup/` must never be lost, and the launcher never changes one.
- Notes, marks, shelves, tags, highlights and places in books exist nowhere else. Every database upgrade keeps them.
- Nothing of ours runs while the screen is off: no alarms, no repeating timers, locks only in `system/Awake.kt`.
- Android 4.4 (API 19) and no `.java` files, as there is no JDK here.
- Draw through `host.change`, `turnPage` and `nextUpdate`. No popups, scrolling or animation on the Nook.
- Never stop `com.nook.partner` while it runs: it crashes over and over until a restart.
- The secrets of the online service (`WEB_KEY`, `FIRST_CODE`, `MAILBOX_PASS`) and the pass of the mailbox: never in git, on GitHub, in logs or chat. Only the address of the online service is public.
- The repository on GitHub is public and begins at 1.0. The older history (branch `before-github`, tag `v1.0`) stays on this computer: never push it.

Before each commit, run `./gradlew :app:testDebugUnitTest lintDebug assembleRelease`. When a rule changes, change the design doc the same day. When something from "Not built yet" is built, move it to the other tabs.
