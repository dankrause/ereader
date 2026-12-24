/**
 * Accounts, friends and invitations. Like `club.js`: plain objects in, changes out. A person is found by their verified
 * address, and nobody learns from here whether an address has an account.
 */
import { Refusal, line } from './club.js';

export const MOST_CLUBS = 20;
const MOST_ASKED = 30;
const MOST_FRIENDS = 200;
const DAY = 86400000;
/** Wrong codes in a day, so that nobody can try them all. */
const MOST_TRIES = 20;
const MOST_DONE = 100;
/** Codes for new accounts that nobody has used yet. */
const MOST_GIVEN = 5;
export const INVITATION_MS = 14 * DAY;

const refuse = (words) => {
  throw new Refusal(words);
};

export const address = (text) => {
  const mail = String(text ?? '').trim().toLowerCase();
  return /^[^\s@/]+@[^\s@/]+\.[^\s@/]+$/.test(mail) && mail.length <= 200 ? mail : refuse('This isn’t an email address.');
};

export const newPerson = (uid, email, name) => ({
  uid, email, name: line(name, 40) || email.split('@')[0], rev: 1, friends: {}, asked: {}, asking: {}, blocked: {}, invites: {}, clubs: [], done: [], tries: { day: 0, n: 0 },
});

const card = (p) => ({ name: p.name, email: p.email });

function befriend(a, b) {
  a.friends[b.uid] = card(b);
  b.friends[a.uid] = card(a);
  for (const [x, y] of [[a, b], [b, a]]) {
    delete x.asked[y.email];
    delete x.asking[y.uid];
  }
}

/** [to] is null while nobody has this address. Returns what waits for them then. */
export function ask(me, email, to, now) {
  if (email === me.email) refuse('This is your own address.');
  if (Object.values(me.friends).some((f) => f.email === email)) refuse('You are friends already.');
  if (Object.values(me.blocked).some((f) => f.email === email)) refuse('You blocked this person. Lift that first, under Account.');
  if (Object.keys(me.asked).length >= MOST_ASKED && !me.asked[email]) refuse('Too many people haven’t answered you yet. Take back a question first.');
  if (Object.keys(me.friends).length >= MOST_FRIENDS) refuse('You can’t have more friends here.');
  if (to?.asked[me.email]) return void befriend(me, to);
  me.asked[email] = { at: now };
  // They don't hear of it, and you don't hear that.
  if (to && !to.blocked[me.uid]) to.asking[me.uid] = { ...card(me), at: now };
}

/** The first time somebody comes here: questions that were waiting for their address. */
export function welcome(me, waiting) {
  for (const [uid, from] of Object.entries(waiting)) if (uid !== me.uid) me.asking[uid] = from;
}

export function answer(me, from, how) {
  if (!me.asking[from.uid]) return refuse('This question isn’t there any more.');
  if (how === 'yes') return befriend(me, from);
  delete me.asking[from.uid];
  // Somebody who is blocked goes on seeing "not answered yet".
  if (how === 'block') return block(me, from);
  delete from.asked[me.email];
  return undefined;
}

export function block(me, other) {
  part(me, other);
  delete me.asking[other.uid];
  me.blocked[other.uid] = card(other);
  for (const [club, invite] of Object.entries(me.invites)) if (invite.from === other.uid) delete me.invites[club];
}

/** Friends no more. */
export function part(me, other) {
  delete me.friends[other.uid];
  delete other.friends[me.uid];
}

/** Whether to hand over the invitation. The one who invites hears nothing else. */
export function invite(me, to, preview, now) {
  if (!me.friends[to.uid]) refuse('You can only invite friends. Give others the code.');
  if (to.blocked[me.uid]) return false;
  to.invites[preview.club] = { ...preview, from: me.uid, by: me.name, at: now };
  return true;
}

export function tried(me, now) {
  const day = Math.floor(now / DAY);
  if (me.tries.day !== day) me.tries = { day, n: 0 };
  if (me.tries.n >= MOST_TRIES) refuse('Too many wrong codes today. Try again tomorrow.');
  me.tries.n++;
}

/** Whether something was done already, because its answer got lost on the way. */
export const isDone = (me, op) => me.done.some((d) => d.op === op);
/** Writes down a code for a new account. Returns those that ran out. */
export function vouch(me, code, text, now) {
  me.given ??= {};
  const old = Object.keys(me.given).filter((c) => now - me.given[c].at > INVITATION_MS);
  for (const c of old) delete me.given[c];
  if (Object.keys(me.given).length >= MOST_GIVEN) refuse(`You have given out ${MOST_GIVEN} codes nobody used yet. Take one back first.`);
  me.given[code] = { at: now, text };
  return old;
}

export function done(me, op, result) {
  me.done.push({ op, ...(result !== undefined && { result }) });
  me.done = me.done.slice(-MOST_DONE);
}

/** For the person themselves. */
export const shown = (me) => ({ rev: me.rev, uid: me.uid, email: me.email, name: me.name, friends: me.friends, asked: me.asked, asking: me.asking, blocked: me.blocked, invites: me.invites, given: me.given ?? {}, clubs: me.clubs });
