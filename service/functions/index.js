/**
 * The online service of the Book club. Nooks only talk to this one function, and need nothing but its address.
 *
 * POST /sync     what somebody did since the last time, and what is new for them
 * POST /cover    the cover of a book in a club
 * POST /archive  how a finished book was chosen
 *
 * These, and the books in `books.js`, need a signed-in account with a confirmed address. How to get one is in
 * `accounts.js`. The mailbox for Nooks without one is in `mailbox.js`.
 */
import { randomBytes, randomInt } from 'node:crypto';
import { gzipSync } from 'node:zlib';
import { initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore } from 'firebase-admin/firestore';
import { getStorage } from 'firebase-admin/storage';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { accounts, Busy, cleanInvitation, ipOf } from './accounts.js';
import { book, dropParts, isBook, join } from './books.js';
import * as clubs from './club.js';
import { isMail, mail } from './mailbox.js';
import * as notes from './notes.js';
import * as people from './people.js';
import { WORDS } from './words.js';

initializeApp();
const db = getFirestore();
const PASS = defineSecret('MAILBOX_PASS');
/** The project's web API key, which only this service needs to know. */
const KEY = defineSecret('WEB_KEY');
/** Lets the very first person in, once. A new one lets one more in. */
const FIRST = defineSecret('FIRST_CODE');
const { Refusal } = clubs;
const MOST_ACTS = 60;
const MOST_COVER = 90_000;
/** What one answer brings of annotations; the rest comes with the next question. */
const MOST_NOTES = 1_500_000;
/** Questions in a quarter of an hour, for each running copy of the function. */
const MOST_ASKED = { ip: 900, user: 300 };
const WINDOW = 15 * 60000;

const at = {
  person: (uid) => db.doc(`people/${uid}`),
  waiting: (email) => db.doc(`waiting/${email}`),
  club: (id) => db.doc(`clubs/${id}`),
  code: (code) => db.doc(`codes/${code}`),
  invitation: (code) => db.doc(`invitations/${code}`),
  notes: (id, book, uid) => db.doc(`clubs/${id}/notes/${book}~${uid}`),
  cover: (id, book) => db.doc(`clubs/${id}/covers/${book}`),
  archive: (id, book) => db.doc(`clubs/${id}/archive/${book}`),
};

const newId = () => randomBytes(8).toString('hex');
const newCode = () => `${WORDS[randomInt(WORDS.length)].toUpperCase()} ${randomInt(1000, 10000)}`;
const newInvitation = () => `${WORDS[randomInt(WORDS.length)].toUpperCase()} ${newCode()}`;
const cleanCode = (text) => String(text ?? '').toUpperCase().replace(/[^A-Z0-9]/g, '').replace(/^([A-Z]+)(\d+)$/, '$1 $2').slice(0, 20);
const isId = (text) => /^[0-9a-f]{16}$/.test(text ?? '');
const read = (doc) => (doc.exists ? JSON.parse(doc.get('json')) : null);
const refuse = (words) => {
  throw new Refusal(words);
};

/** What this Nook has to hear about. The rest, such as what was done already, is only for us. */
const savePerson = (t, p, before) => {
  if (JSON.stringify(people.shown(p)) !== before) p.rev++;
  t.set(at.person(p.uid), { email: p.email, json: JSON.stringify(p) });
};

const gate = accounts({ db, key: () => KEY.value(), first: () => FIRST.value(), savePerson, read });

/** What has to happen to files once the change is saved for good. */
class After {
  jobs = [];
  add(...jobs) {
    this.jobs.push(...jobs);
  }
  async run() {
    for (const job of this.jobs) await job().catch((e) => console.error('left behind', e));
  }
}

function saveClub(t, club, before, after) {
  if (club.code !== before?.code) {
    if (before?.code) t.delete(at.code(before.code));
    if (club.code && !club.over) t.set(at.code(club.code), { club: club.id });
  }
  const bucket = getStorage().bucket();
  if (club.over) {
    if (club.code) t.delete(at.code(club.code));
    t.delete(at.club(club.id));
    after.add(() => db.recursiveDelete(at.club(club.id)), () => bucket.deleteFiles({ prefix: `clubs/${club.id}/` }));
    return;
  }
  for (const { drop, archive, data } of club.todo) {
    if (drop) after.add(() => bucket.file(`clubs/${club.id}/${drop}`).delete({ ignoreNotFound: true }), () => dropParts(bucket, club.id, drop));
    if (archive) t.set(at.archive(club.id, archive), { json: JSON.stringify(data) });
  }
  club.todo = [];
  // Beside the club itself only what `books.js` needs.
  t.set(at.club(club.id), { json: JSON.stringify(club), people: Object.keys(club.members), uploads: clubs.uploads(club) });
}

function saveCover(t, club, book, cover) {
  if (!book || !cover) return;
  const jpg = Buffer.from(String(cover), 'base64');
  if (jpg.length > 2 && jpg.length <= MOST_COVER && jpg.readUInt16BE(0) === 0xffd8) t.set(at.cover(club.id, book), { jpg });
}

// ---------- what somebody did ----------

const byEmail = async (t, email) => read((await t.get(db.collection('people').where('email', '==', email).limit(1))).docs[0] ?? { exists: false });

/** Things between people, or about clubs one isn't in yet. Each gets the person, and saves everybody it changed. */
const DEEDS = {
  name: async (t, me, a) => {
    const name = clubs.line(a.name, 40) || refuse('Type a name first.');
    const friends = Object.keys(me.friends);
    const all = friends.length ? (await t.getAll(...friends.map(at.person))).map(read).filter(Boolean) : [];
    me.name = name;
    for (const f of all) {
      if (f.friends[me.uid]) f.friends[me.uid].name = name;
      savePerson(t, f);
    }
  },
  ask: async (t, me, a, now) => {
    const email = people.address(a.email);
    const to = await byEmail(t, email);
    const waiting = to ? null : at.waiting(email);
    const others = waiting && read(await t.get(waiting));
    people.ask(me, email, to, now);
    if (to) savePerson(t, to);
    else t.set(waiting, { json: JSON.stringify({ ...others, [me.uid]: { name: me.name, email: me.email, at: now } }) });
  },
  unask: async (t, me, a) => {
    const email = people.address(a.email);
    const to = await byEmail(t, email);
    const others = to ? null : read(await t.get(at.waiting(email)));
    delete me.asked[email];
    if (to?.asking[me.uid]) {
      delete to.asking[me.uid];
      savePerson(t, to);
    }
    if (others) {
      delete others[me.uid];
      t.set(at.waiting(email), { json: JSON.stringify(others) });
    }
  },
  answer: async (t, me, a) => {
    const from = await other(t, a.who);
    people.answer(me, from, a.how);
    savePerson(t, from);
  },
  unfriend: async (t, me, a) => {
    const from = await other(t, a.who);
    people.part(me, from);
    savePerson(t, from);
  },
  block: async (t, me, a) => {
    const from = await other(t, a.who);
    people.block(me, from);
    savePerson(t, from);
  },
  unblock: async (t, me, a) => {
    delete me.blocked[a.who];
  },
  /** A code with which one new person can make an account. */
  vouch: async (t, me, a, now) => {
    const text = newInvitation();
    const code = cleanInvitation(text);
    const old = people.vouch(me, code, text, now);
    for (const gone of old) t.delete(at.invitation(gone));
    t.set(at.invitation(code), { by: me.uid, at: now, text });
    return text;
  },
  unvouch: async (t, me, a) => {
    if (!Object.hasOwn(me.given ?? {}, a.code)) return;
    delete me.given[a.code];
    t.delete(at.invitation(a.code));
  },

  new: async (t, me, a, now, after) => {
    if (me.clubs.length >= people.MOST_CLUBS) refuse(`You can’t be in more than ${people.MOST_CLUBS} clubs.`);
    const club = clubs.begin({ id: newId(), name: a.name, curated: a.curated, secret: a.secret, comments: a.comments, uid: me.uid, who: me.name, now });
    me.clubs.push(club.id);
    saveClub(t, club, null, after);
    return club.id;
  },
  invite: async (t, me, a, now, after) => {
    const club = await clubAt(t, a.club);
    const to = await other(t, a.who);
    if (!clubs.canInvite(club, me.uid)) refuse('Only the curator can invite people to this club.');
    if (to.uid in club.members) refuse(`${to.name} is in the club already.`);
    if (club.banned[to.uid]) refuse(`${to.name} is banned from this club.`);
    if (Object.keys(club.members).length + Object.keys(club.invited).length >= clubs.MOST_MEMBERS) refuse(`A club has at most ${clubs.MOST_MEMBERS} people.`);
    if (people.invite(me, to, clubs.preview(club, me.uid), now)) savePerson(t, to);
    clubs.change(club, () => {
      club.invited[to.uid] = { name: to.name, by: me.uid, at: now };
    });
    saveClub(t, club, club, after);
  },
  uninvite: async (t, me, a, now, after) => {
    const club = await clubAt(t, a.club);
    const to = await other(t, a.who);
    const invited = club.invited[to.uid];
    if (!invited || (invited.by !== me.uid && club.curator !== me.uid)) refuse('Only the person who invited them can take that back.');
    delete to.invites[club.id];
    savePerson(t, to);
    clubs.change(club, () => {
      delete club.invited[to.uid];
    });
    saveClub(t, club, club, after);
  },
  /** The answer to an invitation. */
  reply: async (t, me, a, now, after) => {
    if (!me.invites[a.club]) refuse('This invitation isn’t there any more.');
    const club = read(await t.get(at.club(a.club)));
    delete me.invites[a.club];
    if (!club) return a.yes ? refuse('This club isn’t there any more.') : undefined;
    if (a.yes) enter(club, me, now);
    else clubs.change(club, () => {
      delete club.invited[me.uid];
    });
    saveClub(t, club, club, after);
    return a.yes ? club.id : undefined;
  },
  look: async (t, me, a, now) => {
    const club = await byCode(t, me, a.code, now);
    return club ? clubs.preview(club) : { error: 'No club has this code. Check it, or ask for a new one.' };
  },
  join: async (t, me, a, now, after) => {
    const club = await byCode(t, me, a.code, now);
    if (!club) return { error: 'No club has this code. Check it, or ask for a new one.' };
    enter(club, me, now, club.code);
    delete me.invites[club.id];
    saveClub(t, club, club, after);
    return club.id;
  },
};

async function other(t, uid) {
  return (/^\w{1,128}$/.test(uid ?? '') && read(await t.get(at.person(uid)))) || refuse('This person has no account any more.');
}

async function clubAt(t, id) {
  return (isId(id) && read(await t.get(at.club(id)))) || refuse('This club isn’t there any more.');
}

/** A wrong code counts, and that has to be saved, so it is no refusal. */
async function byCode(t, me, text, now) {
  const code = cleanCode(text);
  const found = /^[A-Z]+ \d+$/.test(code) ? await t.get(at.code(code)) : null;
  const club = found?.exists ? read(await t.get(at.club(found.get('club')))) : null;
  if (!club) people.tried(me, now);
  return club;
}

function enter(club, me, now, code) {
  if (me.clubs.length >= people.MOST_CLUBS) refuse(`You can’t be in more than ${people.MOST_CLUBS} clubs.`);
  clubs.change(club, () => clubs.join(club, me.uid, me.name, now, code));
  if (!me.clubs.includes(club.id)) me.clubs.push(club.id);
}

async function inClub(t, me, a, now, after, file) {
  const club = await clubAt(t, a.club);
  if (a.do === 'notes') {
    if (!isId(a.book) || !clubs.mayWrite(club, me.uid, a.book)) refuse('Annotations can’t be added to this book any more.');
    const ref = at.notes(club.id, a.book, me.uid);
    const mine = read(await t.get(ref)) ?? notes.noNotes();
    notes.write(mine, a, club.rev + 1);
    clubs.change(club, () => {
      (club.notes[a.book] ??= {})[me.uid] = { rev: club.rev + 1, n: notes.marked(mine) };
    });
    t.set(ref, { json: JSON.stringify(mine) });
    saveClub(t, club, club, after);
    return undefined;
  }
  const { code } = club;
  let fresh;
  if (a.do === 'code' && a.on) {
    do fresh = newCode(); while ((await t.get(at.code(fresh))).exists);
  }
  const result = clubs.change(club, () => clubs.act(club, me.uid, a, now, { id: newId, code: () => fresh, file }));
  if (['round', 'add', 'next'].includes(a.do)) saveCover(t, club, result, a.cover);
  if (a.do === 'leave') me.clubs = me.clubs.filter((id) => id !== club.id);
  saveClub(t, club, { code }, after);
  return result;
}

/** The file that a Nook says it has brought, put together. */
async function fileOf(uid, a) {
  if (a.do !== 'sent' || !isId(a.club) || !/^[0-9a-f]{32}$/.test(a.hash ?? '')) return undefined;
  return join({ db, bucket: getStorage().bucket(), uid, club: a.club, hash: a.hash });
}

async function perform(uid, a, now) {
  const op = String(a.op ?? '').slice(0, 40);
  const deed = Object.hasOwn(DEEDS, a.do) ? DEEDS[a.do] : null;
  if (!op || (!deed && a.do !== 'notes' && !clubs.isAct(a.do))) return { op, error: 'This launcher is too old or too new for this.' };
  try {
    const file = await fileOf(uid, a);
    let after;
    const result = await db.runTransaction(async (t) => {
      after = new After();
      const me = read(await t.get(at.person(uid)));
      const before = JSON.stringify(people.shown(me));
      // Its answer got lost; doing it twice would be wrong.
      if (people.isDone(me, op)) return me.done.find((d) => d.op === op).result;
      const said = deed ? await deed(t, me, a, now, after) : await inClub(t, me, a, now, after, file);
      people.done(me, op, said);
      savePerson(t, me, before);
      return said;
    });
    await after.run();
    return { op, ...(result?.error ? result : result !== undefined && { result }) };
  } catch (e) {
    if (e instanceof Refusal) return { op, error: e.message };
    throw e;
  }
}

// ---------- what is new ----------

function meet(uid, email, name) {
  return db.runTransaction(async (t) => {
    const me = read(await t.get(at.person(uid)));
    if (me) return me;
    const waiting = read(await t.get(at.waiting(email)));
    const account = await t.get(db.doc(`accounts/${uid}`));
    const one = people.newPerson(uid, email, name || account.get('name'));
    if (waiting) {
      people.welcome(one, waiting);
      t.delete(at.waiting(email));
    }
    savePerson(t, one);
    return one;
  });
}

/** Brings a club up to date with the time, and shows it. Null when this person isn't in it. */
async function visit(id, me, since, now) {
  const after = new After();
  const club = await db.runTransaction(async (t) => {
    const found = read(await t.get(at.club(id)));
    if (!found || !(me.uid in found.members)) return null;
    const before = JSON.stringify(found);
    clubs.change(found, () => {
      clubs.settle(found, now);
      clubs.here(found, me.uid, now);
      if (found.names[me.uid] !== me.name) found.names[me.uid] = found.members[me.uid].name = me.name;
    });
    if (JSON.stringify(found) !== before) saveClub(t, found, found, after);
    return found;
  });
  await after.run();
  return club && { club, view: clubs.view(club, me.uid, since) };
}

/** The oldest first, so that what doesn't fit follows the next time. */
async function annotations(club, uid, book, since) {
  const some = Object.entries(club.notes[book] ?? {}).filter(([who, n]) => who !== uid && n.rev > since).sort(([, a], [, b]) => a.rev - b.rev);
  const sets = [];
  let rev = since;
  let size = 0;
  for (const [who, n] of some) {
    if (size > MOST_NOTES) return { club: club.id, book, rev, sets, more: true };
    const found = read(await at.notes(club.id, book, who).get());
    const set = { who, ...notes.read(found ?? notes.noNotes(), since) };
    size += JSON.stringify(set).length;
    sets.push(set);
    rev = n.rev;
  }
  return { club: club.id, book, rev: Math.max(rev, club.rev), sets };
}

async function sync(user, q, now) {
  await meet(user.uid, user.email.toLowerCase(), q.name);
  const results = [];
  for (const a of (Array.isArray(q.acts) ? q.acts : []).slice(0, MOST_ACTS)) results.push(await perform(user.uid, a, now));
  const me = read(await at.person(user.uid).get());
  const answer = { now, results, clubs: {}, notes: [] };
  const open = {};
  await Promise.all(me.clubs.map(async (id) => {
    const found = await visit(id, me, Number(q.since?.clubs?.[id]) || 0, now);
    if (found) open[id] = found.club;
    if (found?.view) answer.clubs[id] = found.view;
  }));
  const lost = me.clubs.filter((id) => !open[id]);
  if (lost.length) {
    // Banned, or the club is over.
    await db.runTransaction(async (t) => {
      const again = read(await t.get(at.person(me.uid)));
      again.clubs = again.clubs.filter((id) => !lost.includes(id));
      savePerson(t, again);
      Object.assign(me, again);
    });
  }
  if (me.rev !== q.since?.me) answer.me = people.shown(me);
  for (const { club, book, since } of (Array.isArray(q.notes) ? q.notes : []).slice(0, 40)) {
    if (open[club] && isId(book)) answer.notes.push(await annotations(open[club], me.uid, book, Number(since) || 0));
  }
  return answer;
}

async function cover(user, q) {
  if (!isId(q.club) || !isId(q.book)) return null;
  const club = read(await at.club(q.club).get());
  if (!club || !(user.uid in club.members || user.uid in club.invited || (club.code && cleanCode(q.code) === club.code))) return null;
  const found = await at.cover(q.club, q.book).get();
  return found.exists ? found.get('jpg') : null;
}

async function archive(user, q) {
  if (!isId(q.club) || !isId(q.book)) return null;
  const club = read(await at.club(q.club).get());
  return club && user.uid in club.members ? read(await at.archive(q.club, q.book).get()) : null;
}

// ---------- the function ----------

function send(req, res, body) {
  const text = Buffer.from(JSON.stringify(body));
  res.set({ 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Vary: 'Accept-Encoding' });
  if (text.length > 1000 && /\bgzip\b/.test(req.get('Accept-Encoding') ?? '')) return res.set('Content-Encoding', 'gzip').send(gzipSync(text));
  return res.send(text);
}

/** Only members: whoever has an account with Firebase that wasn't made here is nobody. */
async function userOf(req) {
  const pass = /^Bearer (.+)$/.exec(req.get('Authorization') ?? '')?.[1];
  if (!pass) return null;
  let user;
  try {
    user = await getAuth().verifyIdToken(pass);
  } catch {
    return null;
  }
  return user.email && (await gate.isMember(user.uid)) ? { uid: user.uid, email: user.email, isConfirmed: user.email_verified === true, pass } : null;
}

const asked = { window: 0, counts: new Map() };

/** Keeps one Nook gone wild, or a stranger, from running up the bill. */
function isTooMuch(kind, who, now) {
  const window = Math.floor(now / WINDOW);
  if (asked.window !== window) Object.assign(asked, { window, counts: new Map() });
  const n = (asked.counts.get(kind + who) ?? 0) + 1;
  asked.counts.set(kind + who, n);
  return n > MOST_ASKED[kind];
}

const OPTIONS = { region: 'us-central1', memory: '512MiB', concurrency: 20, maxInstances: 3, timeoutSeconds: 120, invoker: 'public', secrets: [PASS, KEY, FIRST] };

export const api = onRequest(OPTIONS, async (req, res) => {
  const now = Date.now();
  const ip = ipOf(req.get('X-Forwarded-For') ?? req.ip ?? '');
  const busy = () => void res.status(429).json({ error: 'Too many tries. Wait a quarter of an hour.' });
  try {
    if (isTooMuch('ip', ip, now)) return busy();
    const bucket = getStorage().bucket();
    if (isMail(req.path)) return void (await mail(req, res, { db, bucket, pass: PASS.value(), now }));
    if (req.method !== 'POST' && !isBook(req.path)) return void res.status(404).json({ error: 'There is nothing here.' });
    const user = await userOf(req);
    const q = req.body ?? {};
    const what = /^\/account\/([a-z]+)$/.exec(req.path)?.[1];
    if (what) {
      const said = await gate.answer(what, q, user, ip, now);
      if (said === null) return void res.status(401).json({ error: 'Sign in again.' });
      return void (said ? send(req, res, said) : res.status(404).json({ error: 'There is nothing here.' }));
    }
    if (!user) return void res.status(401).json({ error: 'Sign in again.' });
    if (!user.isConfirmed) return void res.status(403).json({ error: 'Confirm your email address first.' });
    if (isTooMuch('user', user.uid, now)) return busy();
    if (isBook(req.path)) return void (await book(req, res, { db, bucket, user }));
    if (req.path === '/sync') return void send(req, res, await sync(user, q, now));
    if (req.path === '/cover') {
      const jpg = await cover(user, q);
      return void (jpg ? res.set('Content-Type', 'image/jpeg').send(jpg) : res.status(404).json({ error: 'This book has no cover here.' }));
    }
    if (req.path === '/archive') return void send(req, res, (await archive(user, q)) ?? {});
    return void res.status(404).json({ error: 'There is nothing here.' });
  } catch (e) {
    if (e instanceof Refusal && !res.headersSent) return void res.status(400).json({ error: e.message });
    if (e instanceof Busy) return busy();
    console.error(req.path, e);
    if (!res.headersSent) res.status(500).json({ error: 'The online service had a problem. Try again later.' });
    else res.destroy();
    return undefined;
  }
});
