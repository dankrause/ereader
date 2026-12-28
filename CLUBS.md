# Club rules

The rules of online clubs, as `service/` and the launcher follow them. Compared with the code on December 24, 2026.
How the service works around them, with its limits, is in `ARCHITECTURE.md`.

## 1. Club types

| Type | Name | Who decides |
|---|---|---|
| Leader | **Curated club** | The curator. Proposals are advisory. |
| Democratic | **Round Table club** | Proposals are binding. |

The creator picks the type, name, vote visibility (public or secret) and whether proposals allow comments. Defaults: Round Table, secret votes, comments on.

### Joining
Members join in either of two ways:
- **Friend invite:** pick from your friends list (kept on the server). The friend sees the club name, type, members and current book, then accepts or declines at their next connection.
- **Invite code:** a short code, easy to type on e-ink, for people not on your friends list.

A club has at most 25 members, and a user can be in up to 20. Any member can invite in a Round Table club; in a Curated club, only the curator, unless they allow members to. Codes can be reset or turned off by those who can invite. Blocked users can't send you invites.

Members can leave at any time. Clubs are not publicly discoverable.

### Friends
Friends are added in two ways:
- Manually, by email
- In person, by discovering devices on the same Wi-Fi network

Both need the other person to accept.

### Banning
The curator can ban and un-ban members directly. Members can also propose a ban or un-ban, which is binding in a Round Table club and advisory in a Curated club. A banned user is removed and can't rejoin by invite or code unless un-banned.

## 2. Book lifecycle

`Proposed → Next → Current → Finished`

**File status** is tracked separately, and applies to Next and Current books:

| File status | Meaning |
|---|---|
| Waiting for upload | The file isn't on the server yet |
| Available | Members can download it |
| On this device | This member has a copy |

- A club has at most one **Current** and one **Next** book.
- A winning or curator-chosen book becomes Next. If there is already a Next book, it is replaced.
- **Finish current book** (proposal or curator action) moves Current to Finished and makes Next the Current book.
- If there is no Current book, the Next book becomes Current immediately. It can be opened once the member has the file.
- A Next book downloads when available but stays locked in the club until it is Current. A copy already in a member's library opens as normal.

## 3. Proposals

### 3.1 Next book (primary action)

Proposing the next book opens a two-stage round.

**Stage 1: Nominations**
1. A member picks a book from their library. Cover, description and metadata are uploaded.
2. They can include their existing book note, edit it, or write a new one. Notes are never shared without a preview, since they may be private.
3. Every other member must **add a book** or **pass**.
4. Stage closes when everyone has responded or the deadline passes. No response counts as a pass. Default: 7 days, for nominating and again for voting. The proposer or curator can change these, from 1 to 60 days.

**Stage 2: Ranked choice vote**
- Members rank the nominees. Partial rankings are allowed.
- The lowest choice is eliminated each round, and its votes move to the next preference, until one book has a majority of the remaining ballots.
- A tie for last place is broken by earlier-round totals. If still tied, all tied books are eliminated, unless that would leave none. A final tie fails the proposal.
- If only one book was nominated, hold a yes/no vote.
- If there is already a Next book, it appears on the ballot automatically, so replacing it means beating it.
- A finished book can be nominated again. The proposal says when the club read it.
- Only one book round can be open at a time.
- However few vote, the result counts.

### 3.2 Other proposals (kept out of the way)

| Proposal | Effect if passed |
|---|---|
| Finish current book | Finishes it and makes Next the Current book, if there is one |
| Set reading target | Sets or changes the finish date or weekly goal |
| Vote visibility | Public or secret |
| Comments on proposals | Allowed or not |
| Make [member] curator | Becomes a Curated club under that member |
| Ban a member | Removes them from the club |
| Un-ban a user (listed only if someone is banned) | Lets them rejoin |
| Become Round Table | Removes the curator (advisory only: the curator decides whether to do it) |

- One change per proposal. It is open for 7 days, or until everyone has voted, and whoever made it can take it back.
- The member facing a ban can't vote on it, and the curator can't be banned.
- Majority wins. A tie fails and keeps the status quo.
- "Majority" means of votes cast. Require at least half of members to vote.
- A nominated curator must accept before the vote opens, within 7 days.
- Changing visibility applies only to future proposals. Secret votes are never revealed later, and are not stored at all once a proposal is closed.
- No duplicate open proposals of the same kind, except ban and un-ban of different users.

### 3.3 Comments
When enabled, each proposal has a short, flat comment list. Turning comments off hides the input, but keeps old comments readable.

## 4. Curated clubs

- The curator can change any setting at any time, including offering the role to another member or switching to Round Table.
- A handoff takes effect only when the chosen member **accepts**. Until then, or if they decline, the curator does not change. This also applies when the curator acts on a proposal. The curator can cancel a pending offer.
- The curator can also directly set the Next book and finish the Current one.
- All proposals, including **Become Round Table**, are labeled **Advisory** and never take effect on their own. The curator decides whether to follow through.
- If the curator leaves or is inactive for 90 days, the club becomes Round Table. Without this, members have no way to replace an absent curator.

## 5. Book files and syncing

### 5.1 Flow
1. A book is selected.
2. The nominator's device uploads the EPUB at its next connection.
3. Members' devices download it at their next connection. Members who already have it skip this.
4. The club copy opens only once the book is Current.

**Stalled uploads:** after 3 days, or at once if the nominator has left the club, ask any other member to upload their copy. The curator can take a Current or Next book out of the club at any time; in a Round Table club any member can, once 3 days have passed without the file.

**Matching:** a member's own copy is found by the book's identifier, or by title and first author. If the file is the very same, it is used without asking; otherwise the member confirms that it is the same book.

### 5.2 Sharing rights
The app detects DRM-protected books and prevents them from being shared. Everything else is up to the user.

## 6. Library and home page requirements
- Club books can be read directly from the club, without being added to the library.
- A member can manually **add to library**, from the club's pages or the book's details, if the book isn't already there.
- A club book shows as **Reading now** on the home page when relevant.
- A setting under “Home and Library”, on by default, adds **Book club** books to the home screen. It can also be turned off for one club. They show up in the **Up next** section, by shifting the **Up next** section header to the right, over the first book that is not a book club book, and adding the **Book club** header over the first book. Four or more book club books mean no up next header.

## 7. Offline behavior
E-readers are often offline, so:
- Votes, nominations and comments queue locally.
- The server's clock sets deadlines. Show "Connect by Friday to count your vote."
- Sync when Wi-Fi is available, without waking the device just for the club.

## 8. Additional features
- **Reading target:** an optional finish date or weekly chapter goal for the Current book. The curator sets it in a Curated club; in a Round Table club it is set by vote.
- **Club shelf:** history of finished books with members' ratings. Rating is optional. Stored notes, comments, annotations - everything that was generated and shared during the club - are attached to this. A new member with the same book can sync them and read the book as though they were in the club at that time, but in read-only mode. Their annotations etc. don't sync.
- **Sit this one out:** skip a book without leaving the club, and without downloading it. The member can still nominate and vote on the next book, and can opt back in at any time. You can sit out the current and/or next book.
- **Existing features:** existing annotation sharing, progress sharing, etc. should function in these clubs.
