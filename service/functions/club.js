/**
 * What happens in a book club. A club is one plain object, and everything here changes that object or shows a part of
 * it: no network, no database, no clock of its own. `index.js` loads and saves it.
 *
 * `now` is the server's time. Deadlines are looked at whenever somebody connects (`settle`), so nothing has to run
 * in between. What has to happen outside of the object goes on the list `club.todo`.
 */
import { majority, ranked } from './vote.js';

export const DAY = 86400000;
export const MOST_MEMBERS = 25;
const VOTE_DAYS = 7;
const STALLED = 3 * DAY;
const ABSENT = 90 * DAY;
/** A finished book can still be fetched for this long. */
const KEEP_FILE = 30 * DAY;
const MOST_COMMENTS = 100;
const MOST_DECIDED = 40;
const MOST_BYTES = 100 << 20;
const PARTS = ['main', 'places', 'decide', 'done'];

/** Something that can't be done, in words for the screen. */
export class Refusal extends Error {}
const refuse = (words) => {
  throw new Refusal(words);
};

// ---------- what comes in ----------

export const line = (text, most) => String(text ?? '').replace(/[\p{Cc}\p{Cf}\s]+/gu, ' ').trim().slice(0, most).trim();
export const lines = (text, most) => String(text ?? '').replace(/[^\P{Cc}\n]+/gu, '').trim().slice(0, most);
const fold = (text) => text.normalize('NFKD').replace(/[^\p{L}\p{N}]+/gu, '').toLowerCase();
const isHash = (text) => /^[0-9a-f]{32}$/.test(text ?? '');

function bookOf(from, id, by, now) {
  const book = {
    id, by, at: now, title: line(from?.title, 300), authors: line(from?.authors, 300), details: line(from?.details, 200), about: lines(from?.about, 4000),
    key: line(from?.key, 300), isbn: String(from?.isbn ?? '').replace(/[^0-9Xx]/g, '').slice(0, 13), hash: from?.hash, size: Math.trunc(Number(from?.size)), pages: Math.trunc(Number(from?.pages)) || 0,
    note: lines(from?.note, 4000),
  };
  if (!book.title || !isHash(book.hash)) refuse('This book can’t be proposed.');
  if (!(book.size > 0) || book.size > MOST_BYTES) refuse('This book is too large to share. The limit is 100 MB.');
  return book;
}

/** The same book, though maybe another edition of the file. */
const isSame = (a, b) => a.hash === b.hash || (a.isbn && a.isbn === b.isbn) || (fold(a.title) === fold(b.title) && fold(a.authors) === fold(b.authors));

function targetOf(from, now) {
  if (from == null) return null;
  if (from.weekly) {
    const weekly = Math.trunc(Number(from.weekly));
    return weekly >= 1 && weekly <= 99 ? { weekly } : refuse('How many chapters a week?');
  }
  const time = /^\d{4}-\d\d-\d\d$/.test(from.date ?? '') ? Date.parse(from.date) : NaN;
  if (!(time > now - 2 * DAY)) refuse('This date has passed.');
  return { date: from.date };
}
const sameTarget = (a, b) => a?.date === b?.date && a?.weekly === b?.weekly;

// ---------- a club ----------

export function begin({ id, name, curated, secret, comments, uid, who, now }) {
  return {
    id, name: line(name, 40) || refuse('Give the club a name first.'), began: now, curator: curated ? uid : null, secret: secret !== false, comments: comments !== false, openInvite: false,
    code: null, offer: null, members: { [uid]: { name: who, since: now, seen: now } }, names: { [uid]: who }, banned: {}, invited: {},
    current: null, next: null, target: null, round: null, proposals: [], decided: [], shelf: [], notes: {},
    rev: 1, revs: Object.fromEntries(PARTS.map((part) => [part, 1])), todo: [],
  };
}

const isIn = (club, uid) => uid in club.members;
export const canInvite = (club, uid) => isIn(club, uid) && (!club.curator || club.curator === uid || club.openInvite);
const count = (club) => Object.keys(club.members).length;

/** Who may put which file into the club's folder; the storage rules look here. */
export function uploads(club) {
  return Object.fromEntries([club.current, club.next].filter((b) => b?.file === 'waiting' && b.to).map((b) => [b.hash, b.to]));
}

/** For somebody who isn't in it yet. */
export function preview(club, by) {
  return {
    club: club.id, name: club.name, curator: club.curator && club.names[club.curator], by: by && club.names[by], people: Object.values(club.members).map((m) => m.name),
    book: club.current && { id: club.current.id, title: club.current.title, authors: club.current.authors }, target: club.target,
  };
}

export function join(club, uid, who, now, code) {
  if (isIn(club, uid)) return;
  if (club.banned[uid]) refuse('You can’t join this club.');
  if (code === undefined ? !club.invited[uid] : !club.code || code !== club.code) refuse(code === undefined ? 'This invitation isn’t there any more.' : 'This code doesn’t work any more.');
  if (count(club) >= MOST_MEMBERS) refuse(`This club is full. ${MOST_MEMBERS} people are the most.`);
  delete club.invited[uid];
  club.members[uid] = { name: who, since: now, seen: now };
  club.names[uid] = who;
}

/** Leaves, or has to. What they shared stays. */
function remove(club, uid, now) {
  delete club.members[uid];
  if (club.round) {
    delete club.round.answers[uid];
    delete club.round.ballots[uid];
  }
  for (const p of club.proposals) delete p.votes[uid];
  for (const p of club.proposals.filter((p) => p.who === uid && p.kind !== 'unban')) close(club, p, now, 'gone');
  if (club.offer?.to === uid) club.offer = null;
  if (club.curator === uid) toRoundTable(club, now, 'left');
  for (const b of [club.current, club.next]) if (b?.file === 'waiting' && b.to === uid) Object.assign(b, { to: null, asks: true });
  if (!count(club)) club.over = true;
}

function toRoundTable(club, now, why) {
  const was = club.curator;
  club.curator = null;
  club.offer = null;
  for (const p of club.proposals.filter((p) => p.kind === 'round')) close(club, p, now, 'gone');
  // Advice nobody can follow any more.
  for (const d of club.decided) {
    delete d.open;
    delete d.pick;
  }
  if (why) decided(club, { id: `${now}-${why}`, kind: why, who: was, at: now });
}

function toCurated(club, uid) {
  club.curator = uid;
  club.offer = null;
}

function decided(club, entry) {
  club.decided.push(entry);
  while (club.decided.length > MOST_DECIDED) {
    const old = club.decided.findIndex((d) => !d.open);
    club.decided.splice(Math.max(0, old), 1);
  }
}

// ---------- its books ----------

const dropFile = (club, book) => {
  if (book && ![club.current, club.next, ...club.shelf].some((b) => b && b.id !== book.id && b.hash === book.hash && b.file)) club.todo.push({ drop: book.hash });
};

function setNext(club, nominee, now, how) {
  const { note, was, isNext, ...book } = nominee;
  const old = club.next;
  const by = isIn(club, book.by);
  club.next = { ...book, note, chosen: now, file: 'waiting', wait: now, to: by ? book.by : null, asks: !by, out: [], ...(how && { how }) };
  dropFile(club, old);
  advance(club, now);
}

/** Without a current book, the next one becomes it. */
function advance(club, now) {
  if (club.current || !club.next) return;
  club.current = { ...club.next, started: now };
  club.next = null;
  club.target = null;
}

function finish(club, now) {
  const book = club.current ?? refuse('There is no current book.');
  const { id, title, authors, details, key, isbn, hash, size, by, note, started, how, file } = book;
  club.todo.push({ archive: id, data: { book: { id, title, authors, by, note }, how: how ?? null, target: club.target, decided: club.decided.filter((d) => d.at >= started && !d.open) } });
  club.shelf.unshift({
    id, title, authors, details, key, isbn, hash, size, by, started, ended: now, ratings: {}, members: Object.keys(club.members),
    file: file === 'there' ? 'there' : null, chosen: Boolean(how),
  });
  endBook(club, now);
}

function endBook(club, now) {
  const { id } = club.current;
  club.current = null;
  club.target = null;
  for (const p of club.proposals.filter((p) => p.book === id)) close(club, p, now, 'gone');
  // Advice about a book that is over.
  for (const d of club.decided) if (d.book === id) delete d.open;
  advance(club, now);
}

/** A book nobody can send. */
function drop(club, id, now) {
  if (club.next?.id === id) {
    const old = club.next;
    club.next = null;
    dropFile(club, old);
  } else if (club.current?.id === id) {
    const old = club.current;
    endBook(club, now);
    dropFile(club, old);
  } else refuse('This book isn’t in the club any more.');
}

// ---------- the next book ----------

function answered(club, uid, from, now, ctx) {
  const book = bookOf(from, ctx.id(), uid, now);
  if (club.current && isSame(club.current, book)) refuse('The club is reading this book now.');
  if (club.next && isSame(club.next, book)) refuse('This is the next book already. It is in the vote by itself.');
  const other = club.round?.books.find((b) => b.by !== uid && isSame(b, book));
  if (other) refuse(`${club.names[other.by]} has added this book already.`);
  const was = club.shelf.find((b) => isSame(b, book));
  if (was) book.was = { id: was.id, ended: was.ended };
  return book;
}

const days = (n) => {
  const d = Math.trunc(Number(n ?? VOTE_DAYS));
  return d >= 1 && d <= 60 ? d : refuse('Between 1 and 60 days.');
};

function openRound(club, uid, a, now, ctx) {
  if (club.round) refuse('A round for the next book is open already. Add your book there.');
  const addDays = days(a.addDays);
  const voteDays = days(a.voteDays);
  const book = answered(club, uid, a.book, now, ctx);
  club.round = { id: ctx.id(), by: uid, at: now, stage: 'add', until: now + addDays * DAY, voteDays, secret: club.secret, books: [book], answers: { [uid]: 'book' }, ballots: {}, comments: [] };
  return book.id;
}

function roundAt(club, stage) {
  const round = club.round;
  if (!round) refuse('This round had ended when your Nook connected.');
  if (round.stage !== stage) refuse(stage === 'add' ? 'The time for adding books had ended when your Nook connected.' : 'The vote hasn’t begun yet.');
  return round;
}

function beginVote(club, now) {
  const { round } = club;
  round.stage = 'vote';
  // From now, because nobody could vote before somebody connected.
  round.until = now + round.voteDays * DAY;
  if (club.next) round.books.push({ ...club.next, isNext: true });
}

function closeRound(club, now) {
  const { round } = club;
  club.round = null;
  const ballots = Object.values(round.ballots);
  let winner;
  let result;
  if (round.books.length === 1) {
    const votes = majority(ballots.map((b) => b.length > 0));
    winner = votes.passed ? round.books[0].id : null;
    result = votes;
  } else {
    ({ winner, ...result } = ranked(round.books.map((b) => b.id), ballots));
  }
  const entry = {
    id: round.id, kind: 'next', by: round.by, at: now, voted: ballots.length, of: count(club), winner, ...result, comments: round.comments,
    books: round.books.map(({ id, title, authors, by, note, was, isNext }) => ({ id, title, authors, by, note, ...(was && { was }), ...(isNext && { isNext }) })),
    ...(!round.secret && { ballots: round.ballots }),
  };
  const pick = round.books.find((b) => b.id === winner);
  // With the book itself, for when the curator follows the advice.
  if (club.curator) Object.assign(entry, { advice: true }, pick && !pick.isNext && { open: true, pick });
  decided(club, entry);
  if (!club.curator && pick && !pick.isNext) setNext(club, pick, now, entry);
}

// ---------- other proposals ----------

const KINDS = {
  finish: (club) => ({ book: (club.current ?? refuse('There is no current book.')).id }),
  target: (club, a, now) => {
    const target = targetOf(a.target, now);
    const book = club.current ?? refuse('There is no current book.');
    if (sameTarget(target, club.target)) refuse('This is the target already.');
    return { target, book: book.id };
  },
  votes: (club, a) => (Boolean(a.secret) === club.secret ? refuse('It is like this already.') : { to: Boolean(a.secret) }),
  comments: (club, a) => (Boolean(a.on) === club.comments ? refuse('It is like this already.') : { on: Boolean(a.on) }),
  curator: (club, a) => {
    if (!isIn(club, a.who)) refuse('This person isn’t in the club any more.');
    return club.curator === a.who ? refuse('This person is the curator already.') : { who: a.who };
  },
  ban: (club, a) => {
    if (!isIn(club, a.who)) refuse('This person isn’t in the club any more.');
    return club.curator === a.who ? refuse('The curator can’t be banned.') : { who: a.who };
  },
  unban: (club, a) => (club.banned[a.who] ? { who: a.who } : refuse('This person isn’t banned.')),
  round: (club) => (club.curator ? {} : refuse('This is a Round Table club already.')),
};

function propose(club, uid, a, now, ctx) {
  if (!Object.hasOwn(KINDS, a.kind)) refuse('This launcher is too old or too new for this.');
  const more = KINDS[a.kind](club, a, now);
  const twice = club.proposals.some((p) => p.kind === a.kind && (!['ban', 'unban'].includes(a.kind) || p.who === more.who));
  if (twice) refuse('There is an open proposal for this already.');
  // Somebody has to want to be curator before anybody votes on it.
  const waits = a.kind === 'curator' && a.who !== uid;
  const p = { id: ctx.id(), kind: a.kind, ...more, by: uid, at: now, until: now + VOTE_DAYS * DAY, state: waits ? 'asked' : 'open', secret: club.secret, votes: {}, comments: [] };
  // Whoever proposes something is for it, and can still change that.
  if (p.who !== uid || p.kind !== 'ban') p.votes[uid] = true;
  club.proposals.push(p);
  return p.id;
}

const canVote = (p, uid) => p.kind !== 'ban' || p.who !== uid;
const open = (club, id) => club.proposals.find((p) => p.id === id) ?? refuse('This vote had ended when your Nook connected.');

/** Without [why], the votes decide. */
function close(club, p, now, why) {
  club.proposals = club.proposals.filter((other) => other !== p);
  const { id, kind, by, who, book, target, to, on, comments } = p;
  const entry = { id, kind, by, at: now, comments, ...(who && { who, name: club.names[who] }), ...(book && { book }), ...(kind === 'target' && { target }), ...(kind === 'votes' && { secret: to }), ...(kind === 'comments' && { on }) };
  if (why) return decided(club, { ...entry, why });
  const all = Object.values(p.votes);
  const { yes, no, passed } = majority(all);
  const enough = all.length * 2 >= count(club);
  Object.assign(entry, { yes, no, voted: all.length, of: count(club), passed: passed && enough, ...(!enough && { why: 'few' }) }, !p.secret && { votes: p.votes });
  if (club.curator) Object.assign(entry, { advice: true, open: true });
  decided(club, entry);
  if (!club.curator && entry.passed) enact(club, entry, now);
}

/** Does what was proposed: because it won, or because the curator wants it. */
function enact(club, p, now) {
  switch (p.kind) {
    case 'next': return setNext(club, p.pick, now, (({ pick, open: _, ...how }) => how)(p));
    case 'finish': return finish(club, now);
    case 'target': club.target = p.target; return undefined;
    case 'votes': club.secret = p.secret; return undefined;
    case 'comments': club.comments = p.on; return undefined;
    // They agreed before the vote began.
    case 'curator': return isIn(club, p.who) ? toCurated(club, p.who) : undefined;
    case 'ban': return ban(club, p.who, now);
    case 'unban': delete club.banned[p.who]; return undefined;
    case 'round': return toRoundTable(club, now);
    default: return undefined;
  }
}

function ban(club, who, now) {
  if (!isIn(club, who)) return;
  if (club.curator === who) refuse('The curator can’t be banned.');
  club.banned[who] = { name: club.names[who], at: now };
  delete club.invited[who];
  remove(club, who, now);
}

// ---------- time ----------

/** Everything that is due. */
export function settle(club, now) {
  const { round } = club;
  const all = Object.keys(club.members);
  if (round?.stage === 'add' && (now >= round.until || all.every((uid) => round.answers[uid]))) beginVote(club, now);
  else if (round?.stage === 'vote' && (now >= round.until || all.every((uid) => round.ballots[uid]))) closeRound(club, now);
  for (const p of [...club.proposals]) {
    if (!club.proposals.includes(p)) continue;
    if (p.state === 'asked') {
      if (now >= p.until) close(club, p, now, 'unanswered');
    } else if (now >= p.until || all.every((uid) => uid in p.votes || !canVote(p, uid))) close(club, p, now);
  }
  if (club.curator && now - club.members[club.curator].seen > ABSENT) toRoundTable(club, now, 'absent');
  for (const b of [club.current, club.next]) if (b?.file === 'waiting' && !b.asks && now - b.wait > STALLED) b.asks = true;
  for (const b of club.shelf) {
    if (b.file && now - b.ended > KEEP_FILE) {
      b.file = null;
      dropFile(club, b);
    }
  }
}

// ---------- what members do ----------

const forCurator = (club, uid) => club.curator === uid || refuse('Only the curator can do this.');

const ACTS = {
  leave: (club, uid, a, now) => remove(club, uid, now),

  // the next book
  round: openRound,
  add: (club, uid, a, now, ctx) => {
    const round = roundAt(club, 'add');
    const book = answered(club, uid, a.book, now, ctx);
    round.books = [...round.books.filter((b) => b.by !== uid), book];
    round.answers[uid] = 'book';
    return book.id;
  },
  pass: (club, uid) => {
    const round = roundAt(club, 'add');
    // Whoever added a book has answered.
    round.answers[uid] ??= 'pass';
  },
  rank: (club, uid, a) => {
    const round = roundAt(club, 'vote');
    const names = round.books.map((b) => b.id);
    round.ballots[uid] = [...new Set(Array.isArray(a.books) ? a.books : [])].filter((id) => names.includes(id));
  },
  until: (club, uid, a, now) => {
    const { round } = club;
    if (!round || (uid !== round.by && uid !== club.curator)) refuse('Only the person who began this round can change its time.');
    if (a.days !== undefined) round.until = now + days(a.days) * DAY;
    if (a.voteDays !== undefined) round.voteDays = days(a.voteDays);
  },

  // other proposals
  propose,
  vote: (club, uid, a) => {
    const p = open(club, a.id);
    if (p.state !== 'open') refuse('The vote hasn’t begun yet.');
    if (!canVote(p, uid)) refuse('You can’t vote on your own ban.');
    p.votes[uid] = Boolean(a.yes);
  },
  withdraw: (club, uid, a, now) => {
    const p = open(club, a.id);
    if (p.by !== uid) refuse('Only the person who proposed this can take it back.');
    close(club, p, now, 'withdrawn');
  },
  say: (club, uid, a, now, ctx) => {
    if (!club.comments) refuse('Comments are turned off in this club.');
    const on = club.round?.id === a.on ? club.round : open(club, a.on);
    const text = lines(a.text, 500) || refuse('Write something first.');
    if (on.comments.length >= MOST_COMMENTS) refuse('There is no room for more comments here.');
    on.comments.push({ id: ctx.id(), by: uid, at: now, text });
  },
  unsay: (club, uid, a) => {
    const on = club.round?.id === a.on ? club.round : open(club, a.on);
    on.comments = on.comments.filter((c) => c.id !== a.id || c.by !== uid);
  },
  /** Would you be curator? For a proposal, or for the curator's own offer. */
  accept: (club, uid, a, now) => {
    if (a.id === undefined) {
      if (club.offer?.to !== uid) refuse('This offer isn’t there any more.');
      if (a.yes) toCurated(club, uid);
      else club.offer = null;
      return;
    }
    const p = open(club, a.id);
    if (p.who !== uid || p.state !== 'asked') refuse('This question has been answered.');
    if (!a.yes) return close(club, p, now, 'declined');
    Object.assign(p, { state: 'open', until: now + VOTE_DAYS * DAY });
    p.votes[uid] ??= true;
  },

  // the curator
  set: (club, uid, a) => {
    forCurator(club, uid);
    if (a.name !== undefined) club.name = line(a.name, 40) || club.name;
    for (const name of ['secret', 'comments', 'openInvite']) if (a[name] !== undefined) club[name] = Boolean(a[name]);
  },
  target: (club, uid, a, now) => {
    forCurator(club, uid);
    if (!club.current) refuse('There is no current book.');
    club.target = targetOf(a.target, now);
  },
  next: (club, uid, a, now, ctx) => {
    forCurator(club, uid);
    const book = answered({ ...club, round: null }, uid, a.book, now, ctx);
    setNext(club, book, now);
    return book.id;
  },
  finish: (club, uid, a, now) => {
    forCurator(club, uid);
    if (club.current?.id !== a.book) refuse('The club reads another book by now.');
    finish(club, now);
  },
  ban: (club, uid, a, now) => {
    forCurator(club, uid);
    ban(club, a.who, now);
  },
  unban: (club, uid, a) => {
    forCurator(club, uid);
    delete club.banned[a.who];
  },
  offer: (club, uid, a, now) => {
    forCurator(club, uid);
    if (a.who == null) club.offer = null;
    else if (!isIn(club, a.who) || a.who === uid) refuse('This person isn’t in the club any more.');
    else club.offer = { to: a.who, at: now };
  },
  roundtable: (club, uid, a, now) => {
    forCurator(club, uid);
    toRoundTable(club, now);
  },
  /** Does what was advised, or puts the advice aside. */
  follow: (club, uid, a, now) => {
    forCurator(club, uid);
    let p = club.decided.find((d) => d.id === a.id && d.open);
    if (!p) {
      const asked = open(club, a.id);
      if (asked.state === 'asked' && a.yes) {
        // Nobody becomes curator without having agreed.
        close(club, asked, now, 'followed');
        club.offer = { to: asked.who, at: now };
        return;
      }
      close(club, asked, now);
      p = club.decided.find((d) => d.id === a.id);
    }
    delete p.open;
    p.followed = Boolean(a.yes);
    if (a.yes) enact(club, p, now);
    delete p.pick;
  },

  // files and reading
  /** Has the file, and wants to send it. */
  supply: (club, uid, a) => {
    const book = [club.current, club.next].find((b) => b?.id === a.book) ?? refuse('This book isn’t in the club any more.');
    if (book.file !== 'waiting' || (!book.asks && book.to !== uid && book.by !== uid)) return false;
    const size = Math.trunc(Number(a.size));
    if (!isHash(a.hash) || !(size > 0) || size > MOST_BYTES) refuse('This file can’t be sent.');
    Object.assign(book, { hash: a.hash, size, to: uid });
    return true;
  },
  /** The file has arrived; `ctx.file` is what the storage says about it. */
  sent: (club, uid, a, now, ctx) => {
    const book = [club.current, club.next].find((b) => b?.id === a.book) ?? refuse('This book isn’t in the club any more.');
    if (book.file === 'there') return;
    if (ctx.file?.md5 !== book.hash) refuse('The file didn’t arrive in one piece.');
    Object.assign(book, { file: 'there', asks: false, size: ctx.file.size });
  },
  drop: (club, uid, a, now) => {
    const book = [club.current, club.next].find((b) => b?.id === a.book) ?? refuse('This book isn’t in the club any more.');
    // Without a curator, only a book that nobody could send for days.
    if (club.curator !== uid && (club.curator || !book.asks || now - book.wait <= STALLED)) refuse(club.curator ? 'Only the curator can do this.' : 'The file may still come.');
    drop(club, a.book, now);
  },
  sit: (club, uid, a) => {
    const book = [club.current, club.next].find((b) => b?.id === a.book) ?? refuse('This book isn’t in the club any more.');
    book.out = [...book.out.filter((who) => who !== uid), ...(a.out ? [uid] : [])];
  },
  place: (club, uid, a) => {
    if (club.current?.id !== a.book) return;
    const num = (n, most) => Math.min(most, Math.max(0, Math.trunc(Number(n)) || 0));
    club.members[uid].place = { book: a.book, page: num(a.page, 1e6), pages: num(a.pages, 1e6), heading: line(a.heading, 120), ...(a.done && { done: true }) };
  },
  rate: (club, uid, a) => {
    const book = club.shelf.find((b) => b.id === a.book) ?? refuse('This book isn’t on the club shelf.');
    if (!book.members.includes(uid)) refuse('You weren’t in the club then.');
    const stars = Math.trunc(Number(a.stars));
    if (stars >= 1 && stars <= 5) book.ratings[uid] = stars;
    else delete book.ratings[uid];
  },
  code: (club, uid, a, now, ctx) => {
    if (!canInvite(club, uid)) refuse('Only the curator can invite people to this club.');
    club.code = a.on ? ctx.code() : null;
    return club.code;
  },
};

export const isAct = (name) => Object.hasOwn(ACTS, name);

/** Whether somebody may still add annotations to a book: also to a finished one, if they were there for it. */
export function mayWrite(club, uid, book) {
  return isIn(club, uid) && ([club.current?.id, club.next?.id].includes(book) || Boolean(club.shelf.find((b) => b.id === book)?.members.includes(uid)));
}

/** One thing a member does. Returns what they need to know about it. */
export function act(club, uid, a, now, ctx) {
  settle(club, now);
  if (!isIn(club, uid)) refuse('You aren’t in this club any more.');
  const result = ACTS[a.do](club, uid, a, now, ctx);
  if (!club.over) settle(club, now);
  return result;
}

/** Somebody connected. Not worth writing down every time. */
export function here(club, uid, now) {
  const me = club.members[uid];
  if (me && now - me.seen > DAY / 2) me.seen = now;
}

// ---------- what members see ----------

const light = (book) => {
  if (!book) return null;
  const { how, ...rest } = book;
  return rest;
};

/** The parts of a club, before anything is left out of them. */
const RAW = {
  main: (c) => [c.name, c.curator, c.secret, c.comments, c.openInvite, c.code, c.offer, c.names, Object.entries(c.members).map(([uid, m]) => [uid, m.name, m.since]), c.banned, c.invited, c.current, c.next, c.target],
  places: (c) => [Object.entries(c.members).map(([uid, m]) => [uid, m.place, m.seen]), c.current && c.notes[c.current.id]],
  decide: (c) => [c.round, c.proposals],
  done: (c) => [c.decided, c.shelf, c.shelf.map((b) => c.notes[b.id])],
};

/** Changes a club, and gives every part that is different now the next number. */
export function change(club, how) {
  const before = PARTS.map((part) => JSON.stringify(RAW[part](club)));
  const notes = JSON.stringify(club.notes);
  const result = how();
  const now = PARTS.filter((part, i) => JSON.stringify(RAW[part](club)) !== before[i]);
  if (now.length || JSON.stringify(club.notes) !== notes) club.rev++;
  for (const part of now) club.revs[part] = club.rev;
  return result;
}

function shownRound(round, uid) {
  if (!round) return null;
  const { ballots, ...rest } = round;
  return { ...rest, voted: Object.keys(ballots), mine: ballots[uid] ?? null, ...(!round.secret && { ballots }) };
}

function shownProposal(p, uid) {
  const { votes, ...rest } = p;
  return { ...rest, voted: Object.keys(votes), mine: votes[uid] ?? null, ...(!p.secret && { votes }) };
}

const VIEWS = {
  main: (c, uid) => ({
    name: c.name, began: c.began, curator: c.curator, secret: c.secret, comments: c.comments, openInvite: c.openInvite, code: canInvite(c, uid) ? c.code : null, offer: c.offer, names: c.names,
    members: Object.entries(c.members).map(([id, m]) => ({ id, name: m.name, since: m.since })), banned: c.banned, invited: c.invited, current: light(c.current), next: light(c.next), target: c.target,
  }),
  places: (c) => Object.fromEntries(Object.entries(c.members).map(([id, m]) => [id, { seen: m.seen, place: m.place?.book === c.current?.id ? m.place : undefined, marks: c.notes[c.current?.id]?.[id]?.n ?? 0 }])),
  decide: (c, uid) => ({ round: shownRound(c.round, uid), proposals: c.proposals.map((p) => shownProposal(p, uid)) }),
  done: (c) => ({
    decided: c.decided.map(({ pick, ...d }) => d),
    shelf: c.shelf.map((b) => ({ ...b, marks: Object.values(c.notes[b.id] ?? {}).reduce((sum, n) => sum + n.n, 0) })),
  }),
};

/** What is new for a member since a number they know. Null when nothing is. */
export function view(club, uid, since) {
  if (!isIn(club, uid)) return null;
  const parts = PARTS.filter((part) => club.revs[part] > since);
  if (!parts.length && club.rev <= since) return null;
  return { rev: club.rev, ...Object.fromEntries(parts.map((part) => [part, VIEWS[part](club, uid)])) };
}
