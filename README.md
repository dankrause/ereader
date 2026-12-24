# Nook Launcher

A launcher, library and ebook reader for the NOOK GlowLight Plus (BNRV510, Android 4.4.2). Kotlin and plain Android Views. The only libraries are OkHttp and Conscrypt, for the catalogs.

How it looks, how the code is organized, how the features work and what isn't built yet is in the [design doc](https://claude.ai/artifact/VPxHUv1Lqme3QHarchS6KH).

| Folder | Contents |
| --- | --- |
| `app/` | The launcher |
| `bar/` | The status bar app, installed as a system app |
| `common/` | What both use |
| `mailbox/` | The online mailbox of Book club, a Cloudflare Worker |
| `tools/` | Installing the status bar app, packing the dictionary and the fonts |
| `docs/icons/` | Sources of the icons |
| `backup/`, `reference/` | Not in git: copies of the Nook's storage with every EPUB, and files from the stock system |

Versions before 0.27, old plans, mockups and screenshots are in the git history, before 0.56.

## Build and install

```bash
./gradlew assembleRelease
```

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

No JDK is needed as long as the project has no `.java` files; a Java runtime (17 or newer) is enough.
The Android SDK path is in `local.properties`. Builds are signed with `~/.android/debug.keystore`; keep that file, because
a build signed with another key can't be installed over this one.

After reinstalling, the Nook may ask for the home app again: choose Nook Launcher, then Always.

## Tests

```bash
./gradlew :app:testDebugUnitTest lintDebug assembleRelease
```

The reader's test goes through every EPUB in `backup/`, or in the folder that `BOOKS=/path` before the command names.

## Status bar app

Build it with `assembleRelease`, then:

- `tools/install-bar.sh` installs or updates it, disables the stock bar service and restarts the Nook.
- `tools/remove-bar.sh` is the way back over USB: it enables the stock service first, then removes ours and restarts.
  This script has not been run on the Nook yet.

## Online mailbox

The service is `mailbox/`, a Cloudflare Worker with a Durable Object for each room. It fits Cloudflare's free plan. To set it up:

1. In `mailbox/`, `npx wrangler login`, then `npx wrangler deploy`. It shows the address.
2. `npx wrangler secret put PASS` with a long random text, such as from `openssl rand -hex 24`.
3. Put both into `local.properties`, which stays out of git, and build the launcher. Without them it is built without a mailbox.

```
mailbox.url=https://nook-mailbox.<your account>.workers.dev
mailbox.pass=<the pass>
```

- The pass is in every APK, so give the APK only to friends. It keeps strangers from filling the storage; it doesn't open anything.
  With another pass, every Nook needs a new build.
- To test the service, `npx wrangler dev` with a pass in `mailbox/.dev.vars`, then `PASS=… node --test test/`. `HOME_URL` tests another address.
- For tests, the preference `mailHome` points the launcher to another address.
