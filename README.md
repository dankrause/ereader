# Nook Launcher

A launcher, library and ebook reader for the NOOK GlowLight Plus (BNRV510, Android 4.4.2). Kotlin and plain Android Views. The only libraries are OkHttp and Conscrypt, for the catalogs, Wikipedia and feeds.

| Document | Holds |
| --- | --- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | What it does, how, and what isn't built yet |
| [DESIGN.md](DESIGN.md) | How it looks and speaks |
| [CONTRIBUTING.md](CONTRIBUTING.md) | How the code is organized, checks, commits |
| [NOOK.md](NOOK.md) | What we measured on the device |
| [CLUBS.md](CLUBS.md) | The rules of online clubs |
| [TODO.md](TODO.md) | Public to-do list, left alone until asked for. The default list is `TODO.private.md`, which git ignores |

| Folder | Contents |
| --- | --- |
| `app/` | The launcher |
| `bar/` | The status bar app, installed as a system app |
| `common/` | What both use |
| `service/` | The online service of Book club, for Firebase |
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
Say where the Android SDK is with `ANDROID_HOME`, or with `sdk.dir=<path>` in `local.properties`, which git ignores. Builds are signed with `~/.android/debug.keystore`; keep that file, because
a build signed with another key can't be installed over this one.

After reinstalling, the Nook may ask for the home app again: choose Nook Launcher, then Always.

## Tests

```bash
sh scripts/check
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
Settings, General, "Versions and updates". Android's own installer puts the launcher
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

## The online service

Clubs need an account at a service of our own, `service/`. The launcher knows only its address, which is in `app/build.gradle.kts`.
Behind it is a Firebase project with one function, `api`, which keeps accounts, clubs and books.
Nooks never talk to Firebase, and nothing about the project is in the launcher.

Nobody can make an account without a code from a member (Book club, "Account and settings", "Codes for new people"). An account
that was made directly at Firebase gets nothing. The very first person uses `FIRST_CODE`, which works once.

To set it up, once:

1. At [console.firebase.google.com](https://console.firebase.google.com), create a project and choose the Blaze plan, which functions and storage need.
   Set a budget alert in the Google Cloud console: Blaze has free amounts, but no upper limit, and an alert only sends a mail.
2. In the project, turn on Authentication with "Email/Password", create the Firestore database, and create the storage bucket in `us-central1`.
   Add a web app, whose API key is needed in a moment.
3. In `service/`: `firebase login`, `npm install --prefix functions`, then `firebase use --add` to choose the project.
4. Set three secrets with `firebase functions:secrets:set <name>`. They stay out of git:
   - `WEB_KEY`, the web API key. Only the function uses it.
   - `FIRST_CODE`, two or three words and a number, for your own account. A new one lets one more person in.
   - `MAILBOX_PASS`, a long random text, such as from `openssl rand -hex 24`.
5. `firebase deploy`. It shows the address of `api`, which ends in `run.app`.

For another service than the one in `app/build.gradle.kts`, put `service.url=<its address>` into `local.properties`.

- Tests need no account, only `firebase-tools` and Java: `npm test --prefix service/functions` for the rules of the clubs, and
  `service/test/run.sh` for everything in Firebase's emulators.
- To try the launcher with them, run `firebase emulators:start --project demo-nook` in `service/` and set the launcher's preference `serviceTest`
  to the address of the computer (`10.0.2.2` from an Android emulator).

### The mailbox

Nooks without an account exchange with friends far away through a mailbox, which is part of the function `api`. It asks for
a pass, `MAILBOX_PASS`, which the launcher gets from `local.properties`:

```
mailbox.pass=<the pass>
```

- The pass is in every APK you build with it, so give that one only to friends. It keeps strangers from filling the mailbox.
- Builds from GitHub don't have it. The launcher remembers it from the last build that did. Clubs work without it.
- The preference `mailHome` points the launcher to another mailbox, for tests.

## License

The code is under the [MIT License](LICENSE). What ships inside the apps keeps its own license: the fonts, dictionary and
hyphenation patterns (`app/src/main/assets/reader/Licences.txt`), Meow Script (`app/src/main/assets/MeowScript-OFL.txt`),
and OkHttp and Conscrypt (Apache License 2.0).
