# How the launcher looks

How the launcher looks on the Nook’s e-ink screen, and how its web page looks everywhere else. When a rule here and an approved screen disagree, the screen is right and the rule changes.

## Where it's seen

A 6" e-ink screen held in the hand, 536 × 724 dp, touched with a finger, with one hardware button. The web page is seen
on phones and computers.

## Principles

Every change on screen is visible work. Change as little as possible, in one go, and leave the rest alone.

- **Paper, not a phone.** Pages turn. Nothing scrolls, slides, fades, pops up or blinks.
- **Show it on the page.** Controls sit where they are used, and their labels say what is on. No menus, bottom sheets or dialogs.
- **Fit more, but keep it readable.** Small targets and margins are deliberate. Text is never what gets squeezed.
- **Same thing, same place, same look.** The status bar, title, page links and toolbar never move.

## What the e-ink screen asks for

| Rule | Because | In the code |
| --- | --- | --- |
| Blank an area before drawing a new page in it | Black going straight to gray leaves the old text showing through | `MainActivity.change` |
| Turn a page of text without the blank step | Black text on white in place of other text leaves next to nothing. Pages with pictures still blank first. The update is sent 0.15 to 0.4 s after a tap; the Nook’s own reader takes 0.35 to 0.9 s | `MainActivity.turnPage` |
| Flash the whole screen every 20 page changes (adjustable) | It clears what little ghosting is left. A flash always covers the whole panel | `change` does it |
| Change two areas that are apart in separate updates, 250 ms apart | Everything changed in one frame becomes one rectangle around all of it | `View.nextUpdate` |
| Use the fast mode only for a control that swaps pure black and white in a fixed rectangle | It has no grays, and ghosts anywhere else | `ui/Swap.kt` |
| Redraw only when the content is different | Setting the same text again still costs an update | `TextView.update` |
| No large dark areas; use outlines | Dark fills ghost the most |  |
| Load covers and data first, then draw once | A page that fills up piece by piece flickers | `Screen.covers` |
| Progress in words or numbers, at most every 2.5 s | A moving bar or spinner never lets the screen rest | `Downloads` |

## Layout

The screen is 536 × 724 dp at 300 pixels per inch, always upright. A dp is 2 pixels, about 0.17 mm.

| Part | Size in dp |
| --- | --- |
| Margin at the left and right | 24 (`PAGE`) |
| Status bar | 32 high |
| Title | 8 above, 54 high; controls at the right |
| Gray line below a title | 20 (`SUBTITLE`) |
| Anything you tap | at least 32 high (`TARGET`) |
| Fields, and the buttons a page is there for | 36 (`ACTION`) |
| Page links | 32, with 12 below |
| Settings | two columns, 32 between; 8 between items, 30 above a heading. One column where a page has a list or long explanations |
| Quick settings | 24 above and below, 40 at the sides, lines 8 apart |
| Toolbar | Three icons on each side of the book button, which is a circle of 68, 8 above the bar and 8 off the bottom edge. The circle is in the middle of the screen. From the end of the bar to the circle’s edge, the centers of the icons are 58.5 apart (`Spread`) |

- 32 dp is 5.4 mm. Android recommends 48 dp and WCAG 2.2 asks for at least 24. Dan chose 32, because it fits more on a page.
- Reach makes up for small targets. A whole row reacts, the space between two tabs belongs to one of them, and the margin belongs to what is beside it (`MarginReach`). The back arrow reacts on 54 × 62, from the edge of the screen to the title.
- Lists hold a fixed number of rows. If a control such as the letter groups comes or goes, the rows shrink a little so that the number stays the same.
- Reserve the space of hidden things, such as Previous on the first page, so that nothing moves when they appear.
- Thin black lines (1 dp) separate rows. No cards, shadows or shaded bands.

## Type

Ten sizes, named in `ui/Views.kt` as `Type`, and none in between. Roboto in regular and bold; Meow Script for headings. No italics. Text in a book is the exception, because there the font and size are your choice.

| Name | sp | Name | sp |
| --- | --- | --- | --- |
| `TINY` | 10.5 | `ROW` | 16.5 |
| `SMALL` | 12.5 | `LARGE` | 21 |
| `LABEL` | 13 | `BOOK` | 23 |
| `TEXT` | 14 | `SECTION` | 32 |
| `MEDIUM` | 15 | `TITLE` | 45 |

- Cursive is for page titles and headings of content: Up next, About, My note, Versions. Settings headings are plain bold, because they label controls.
- Bold marks what you tap or look for: names in a list, links, buttons. Filters and sorting are regular, so they stay behind the main tabs.
- People don’t know what a launcher is. Say “this version”, “the Nook” or what it does; only the name Nook Launcher stays.
- Cut long text at the end of a whole line, with “…”.
- Beside a cover, the buttons always have their place. When the texts above them are too tall together, the least important give up lines first, subjects before all others (`FittedColumn`).

## Grays

The panel shows 16 grays, all multiples of #111111. The launcher uses four, and covers are dithered to all 16.

| Name | Value | For |
| --- | --- | --- |
| `BLACK` | #000000 | Text, lines, icons, what is on |
| `GREY` | #333333 | Text that matters less, and cursive headings below the title. Contrast 12.6 to 1 |
| `DIM` | #AAAAAA | An icon, or the part of one, that is off. Never text |
| `WHITE` | #FFFFFF | Every background |

Gray never carries a meaning alone: the battery and the Wi-Fi also say it with their number of black blocks.

## Controls

Use these before drawing a new one. Black means on or chosen, everywhere.

| Control | In the code | Use it for |
| --- | --- | --- |
| Button | `button` | Does something and stays on the page |
| Main button | `mainButton` | What you most likely want. One on a page, 36 dp, thicker border |
| Two taps | `confirmButton` | What can’t be undone, or restarts the Nook. The words change; no dialog |
| Link | `link` | With “›” it opens another page. Without it, it acts here |
| Choice | `SwapGroup` | Every option shows, so you see what is on |
| Off and On | `OnOff`, `offOn` | A setting; `offOn` has a line that explains it. A tap on either word switches |
| Toggle | `SwapToggle` | A mark on a book: finished, a tag, chosen in a list |
| Tabs | `Tabs` | What the page lists. The line moves at once, the list follows |
| Stepper | `Stepper` | In place of a slider. The light goes to the next multiple of 5% (`LightStepper`) |
| Field | `field` | The cursor doesn’t blink. Search starts on request, not while typing |

- A tap shows its result at once in the control itself, in the fast mode. Slower work follows.
- Changes in Settings apply at once. A page with fields has Save. Notes, shelves and ticks are saved when you leave.
- Exceptions to 32 dp: “Library” in the status bar over other apps is 28. A tick box is 28 and a version’s square 18, but their whole row reacts.

## Icons and marks

- Icons are outlines on a 24 grid with lines of 1.6 (1.9 in the status bar) and round ends. Sources are in `docs/icons/`.
- The Wi-Fi and the battery in the status bar are built from the same blocks, both 14 high. Without a connection the Wi-Fi is gray with a small x in its free corner, never a slash.
- Only the toolbar, the status bar, the grid and list switch and the delete key of the number pad have icons without a word. A new icon needs one beside it.
- The bookmark is a black ribbon of 16 × 25 at the top right of a page. A tap on it removes it.
- The badge is a black dot of 9 dp with a white ring on a toolbar icon (`Toolbar.badges`). It says that something is there, never how much. Only Feeds, Book club and Settings have one: Feeds for new articles when it looks by itself, Settings for a new version.
- What you marked in a book has a solid line; what only others marked has a dotted one. A box in the margin has the first letter of who wrote a note, two letters when names begin alike, or the number of notes.
- A passage several people marked appears once, with a name in front of each note. Yours says “You”.

## Pages

- **Order:** title, an optional gray line, tabs, content, page links. The toolbar stays below.
- **Back** is the arrow beside the title. Pages the toolbar opens have none.
- **Lists** turn with Previous and Next or a swipe. In alphabetical order, from 3 pages up, letter groups jump to a part.
- **Articles** in a list are bold until you have read them.
- **Rows** have a bold name, a gray detail below, and at the end “›” for a list inside or “•••” for details when a tap does something else.
- **Settings** open from a page with “Settings ›” beside its title, and the toolbar keeps its mark there. An explanation is gray, below the name.
- **Covers** open the book; the title below opens its details.
- **Empty pages** say so in a sentence, and offer the next step if there is one.
- **Loading:** stay on the current page and say so in its gray line. Open the new page when it is complete.
- **The reader’s page** has the whole screen, with the chapter and page number in gray below, unless you want less. The controls lie over it, so the page never moves for them.
- **Panels** over a page are white, with one line towards the page. A tap on the page closes them. Only what follows the end of an article stays: it comes by itself when there is room below the text, otherwise with the next page turn.
- **Quick settings** hold the light, Wi-Fi and web access, and nothing else. While web access has a QR code to scan, its line has the link “QR code ›” to that page, and the address reacts too. They go white before they close, because covers may be below.
- **Problems** show where they happened, in words, or on a page of their own when there is no such place.

## Words

- Plain English in sentence case: “Set date and time”.
- Buttons start with a verb and name the thing: “Look for new books”. One word is enough when the page makes it clear: “Read”.
- Say “the Nook”, not “the device”. Speak to the reader as “you”.
- Problems say what happened and what helps: “The connection broke off. Try again.” No codes, unless there is nothing better.
- Warn beside the control when it costs something: “(restarts)”, “which uses the battery”.
- Real quotes and apostrophes. An ellipsis (…) while something is going on. Short notes have no period; full sentences do.

## The web page

It runs on phones and computers, so none of the e-ink rules apply. Dan asked for a modern Android look that doesn’t copy the launcher.

| Color token | For |
| --- | --- |
| `--pri` | Main buttons, what is chosen |
| `--pc` | Add books, the selection bar |
| `--sc` | Ordinary buttons |
| `--am` | Reading, and what needs attention |
| `--ec` | Delete and problems |
| `--bg`, `--c1`, `--c2` | The page, and the surfaces on it |

- Colors come only from the tokens at the top of `app.css`, each with a light and a dark value. Text keeps at least 4.5 to 1 in both.
- Type is 12.5, 13.5, 15, 16, 20, 24, 28, 34 and 44 px. Fields are 16, or phones zoom in.
- Targets are 48 px, main ones 56. Checkboxes in the wide table are smaller, for a mouse.
- Buttons are fully round, surfaces 20 to 28 px, covers 10 to 18. Shadows only on what floats.
- From 840 px the menu is at the side, books are a table, and details stand beside the list.
- No animation, so the page stays small for the Nook to send.
- What sits at the bottom keeps a fixed 16 px below it **(tested)**. Phones change their safe area while you scroll, and the icons slid up with it.
- Dialogs, toasts and scrolling are fine here. Deleting asks first, and says it can’t be undone.
- Same words as the launcher for the same things: shelf, tag, finished.

## Floor

On the Nook: text that matters less keeps at least 5.7 to 1 against white, and anything you tap is at least 32 dp high.
On the web page: at least 4.5 to 1, and targets of 48 px.

## Exceptions

- Touch targets are 32 dp, under Android's 48. See Layout.
- Three smaller ones are listed under Controls. Books are set in the reader's own choice of font and size.

## Checking it

`GuidelinesTest` **(tested)** checks sizes, grays, popups, scrolling, animation, apostrophes, and the web page's tokens and bottom bars.
Ghosting shows only on the real Nook.

## Checklist for a new screen

1. Is every size, gray and control from this file? If not, does this file need it, or the screen?
2. Does everything you tap reach 32 dp?
3. Count the updates of a tap. Is each one needed, and are areas that are apart separated?
4. Does anything move that didn’t change?
5. Try it with no books, one book, many pages, very long names and no Wi-Fi.
6. Look at it on the real Nook. The emulator shows layout, not ghosting.

## Sources

There is no official Android guide for e-ink, so the display rules come from our own measurements (see `NOOK.md`). These were read in summary for comparison: [WCAG 2.2, target size](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html), Android’s advice on touch targets and contrast, and notes on e-ink by Onyx, Microchip and Readwise.
