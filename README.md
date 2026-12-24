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

After the first installation the launcher updates itself over Wi-Fi, see [Releases and updates](#releases-and-updates).

No JDK is needed as long as the project has no `.java` files; a Java runtime (17 or newer) is enough.
The Android SDK path is in `local.properties`. Builds are signed with `~/.android/debug.keystore`; keep that file, because
a build signed with another key can't be installed over this one.

After reinstalling, the Nook may ask for the home app again: choose Nook Launcher, then Always.

## Tests

```bash
./gradlew :app:testDebugUnitTest lintDebug assembleRelease
```

The reader's test goes through every EPUB in `backup/`, or in the folder that `BOOKS=/path` before the command names.

## Releases and updates

GitHub tests and builds every change of `main` (`.github/workflows/build.yml`). A tag makes a release:

1. Raise `versionCode` and `versionName` of each app that changed, commit and push.
2. Tag it with the launcher's version. The message is what the launcher shows under "What is new", so write it for readers.
   For a new status bar alone, raise the launcher's version too.

```bash
git tag -a v1.2 && git push origin v1.2
```

The release holds both APKs and `update.json`. The launcher looks there once a day while it is on screen, or with "Look now" under
Settings, Launcher, "Versions and updates". Android's own installer puts the launcher
in place, which needs "Unknown sources" in Android's security settings. Only a new status bar needs root, and restarts the Nook.

- The secret `SIGNING_KEY` of the repository is `~/.android/debug.keystore` in base64. GitHub never shows it again, so keep
  a copy of the file somewhere safe: without it no Nook can be updated any more.
- To try an update before it is released, put the output of `tools/release.sh` on a web server and set the launcher's
  preference `updateHome` to its address.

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

- The pass is in every APK you build with it, so give that one only to friends. It keeps strangers from filling the storage; it doesn't open anything.
  With another pass, every Nook needs a new build.
- Builds from GitHub have neither address nor pass. The launcher remembers them from the last build that did, so a Nook needs
  one of yours first.
- To test the service, `npx wrangler dev` with a pass in `mailbox/.dev.vars`, then `PASS=… node --test test/`. `HOME_URL` tests another address.
- For tests, the preference `mailHome` points the launcher to another address.
