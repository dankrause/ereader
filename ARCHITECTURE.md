# How Nook Launcher works

Nook Launcher replaces the home screen, library and reader of a NOOK GlowLight Plus (BNRV510, Android 4.4.2). Everything described here is built, except what is under Open at the end.

## Priorities

In order, when two pull apart:

1. Books and what you wrote in them are never lost or changed.
2. Passwords, keys and your library stay private.
3. Nothing of ours uses power while the screen is off.
4. It works well on e-ink and an old, slow device.
5. It is simple to change.

## What it isn't

Not a store, not a general Android launcher for other devices, and no DRM.

## The parts

| Part | Does |
| --- | --- |
| Launcher (`app/`) | Home, Library, reader, catalogs, Wikipedia, feeds, Book club, Settings. Keeps notes, marks, shelves, tags and places in books, serves the web page and writes a backup of what exists nowhere else |
| Status bar app (`bar/`) | The bar over every app, quick settings, the light button, lock screen pictures |
| `common/` | Code that both apps share |
| Online service (`service/`) | A Firebase function: accounts, clubs, books and the mailbox |
| Storage on the Nook | EPUB files, never changed; backup, fonts and lock screen pictures |
| Others | A phone or computer on the same Wi-Fi (web page), OPDS catalogs, Wikipedia, the websites of your feeds, friends' Nooks (directly or through the mailbox) |

## The screens

The toolbar has, from left to right, Library, Wikipedia, Catalogs, the current book, Feeds, Book club and Settings. The Nook button always returns to Home, and holding it switches the light.

| Screen | What it does |
| --- | --- |
| Home | “Reading now” is the book opened last, with its description. “Up next” shows started books, then new ones, as many as fit |
| Library | Books, Authors, Series, Shelves and Tags, with filters, sorting and search. A grid of 8 books or a list of 5. Tap a cover to read, a title for details |
| Book details | Read, Finished, shelves and tags, your note, the description, annotations, reading together, removing |
| Reader | A page of the book. A tap in the middle shows contents, annotations, find, font and size, jumps and the light |
| Catalogs | Free books from OPDS catalogs, with search, “Get”, and “Get all” for a page. Below them the pages and searches you follow, with how many new books each has |
| Wikipedia | A search, and the articles you read or saved. An article also opens from the panel in a book |
| Article | A page of a Wikipedia article, with the same controls as a book, and Contents, Facts and Pictures |
| Feeds | New articles of all the websites you follow (RSS and Atom), the feeds one by one, and what you saved. A dot on its button means new articles, if you want it to look by itself |
| Book club | Members, clubs, books read together, and connecting a Nook. A dot on its button means somebody is there |
| Settings | Everything there is to set, on ten pages: Screen, Wi-Fi and web access, Date and time, Updates and system, Reading, Home and Library, Catalogs, Wikipedia, Feeds, Book club. The first page says how each of them stands |
| Quick settings | Light, Wi-Fi and web access with a link to its QR code, by a tap on the status bar in any app |

## Library

- Books are read from the folders on the Nook’s storage; only the title, authors, series, subjects and cover of each EPUB. The table of books can always be rebuilt.
- Your notes, marks, shelves and tags belong to the book’s identity (`dc:identifier`, otherwise title and first author), so moving or renaming a file doesn’t lose them. When a book is gone they are hidden, not deleted.
- Authors are listed by last name, and different spellings of one name become one entry. Series come from the EPUB files only.
- Subjects from the files are offered as tags, but never added by themselves.
- Search looks through titles, authors, series, subjects, shelves, tags and notes. Capitals, accents and punctuation don’t matter.
- Alphabetical lists of 3 pages or more have up to 9 letter groups, split so that each holds about as many books.

## Catalogs and downloads

- OPDS 1.2 and 2.0, with search where the catalog offers it. Four free catalogs are set up: Project Gutenberg, ManyBooks, Wikisource and Unglue.it.
- “Owned” is worked out from the library each time (identifier, then title and first author), so there is no list that can go stale.
- When there are several EPUBs, the launcher picks the one that suits this Nook. “Get all” takes every book in view that you don’t have.
- Downloads run one at a time into `NOOK/My Files` and never overwrite. A broken one is tried 4 times and goes on where it stopped; without Wi-Fi it waits up to a minute.
- Below its name, a catalog shows what it says about itself, once you have opened it. Most say nothing, and then their site shows.
- Lines that lead to no catalog are left out before the page shows. Links to other websites are asked with `HEAD` for their MIME type, up to 6 at once; those to the catalog’s own server are believed, or every book would cost a request.
- Any page of a catalog can be followed, also a search. `Follows` looks when you open Catalogs, at most once a day, or only when you ask, and if you want also when Wi-Fi is turned on; never while the launcher is away. New books are downloaded, up to the number you chose, and go on a shelf; the others wait in the list. A page without books only tells when a new page appears on it.
- “New” means that a book wasn’t there the last time, because catalogs give no dates one could trust. What was seen is remembered, so a book you delete doesn’t come back. Where a catalog can sort by newest, that order is followed, and the look ends at the first known book. Otherwise the first 100 books are compared, or 10 pages.
- What you follow is in `follows.json` in the launcher’s private files. The backup has what you chose, but not what was seen, so after restoring, the first look only remembers what is there.
- Books you already have can be left out of lists and searches. Books you get stay in the list until you open it again.
- Catalog passwords are kept unencrypted in the launcher’s private settings, and go only to the catalog’s own server.

## The reader

Books look much as in the Nook’s own reader: the book’s sizes, indents, margins and page breaks stay, while the font, line spacing, right edge and black text are yours.

| Choice | Values |
| --- | --- |
| Font | 5 that come with the launcher, 7 read from the Nook’s reader app, and any in the `Fonts` folder on the storage |
| Size | 12 to 40 |
| Margins | 14, 24 or 48 |
| Line spacing | 1.28, 1.44 or 1.68 |
| Book’s own style | Also takes the book’s fonts, line spacing, grays and capitals. Off at first, remembered for each book |

- What would float, overlap or sit in columns is left out in both styles.
- A tap on the outer 30% at either side turns the page, or 20% or 40% if you choose that, and a tap in the middle shows the controls. A swipe up or down can set the light, 5% for each 40 dp; it is off at first. Holding a word for 450 ms selects it.
- After a jump, a way back to the page you came from stays for 10 page turns.
- Below the text are the chapter and the page, only the page, or nothing, and the time and battery if you want them. Those are of the moment the page was drawn: nothing wakes the Nook for them.
- In plain text a paragraph can begin as in the book, with an indent, or after a gap. More space than usual in the book, as between two scenes, stays.
- **Page numbers agree with the Nook’s reader.** Each file of a book counts its compressed size divided by 1,024, rounded up. Wikipedia articles divide by 512, which is about what fits on the screen, as they have more tags than words.
- **Contents** show the page of every chapter. A place at the start of a chapter is recognized without reading its text, which keeps long books quick.
- The contents are worked out while you read, the first time a book is open: after the page is shown, one file of the book at a time, so that a tap goes first. That pauses when you leave the page or the Nook sleeps. A book whose own contents have only one line gets them from the headings in its text.
- They are kept in the launcher’s cache, a small file for each book. They are made again when the book’s file changed, after every installation of the launcher, and when Android cleared the cache. Those of removed books go with the next scan of the library.
- **Dictionary:** Open English WordNet 2025, packed by `tools/dictionary.py`. Words you look up are kept with their sentence until you remove them, unless you turn that off.
- **Wikipedia:** a button beside Highlight, Add note and Find in book looks the chosen words up in the English Wikipedia. The panel shows the best match, its summary and three others to choose from, because the first is often wrong for names in novels.
  - One request brings all of them, so choosing another needs no connection. Looking something up keeps nothing. “Open article” and “Save for later” do, as described under Wikipedia.
  - Wikipedia sees the words, the Nook’s internet address and the launcher’s version, never the book. Nothing is asked before you tap the button.
  - Without Wi-Fi the panel says so, and offers to turn it on. It then waits up to 25 seconds for the connection.
- **Hyphenation** uses the TeX patterns, for English only. It can be turned off.
- Fonts are packed by `tools/fonts.py`. Licenses are in `app/src/main/assets/reader/Licences.txt`.

## Wikipedia

English articles are read like a book, in the reader’s own pages, fonts and controls. It is part of the launcher and not an app of its own, because it is built from the reader.

- **Opening:** an article becomes a small EPUB, made on the Nook from the page Wikipedia sends. What only works on a website is left out: references, navigation boxes and lists of sources.
- **Links** show the summary first, with “Open article” and “Save for later”. An opened article takes the place of the one before, with a way back to it, and to the book where it began.
- **Facts** are the box beside an article. **Tables** whose columns are short stay tables; of the others, each row becomes a block with the names of the columns. **Formulas** become one line of text.
- **Pictures** come after the text, one at a time, in the size of the screen, and only from Wikimedia’s own servers. That stops when the launcher leaves the screen, and goes on the next time. A picture shows its author and license. Articles can come without them; then a picture comes when you open its page.
- **Kept:** what you saved, with its pictures, until you take it off. Of the others the last 50 are listed and the last 10 open without Wi-Fi, or none, 25 or 50. Settings can clear the list; saved ones stay. One of those is fetched again when it is older than 7 days; a saved one is not.
- The articles and the places in them are in the launcher’s private files, apart from books and notes, and not in the backup.
- Wikipedia sees which articles and pictures are fetched, the Nook’s internet address and the launcher’s version. It never hears of the book.

## Feeds

Articles of websites you choose, read like a book. No service in between: the Nook asks each website itself.

- **Adding:** the address of a website is enough; the launcher finds its feeds. For one that sends only summaries it tries an article first, and says whether full articles work. The web page takes addresses too, and lists of other feed readers (OPML), and gives you yours.
- **Looking:** when you open Feeds and the last look is over an hour old. Or on every page of the launcher, at most every 3 hours and with a dot on the icon, or only when you ask. Never in the middle of a book, and never while the launcher is off the screen. Feeds that haven’t changed answer with one line.
- **New** are the articles you haven’t opened. A feed you just added begins with at most 10 of the last 7 days. The newest 50 of a feed are kept, for 30 days after they came once it stopped sending them, or 7, 14 or 90; saved ones stay until you take them off.
- **Summaries** offer the full article. The launcher then fetches its web page and takes the text out of it, without menus and advertising. It can do that always for a feed. When the website refuses, or the page has hardly any text, the summary stays, with a code to open the page on a phone. On 2026-12-28 most of 57 real pages and feeds gave their text; the New York Times, Wall Street Journal, Economist, Phys.org and Atlantic refused.
- **Links** show where they lead. The page behind one can be opened as an article too, or saved for later. English Wikipedia shows its summary first.
- **Pictures** come when you open an article, and those of saved ones by themselves. Pictures and full articles of new ones can come ahead of time, for reading without Wi-Fi.
- An article read to its end begins again; otherwise it opens where you stopped. A page turn after the end opens the next one.
- Feeds, articles and places in them are in the launcher’s private files, apart from books and notes, and not in the backup.
- A website sees which articles and pictures are fetched, the Nook’s internet address and the launcher’s version.

## Book club

Nooks with this launcher find each other on the same Wi-Fi, and their owners share books and annotations.

- **Finding:** while the launcher is on screen it sends a short “I’m here” when it appears and every 5 minutes (UDP port 48620), without a name. While you read, that happens as you turn pages, so nothing is sent while a page just stays open. “Connect via IP address” does the same where the network gets in the way.
- **Connecting:** both compare a four-digit number and agree, once. Equal numbers mean that nobody sits in between. Everything after that is encrypted.
- **Reaching a Nook** (TCP port 48621, or one of the next eight) works while its Book club page is open, and until 15 minutes after a member last used it. For books read together it also works on the launcher’s other pages and while you read, but that never keeps the Nook awake.
- **What a member may see** is chosen for each: books (on at first) and your annotations (off at first). Books with the tag “private” are always left out.
- Members take copies. Nobody can put anything on your Nook.
- **Annotations** are highlights, the notes on them and the note about a book. You choose “Take” or “Get”; nothing arrives by itself. “Only for me” is never sent.
- **A new Nook:** what a member took from you can become yours again, with “Give it back” on theirs and “Get back what I wrote” on yours.

## Clubs

The full rules for proposals, votes and curators are in `CLUBS.md`.

A club chooses, reads and talks about books over the internet. It needs an account: a name, an email address that was confirmed once, and a password. Everything about Nooks nearby works without one.

- **Two kinds of club:** in a Round Table the votes decide. In a Curated club one person, the curator, decides, and the votes are advice.
- **Joining:** a friend’s invitation or a short code. A club has at most 25 members, and a person can be in up to 20 clubs. Clubs can’t be searched for.
- **Books** go from proposed to next to current to finished. There is one current and one next book at most. The next one is fetched early, but the club’s copy stays locked until it is current.
- **Choosing the next book:** first everybody can nominate one with a note, then everybody ranks them. The book with the fewest first places drops out until one has more than half. It counts however few voted.
- **Other proposals** (finishing the book, a reading target, a new curator, a ban and so on) run 7 days, or until everybody voted. They need more than half of the votes, and votes from half of the members.
- **Curators** who don’t connect for 90 days, or who leave, turn the club into a Round Table.
- **Files:** the person who nominated the book uploads it, and after 3 days the service asks any member who has the same file. Members who have the book already are asked whether to use their own copy. Books with DRM are refused, and so are books over 100 MB.
- **The club’s copy** is read from the club’s pages and stays out of the library until “Add to library”. The home page shows current club books before “Up next”, which can be turned off.
- **The club shelf** keeps finished books with their ratings, comments, annotations and how they were chosen. What somebody shared stays when they leave.
- **Sitting out:** a member can skip a book, still vote, and come back at any time.
- **Without Wi-Fi** votes, nominations and comments wait on the Nook. The service’s clock decides whether they came in time.

### The online service

The service is `service/`: one function that checks every change and keeps accounts, clubs and books in a Firebase project. The launcher knows only the function’s address and never talks to Firebase itself. The README says how to set it up.

- **What it can read:** names, email addresses, club names, titles, votes while a vote is open, comments, progress and shared annotations. Whoever runs the service could read them too. Notes marked “Only for me” never leave the Nook.
- **What a Nook sends** is only what changed since the last exchange, and it gets only the parts of a club that are new.
- **How often:** at most every 30 minutes with the launcher on screen, also while you read, every 5 while something is due, and right after you do something.
- **The server’s copy of a book** is removed 30 days after the club finished it. The copies on the Nooks stay until somebody removes them. When you leave a club or are banned, a book you have opened moves into your library, and copies you never opened are deleted.

* **New accounts** need a code from a member. Each member can have 5 unused codes, and a code works once, for 14 days. An account made at Firebase directly gets nothing.
* **Limits:** 20 tries to sign in and 10 to make an account in a quarter of an hour from one home network, and limits on all other questions too.
* **Books** travel in parts of 8 MB, so a broken transfer goes on where it stopped. The service checks the whole file before others get it.

## Reading together, without an account

- **Read together** on a book’s page invites several people at once. Each decides whether to take the book and to share annotations.
- From then on annotations go around by themselves, also through somebody else, so it is enough that two of you meet now and then.
- The page of the book shows how far everybody is, a reading target, comments, and passages to talk about. Finished books keep their ratings and comments on a shelf, as in a club.
- What others wrote further on than you are stays hidden until you get there.

## The online mailbox

For friends who are never online at the same time, annotations, invitations and books wait at the online service until the other Nooks look. This needs no account.

- Everything is sealed on the Nook (AES-CTR with HMAC). The service sees sizes, times and meaningless names.
- The pass is built into the launcher, so nobody needs an account. The launcher remembers it, because builds from GitHub come without. With another pass, every Nook needs a new build from Dan’s computer.
- **Somebody far away:** “Write an invitation” on the web page makes a text to send to one person. It works once, for 14 days, for whoever uses it first.
- There is one page for each member and each book read together. A book goes in only when somebody asks for it or was invited to read it.
- Turn it off in Settings, under Book club.

| Limit | Value |
| --- | --- |
| How often a Nook looks | At most every 30 minutes with the launcher on screen, also while you read; 1 minute after something others wait for |
| Books are cleared after | 30 days |
| Pages are cleared after | 365 days without news; the Nook renews its own after 300 |
| Largest book | 31 MB. A function can’t take more; club books go another way and may have 100 MB |
| Largest room | 300 MB |
| Rooms in one question | 40 |

The mailbox is part of the function in `service/`, at the same address as the clubs.

## Web access

- A web page for your own Wi-Fi: add, download, rename and delete books, and edit notes, marks, shelves and tags. It is plain HTTP, so others on the same network could read along.
- It runs on port 8080, or up to 8089, and turns off after 15 minutes without use, or 5, 30 or 60.
- A browser can be limited to adding books and taking copies. The Nook itself refuses the rest (`Allowed`), and the page leaves it out.
- The four-digit code is new each time. Five wrong ones bring another code, twenty turn web access off.
- Uploads are written beside the library first and renamed when they are whole and readable.

## When Wi-Fi is turned on

- The launcher can then look at once for updates, in the Book club (clubs online, mailbox and Nooks nearby) and on the pages you follow in catalogs. Each is a choice under “Wi-Fi and web access”, off at first. The usual pauses between two looks don’t count here; what is turned off in the Book club stays off.
- Only the first connection after Wi-Fi was off counts (`FirstConnection`). When the connection drops or the Nook sleeps, Wi-Fi stays turned on, so coming back sets nothing off.
- It listens only while the launcher is on screen, also in a book. If you turn Wi-Fi on in another app, it looks when you come back. That Wi-Fi was off is remembered when the launcher closes; Wi-Fi turned off and on again in another app goes unnoticed.

## Status bar app

- A separate system app that owns the real status bar, so it also shows over other apps. The stock bar is a service of `com.nook.partner`, which is only disabled.
- It shows the time, or the day and the time. Settings of the launcher that it follows are in Android’s system settings.
- A tap opens the quick settings. Holding the Nook button switches the light, through `LightActivity` in this app.
- It also ends the boot logo and prepares the next lock screen picture after each wake.
- `tools/install-bar.sh` installs it, `tools/remove-bar.sh` goes back to the stock bar. Both restart the Nook.

## Lock screen

- It shows either the pictures in the `Lock screens` folder in turn, by name, a new one each time or each day, or the cover of the current book, in 16 grays.
- Any size works; 1072 × 1448 fits exactly. If the folder is missing, it is created with the 8 stock pictures.
- At 5% battery or less the stock low-battery picture shows instead.

## Backup

`Nook Launcher/Notes and marks.json` on the storage is written after each change. It holds what can’t be rebuilt: notes, marks, shelves, tags and what the reader keeps. A launcher that starts without data reads it back once.

- “Settings and feeds too” adds the settings, catalogs, the pages you follow in them, and feeds. It is off at first. The file lies open on the storage, so only the settings named in `SettingsCopy` go in, and catalogs without their logins. Accounts, members and keys never do.
- Settings come back only by hand, with “Restore from the backup”. Until then a new launcher keeps what it found in the file. Restoring adds the notes, catalogs, followed pages and feeds that are missing, and takes the settings of the file.
- Saved articles are not in it.

## Updates

The launcher and the status bar app update themselves over Wi-Fi, from the releases of the public repository [dankrause/ereader](https://github.com/dankrause/ereader).

- GitHub tests, builds and signs both apps for each tag. A release holds the two APKs and `update.json`: versions, sizes, checksums and what is new.
- The launcher looks at most once a day while it is on screen, or when you tap “Look now”. A dot on the settings icon shows that there is something new. The daily look can be turned off. It can also look when Wi-Fi is turned on.
- Nothing is downloaded or installed before you tap Install. A broken download goes on where it stopped.
- Before anything is installed, checksum, package, version and signature must be right. Only a file signed with our key passes.
- A new launcher goes through Android’s own installer, without root: tap Install there, then Open. It needs “Unknown sources” in Android’s security settings; the Updates page says so when it is off. Only a new status bar app needs root, because it goes into the system folder, and the Nook restarts. When both are new, the launcher comes first and the status bar is offered after it.
- Builds from GitHub know the online service, so clubs work with them. They don’t have the pass of the mailbox: the launcher remembers it from the last build that had it.

## Decided

- With the light and Wi-Fi off, our apps use no extra power.
- EPUB files are never changed. Shelves, tags and notes are kept beside them.
- No popups or bottom sheets. The first mockups had them, with oversized controls, and were rejected.
- Home gives about 60% of the page to “Reading now”, with a big cover. “Up next” is one lighter row without paging.
- The book button is larger than the others, in a circle that rises above the toolbar and runs off the edge of the screen.
- Settings headings are plain bold, not cursive, and Settings use two columns.
- All settings are in one place. Catalogs, Wikipedia, Feeds, Book club and the reader lead to their page there, and its arrow leads back to where you came from. No settings page has only one item.
- Letter groups, instead of an A to Z page or all 26 letters.
- The status bar has no settings or light icon. A tap opens the quick settings.
- The lock screen shows pictures from a folder, or the current book’s cover.
- The reader doesn’t have too many settings. More of them are in Settings, under Reading.
- The web page has a modern Android look, not the launcher’s.
- The online mailbox runs in Dan’s Firebase project, so that friends need no account of their own.
- Books open only in our own reader. The switch to the stock one went in version 0.57.

## Open

Ideas with no code, and what still has to be tried. What gets built moves up into the sections above.

### Features

| Area | What is missing | Notes |
| --- | --- | --- |
| Settings | Our own list of Wi-Fi networks | “Choose network” opens the stock page today |
| Settings | Library folders and text size of the launcher |  |
| Lock screen | Passcode | The stock status bar used to show it; ours doesn’t |
| Home | Opening other apps, and shortcuts to clear the screen or sleep |  |
| System | A page for “Connected to computer” | Today only the Library says that the storage is in use |
| Library | Genres, and filtering by two shelves or tags at once | Shelves and tags may be enough |
| Catalogs | Marking new volumes of a series you own |  |
| Catalogs | Pages that wait for dropped Wi-Fi, as downloads do |  |
| Reading together | “Sitting in one room” | From the mockups |
| Reader and Book club | Dragging to mark text |  |
| Files | Editing title, authors and series inside an EPUB | Write Calibre’s and EPUB 3’s series fields together |
| Files | Sync with a server over WebDAV | Needs a server and handling of conflicts. Web access and catalogs cover most of it |

### Built, but not tried for real

- [ ] The online clubs on a real Nook. So far emulated Nooks, and a test program with the real service.
- [ ] Sharing nearby and reading together between two real Nooks. So far one Nook and an emulator.
- [ ] Battery use over days of reading, and with Book club members connected. Since 2.1 the Book club also goes on while you read. The night before 1.0 measured only a sleeping Nook.
- [ ] A catalog with a login, and a real Calibre server.
- [ ] Following pages of catalogs, and leaving out links that lead to none: tried in an emulator with the four built-in catalogs on 2026-12-28, not yet on the Nook.
- [ ] `tools/remove-bar.sh`, the way back to the stock status bar.
- [ ] The web page in browsers other than Chrome.
- [ ] Feeds on a real Nook: speed, memory with long pages, ghosting. So far an emulator with real websites.

### Questions

- Could the stock reader be disabled? Nothing of ours needs it running any more, only its app file for the fonts. It causes all the timed wakes of a night.
- Should a new edition of a book, with another identifier, take over its notes and tags?
