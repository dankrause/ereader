# Working on Nook Launcher

How the code is organized, and what to keep to when changing it. How features work is in `ARCHITECTURE.md`, how they
look in `DESIGN.md`, and what was measured on the device in `NOOK.md`.

## What makes this app unusual

| Constraint | What follows |
| --- | --- |
| Android 4.4.2 for good (API 19) | `minSdk` and `targetSdk` stay at 19. No AndroidX, Compose or Room |
| 512 MB of memory, one slow core | Few classes and layers, no startup work that can wait, one page of data at a time |
| E-ink | Every redraw is visible and costs power. Drawing goes through a few functions that know the panel |
| No power used while asleep | No background work, with four exceptions that end by themselves |
| One user, one device, sideloaded | No analytics, translations or other screen sizes. But notes, shelves and tags exist nowhere else, so data comes first |
| No JDK on the development computer | No `.java` files |

We follow Android’s separation of screens from data, one owner for each piece of data, and packages by feature. We leave out view models, dependency injection, coroutines and a module for each feature: here they cost more code and memory than they save.

## Where code goes

`app` is the launcher, `bar` the status bar app (installed as a system app), `common` what both use without knowing either, and `service` the online service for Firebase, with the online mailbox. Packages in `app`, under `dev.personal.nooklauncher`:

| Package | Contents |
| --- | --- |
| (top) | `MainActivity`: the stack of screens and all page-change drawing. `Prefs`: settings. `MainActivity` can’t move, because the status bar app and Android’s choice of home app name it |
| `books` | The library: `BookStore` (database), `Book`, `Browse` (sorting, filters, search), `Epub`, `Covers`, `Backup`, and its screens |
| `reader` | Our reader. Without Android: `EpubFile`, `Markup`, `Css`, `ChapterReader` (a file of the book to text), `Layout` (text to pages), `Contents`, `Hyphens`, `Dictionary`, `Tree` (a web page as a tree), `ArticleFile` (the text of an article to an EPUB). With it: `OpenBook` (the book on its thread), `Faces` (fonts), `PageView`, `Touch` (what a tap does where, what is below the text, how paragraphs begin), `TextChoicesView` (the choices for text, in the reader and in Settings), `PagesScreen` (what reading a book and an article share), and its screens |
| `wikipedia` | Articles of Wikipedia. Without Android: `PageReader` (a page to the text of an article), `TableWriter`, `Formula`, `ArticleExtras` (what it has beside its text), `KeptArticle` (the list of them, and which stay). With it: `Wikipedia` (the requests; its answers are read without Android), `Articles` (fetching and keeping), `SummaryView`, and its screens |
| `feeds` | RSS and Atom. Without Android: `FeedReader` (a feed, OPML, and the feeds a website names), `MainText` (the article in a web page), `PageWriter` (that to the text of an article), `Story` (feeds, articles and which stay), `StoryFile`, `Lines` (wording). With it: `Web` (the requests), `Feeds` (looking, fetching and keeping), and its screens |
| `catalogs` | OPDS: `Opds` (reading), `Net` (HTTPS and logins), `Downloads`, `Catalogs`, `WebCovers`, `Links` (which lines lead somewhere), `Follows` (the pages you follow), and its screens. Without Android: `Following` (what is new, and the file) |
| `web` | `WebApi`, `Allowed` (what a browser may change), `WebAccess` (on, off, code), `Qr` and `QrView`, and its screen. The page itself is in `assets/web/` |
| `club` | `Club` (on, off, who is there), `Nearby`, `Members`, `Meeting` (connecting), `Secret` and `Talk` (encryption), `ClubApi` (what a member may ask), `Shelf`, `Circles` and `Together` (reading together), `Written` (your annotations as others may see them), `Mailbox`, `Depot` and `Post` (the online mailbox), and its screens |
| online | Clubs with an account: Online (exchanging, files, what waits to be sent), Account, Service (the requests), Clubs (what the service says about a club), State (what this Nook keeps), ClubText (wording), and its screens |
| updates | Updates (looking, fetching, installing), Release (what update.json says), and its screen |
| `settings` | The overview, and the pages that belong to no other package; `SettingsPage` is what all of them are built from. Without Android: `Words` (wording and steps). With it: `SettingsCopy` (settings for the backup), `Clock`, `StockBar` |
| `pages` | What screens are built from: `Screen`, `Page`, `Lists`, `Fields`, `TextScreen`, `Toolbar`, `Spread` (its spacing) |
| `system` | Services without a feature of their own: `Http`, `Root`, `Awake`, `WhileUsed`, `Connection`, `WifiStart` (the first connection after Wi-Fi was turned on), `Hash` |

In `common`: `ui` (views, sizes, grays, fast controls, status bar, quick settings) and `device` (e-ink, frontlight, lock screen, names of the stock parts).

- Put code with the feature it belongs to. Move it to `pages`, `system` or `common` when a second user appears, not before.
- A screen ends in `Screen`. Small screens that belong together share a file ending in `Screens`. A view that one screen uses can stay beside it, in a file ending in `View`.
- Split a file when it does two jobs. Past about 400 lines, ask whether it does. The longest are `Online` (841), `BookStore` (772), `PagesScreen` (712), `Club` (647), `VoteScreens` (614), `ClubScreens` (600), `Feeds` (549), `OpenBook` (538) and `TogetherScreens` (504).

## Layers

1. **`MainActivity`, screens, views, `pages`, `ui`** draw and react to taps. They call the owners, and hear back from them through a listener on the main thread.
2. **`BookStore`, `Downloads`, `WebAccess`, `Club` and the like** own the data and do the work.
3. **`system` and `device`** talk to Android and the Nook.

- Only the top layer uses views. The others never import `pages`, `ui` or a screen.
- Each piece of data has one owner: books, notes, marks, shelves, tags and what the reader keeps in `BookStore`, settings in `Prefs`, downloads in `Downloads`, articles of Wikipedia in `Articles`, feeds and their articles in `Feeds`. Screens ask the owner to change something, then redraw from what it reports.
- Logic that can do without Android stays without it, so that it can be tested on the computer.
- The status bar app reaches the launcher in two ways: it opens a page (`LauncherPages`), or asks `WebProvider` about web access, which answers only an app signed with our key.

## Screens and drawing

- A screen builds a fresh view each time it comes to the front, and keeps its state (page, filter, typed text) in fields.
- Replace what an area shows with `host.change(area) { … }`. Name the covers it will show, so they are loaded first.
- Text in place of text turns with `host.turnPage(area) { … }`. A page with a picture goes through `change`.
- A screen that needs the whole panel sets `fillsScreen`. The bars lie over it when it asks with `host.showBars`.
- Change a second area, such as the page links, with `view.nextUpdate { … }`.
- Set text with `update`, and compare before redrawing on `onBooks`, `onDownloads` or `onWeb`. Most reports don’t concern the visible page.
- `MainActivity` stops listening when it leaves the screen, so every kind of report must also be asked for once in `onResume`.
- After work in the background, check `host.shows(this)` before touching a view. State that must outlive the screen belongs to the owner of the work.
- No XML layouts. Views are built in code with sizes in dp.

## Threads

- No file, database, network or `su` call on the main thread, except small settings.
- Each owner has its own named worker at low priority, so that the page in view wins the one core.
- Report back on the main thread. State belongs to one thread, and its comment says which when it isn’t the main one. Mark what crosses over `@Volatile`, and put what several threads read and then write behind one lock.
- Catch `Throwable` around work that reads files or feeds from outside: a large one can run out of memory.

## Memory and speed

- Decode images at the size they are shown, and keep only what this page and the next need.
- Stream downloads and uploads to disk. Read only the parts of an EPUB that are needed.
- Load one page ahead at most, and keep the one before. The reader lays out one page at a time, never a whole chapter.
- Anything slow the user might not need waits until its page opens. The contents of a book are the exception: they are worked out once, in small steps while you read (`OpenBook.build`).

## Power

**Nothing of ours may run while the screen is off.** With the light and Wi-Fi off, our apps use no extra power.

- Listen for broadcasts and settings only while visible. No alarms, and no timers that repeat.
- What has to happen now and then while the launcher is on screen uses the status bar’s minute (`StatusBar.onMinute`). That stands still in a book, where the turning of pages stands in for it (`Club.pageTurned`). `Nearby` sends one message every 5 minutes, `Together` asks those it knows at most every 10, and `Mailbox` looks at most every 30, or a minute after you did something others wait for. `Feeds` looks at most every 3 hours, and only if you chose that. The look for updates happens at most once a day. What you chose to look for when Wi-Fi is turned on (`WifiStart`) comes on top, once each time.
- Only `system/Awake.kt` may hold a lock, and it always sets an end. A `postDelayed` stands still while the Nook sleeps, so a lock that doesn’t keep it awake is also released when the launcher leaves the screen.
- Four things may keep the Nook awake, and only after you start them: downloads (until 15 minutes after the last progress), web access (15 minutes without use, or what you chose), a connected Book club member (the same) and installing an update (until 5 minutes after the last progress, and 9 for installing).
- To measure, unplug the Nook for a night, then read `adb shell dumpsys batterystats`. It never sleeps fully on USB.

## Data

- **Never change, overwrite or delete an EPUB** unless the user asked for that book. New files get a free name.
- Write to a temporary file on the same storage, then rename it.
- The table of books can be rebuilt. Notes, marks, shelves, tags, places, highlights and looked-up words can’t: every database upgrade keeps them, and `Backup` writes a copy after each change.
- Our reader keeps a place as the number of a file in the EPUB and of a letter in its text. That text must stay the same in plain and own style, and between versions, or highlights end up in the wrong place. A test compares the two styles in every book.
- What came from a member stays apart from your own, in `theirs`, and never replaces a note of yours. It is fetched only after you chose to take it. The newest `stamp` wins, whoever it came from (`newer`).
- A passage somebody else marked is looked for in your copy of the book (`OpenBook.locate`): at its own place when the words agree, otherwise wherever they are. The result is kept in `spots`.
- Those who read a book together form a `Circle`. Each writes only about themselves and raises a stamp with every change; `merge` keeps the newest word about each person. So any two of them bring each other up to date.
- In a circle, annotations are passed on only for people who share there (`Circle.toPass`). Bookmarks, looked-up words and marks only for you never leave the Nook.

## Security

- A new setting that belongs in the backup gets its name into `SettingsCopy.KEYS`, but never one with a key, a name or an address.
- A catalog’s login goes only to that catalog’s own server. Passwords, session codes, members’ keys and the secrets of clubs and circles never go into logs or the backup.
- Every web request that reads or changes something needs the session. Changes also need the `X-Nook` header.
- Treat names from feeds, EPUBs and uploads as untrusted: `fileName` before they reach a path, text and not HTML on the web page.
- The Book club’s server answers only a known member, or somebody who has the secret of a club or circle, about that one alone. Members ask for a book by its number, never by a path. What they may see is checked for each question.
- Whatever goes into the online mailbox is sealed first (`Room`), also names of people and books. What can’t be opened is skipped, never trusted. Ask `ClubApi` what a member may have.
- A Nook never writes to the online service’s database itself. The function checks who asks, whether they are in the club and whether they may do it; a new kind of change gets a test for somebody who may not.
- The pass of the mailbox comes from `local.properties`, never from git, and never goes to GitHub. It is in every APK built with it, so nothing may rely on it being secret.
- The address of the online service is public, so the service itself has to keep strangers out: with codes for new accounts and limits. Its secrets lie in the Firebase project, and nothing about that project belongs in the launcher or on GitHub.
- Quote what goes into a `su` command. Use root only where nothing else works.
- Never stop `com.nook.partner` while it runs: it also runs the keyboard, and then crashes over and over until a restart.

## Libraries

- Prefer the platform. A library has to save much more than it costs in size and memory.
- OkHttp 3.12.x and Conscrypt 2.5.x are the last ones for Android 4.4. Ignore update warnings.
- `assets/roots.pem` holds the trusted root certificates (Mozilla’s list). Copy a newer one over it if sites stop connecting years from now.

## Kotlin and web style

- The [Kotlin conventions](https://kotlinlang.org/docs/coding-conventions.html), with lines up to about 150 characters.
- Plain names in everyday words: `freeFile`, `nextUpdate`. No `Manager`, `Helper`, `Impl`.
- Import names; don’t write them out in the code. Numbers with a meaning get a constant, with the unit in its name (`IDLE_MS`).
- Comments say why, or what surprised us. Every file or class starts with one on what it is for.
- An empty `catch` says why nothing needs doing. Problems the user should know about become a `Problem` with words for the screen.
- Don’t call `removeFirst()` or `removeLast()` on lists: they can end up as methods Android 4.4 lacks. Numbers shown with decimals name their `Locale`.
- The web page is plain HTML, CSS and JavaScript, without a build step or anything from other servers. Text from the Nook goes in as text, never as HTML.

## Tests and checks

Before each commit:

```bash
sh scripts/check
```

It runs `./gradlew :app:testDebugUnitTest lintDebug assembleRelease` and the online service's tests. A part it can't run
is reported as SKIPPED. CI runs this script.

- Logic without Android gets a unit test, and so does every bug fixed in it.
- `BOOKS=/path/to/epubs` before the command puts every book in that folder through our reader. Do that after a change to it.
- `GuidelinesTest` reads the sources and checks layers, locks, alarms, thread names, sizes, grays, popups and animation. If a rule is in the way for a good reason, change the document first, then the test.
- Lint catches calls that Android 4.4 lacks. Look at any new warning.
- Try changed screens in the 4.4 emulator, then on the Nook. Only the Nook shows ghosting, real speed, Wi-Fi behavior and battery use.
- The online service has its own tests: rules in `npm test --prefix service/functions`, the whole of it in Firebase's
  emulators with `sh service/test/run.sh`.

## Versions and commits

- Raise `versionCode` and `versionName` of the app that changed.
- One subject for each commit; moving code is a commit of its own. The message says what changed for the user first.
- The repository on GitHub is public and begins at 1.0. The older history shows Dan’s library and pages of books, so it stays on Dan’s computer: branch `before-github`, tag `v1.0`.
- A tag such as `v1.2` makes a release, and its message is what the launcher shows as new. The README has the steps.
- `~/.android/debug.keystore` signs every version. Without it no Nook can be updated any more, so keep a copy somewhere safe.
- A change that makes a line in a document untrue fixes that line in the same commit.
- The documents sit at the top of the repository. Screenshots and mockups stay out: they can show a private library.
