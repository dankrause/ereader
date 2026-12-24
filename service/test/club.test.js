import assert from 'node:assert/strict';
import { test } from 'node:test';
import { DAY, Refusal, act, begin, canInvite, change, here, join, mayWrite, settle, uploads, view } from '../functions/club.js';

const T = Date.parse('2027-01-04T12:00:00Z');
let ids = 0;
const ctx = { id: () => (++ids).toString(16).padStart(16, '0'), code: () => 'MAPLE 4827' };
const hash = (n) => String(n).padStart(32, '0');
const book = (n, more) => ({ title: `Book ${n}`, authors: `Writer ${n}`, hash: hash(n), size: 1000, key: `k${n}`, ...more });
const PEOPLE = ['kim', 'robin', 'noor', 'sam'];

function club(people = PEOPLE, more = {}) {
  const c = begin({ id: 'c', name: 'Readers', uid: 'dana', who: 'Dana', now: T, ...more });
  for (const p of people) {
    c.invited[p] = { name: p, by: 'dana', at: T };
    join(c, p, p, T);
  }
  return c;
}
const go = (c, uid, a, now = T) => change(c, () => act(c, uid, a, now, ctx));
const no = (how, words) => assert.throws(how, (e) => e instanceof Refusal && (!words || e.message.includes(words)), words);
const late = (c, days) => change(c, () => settle(c, T + days * DAY));
/** Straight to a current book. */
function reading(c, n = 1) {
  go(c, 'dana', { do: 'round', book: book(n) });
  for (const p of Object.keys(c.members)) if (p !== 'dana') go(c, p, { do: 'pass' });
  for (const p of Object.keys(c.members)) go(c, p, { do: 'rank', books: [c.round.books[0].id] });
  return c.current;
}

test('one book after another, from the first round to the shelf', () => {
  const c = club();
  go(c, 'kim', { do: 'round', book: book(1), addDays: 7 });
  no(() => go(c, 'robin', { do: 'round', book: book(2) }), 'open already');
  no(() => go(c, 'robin', { do: 'add', book: book(9, { hash: hash(1) }) }), 'kim has added');
  go(c, 'robin', { do: 'add', book: book(2) });
  no(() => go(c, 'robin', { do: 'rank', books: [] }), 'hasn’t begun');
  for (const p of ['dana', 'noor', 'sam']) go(c, p, { do: 'pass' });
  assert.equal(c.round.stage, 'vote', 'everybody has answered');
  const [one, two] = c.round.books.map((b) => b.id);
  go(c, 'robin', { do: 'rank', books: [two, one, 'nonsense', two] });
  assert.deepEqual(c.round.ballots.robin, [two, one]);
  for (const p of ['kim', 'noor', 'sam']) go(c, p, { do: 'rank', books: [one] });
  assert.ok(c.round, 'Dana hasn’t voted');
  go(c, 'dana', { do: 'rank', books: [] });
  assert.equal(c.round, null);
  // Without a current book it doesn't wait as the next one.
  assert.equal(c.current.id, one);
  assert.equal(c.next, null);
  assert.deepEqual(uploads(c), { [hash(1)]: 'kim' });
  assert.equal(c.decided[0].ballots, undefined, 'secret votes are gone');
  assert.equal(JSON.stringify(c).includes('"ballots"'), false);

  no(() => go(c, 'kim', { do: 'sent', book: one }), 'one piece');
  act(c, 'kim', { do: 'sent', book: one }, T, { ...ctx, file: { md5: hash(1), size: 1000 } });
  assert.deepEqual(uploads(c), {});

  // The next one waits its turn, and is in the following vote by itself.
  go(c, 'sam', { do: 'round', book: book(3) });
  for (const p of ['dana', 'kim', 'robin', 'noor']) go(c, p, { do: 'pass' });
  assert.equal(c.round.books.length, 1);
  for (const p of ['dana', 'kim', 'robin']) go(c, p, { do: 'rank', books: [c.round.books[0].id] });
  for (const p of ['noor', 'sam']) go(c, p, { do: 'rank', books: [] });
  assert.equal(c.next.title, 'Book 3');
  no(() => go(c, 'kim', { do: 'round', book: book(3) }), 'next book already');
  no(() => go(c, 'kim', { do: 'round', book: book(1) }), 'reading this book now');
  go(c, 'kim', { do: 'round', book: book(4) });
  for (const p of ['dana', 'robin', 'noor', 'sam']) go(c, p, { do: 'pass' });
  assert.deepEqual(c.round.books.map((b) => Boolean(b.isNext)), [false, true]);
  const before = c.next.id;
  for (const p of ['dana', ...PEOPLE]) go(c, p, { do: 'rank', books: [before] });
  assert.equal(c.next.id, before, 'it won, so it stays');

  const p = go(c, 'noor', { do: 'propose', kind: 'finish' });
  no(() => go(c, 'sam', { do: 'propose', kind: 'finish' }), 'open proposal');
  for (const who of ['dana', 'kim', 'robin']) go(c, who, { do: 'vote', id: p, yes: true });
  assert.equal(c.shelf.length, 0);
  go(c, 'sam', { do: 'vote', id: p, yes: false });
  assert.equal(c.shelf[0].id, one);
  assert.equal(c.current.title, 'Book 3');
  assert.ok(c.todo.some((t) => t.archive === one && t.data.how.winner === one));
  go(c, 'kim', { do: 'rate', book: one, stars: 4 });
  assert.deepEqual(c.shelf[0].ratings, { kim: 4 });
  // Once more, with a link to the first time.
  go(c, 'kim', { do: 'round', book: book(1) });
  assert.equal(c.round.books[0].was.id, one);
});

test('no answer is a pass, and the next book needs no number of votes', () => {
  const c = club();
  go(c, 'kim', { do: 'round', book: book(1), addDays: 2, voteDays: 3 });
  late(c, 1.9);
  assert.equal(c.round.stage, 'add');
  // Nobody was online for a month: the vote still gets its days.
  late(c, 30);
  assert.equal(c.round.stage, 'vote');
  go(c, 'sam', { do: 'rank', books: [c.round.books[0].id] }, T + 31 * DAY);
  late(c, 33.1);
  assert.equal(c.current.title, 'Book 1');
});

test('nobody wants it: nothing changes', () => {
  const c = club(['kim']);
  go(c, 'kim', { do: 'round', book: book(1) });
  go(c, 'dana', { do: 'pass' });
  late(c, 8);
  assert.equal(c.round, null);
  assert.equal(c.current, null);
  assert.equal(c.decided.at(-1).winner, null);
});

test('other proposals need half of the club and more than half of the votes', () => {
  const c = club();
  const p = go(c, 'kim', { do: 'propose', kind: 'votes', secret: false });
  assert.deepEqual(c.proposals[0].votes, { kim: true });
  go(c, 'sam', { do: 'vote', id: p, yes: true });
  late(c, 7.1);
  assert.equal(c.secret, true, '2 of 5 are too few');
  assert.equal(c.decided.at(-1).why, 'few');

  const q = go(c, 'kim', { do: 'propose', kind: 'votes', secret: false }, T + 8 * DAY);
  go(c, 'sam', { do: 'vote', id: q, yes: true }, T + 8 * DAY);
  go(c, 'robin', { do: 'vote', id: q, yes: false }, T + 8 * DAY);
  late(c, 16);
  assert.equal(c.secret, false);
  assert.equal(c.decided.at(-1).votes, undefined, 'it began as a secret vote');
  no(() => go(c, 'kim', { do: 'vote', id: q, yes: true }, T + 17 * DAY), 'had ended');

  const r = go(c, 'kim', { do: 'propose', kind: 'comments', on: false }, T + 17 * DAY);
  go(c, 'sam', { do: 'vote', id: r, yes: false }, T + 17 * DAY);
  go(c, 'robin', { do: 'vote', id: r, yes: true }, T + 17 * DAY);
  go(c, 'dana', { do: 'vote', id: r, yes: false }, T + 17 * DAY);
  late(c, 25);
  assert.equal(c.comments, true, 'a tie changes nothing');
  assert.deepEqual(c.decided.at(-1).votes, { kim: true, sam: false, robin: true, dana: false }, 'public votes stay');
});

test('a ban', () => {
  const c = club();
  const p = go(c, 'kim', { do: 'propose', kind: 'ban', who: 'sam' });
  go(c, 'robin', { do: 'propose', kind: 'ban', who: 'noor' });
  no(() => go(c, 'sam', { do: 'vote', id: p, yes: false }), 'your own ban');
  no(() => go(c, 'noor', { do: 'propose', kind: 'ban', who: 'sam' }), 'open proposal');
  for (const who of ['dana', 'robin']) go(c, who, { do: 'vote', id: p, yes: true });
  assert.ok('sam' in c.members);
  go(c, 'noor', { do: 'vote', id: p, yes: false });
  assert.ok(!('sam' in c.members));
  assert.equal(view(c, 'sam', 0), null);
  c.code = 'OAK 1000';
  no(() => join(c, 'sam', 'sam', T, 'OAK 1000'), 'can’t join');
  no(() => go(c, 'sam', { do: 'pass' }), 'aren’t in this club');
  const q = go(c, 'kim', { do: 'propose', kind: 'unban', who: 'sam' });
  for (const who of ['dana', 'robin', 'noor']) go(c, who, { do: 'vote', id: q, yes: true });
  join(c, 'sam', 'sam', T, 'OAK 1000');
  assert.ok('sam' in c.members);
});

test('nobody becomes curator without wanting to', () => {
  const c = club();
  const p = go(c, 'kim', { do: 'propose', kind: 'curator', who: 'robin' });
  no(() => go(c, 'dana', { do: 'vote', id: p, yes: true }), 'hasn’t begun');
  no(() => go(c, 'dana', { do: 'accept', id: p, yes: true }), 'answered');
  go(c, 'robin', { do: 'accept', id: p, yes: true });
  for (const who of ['dana', 'noor', 'sam']) go(c, who, { do: 'vote', id: p, yes: true });
  assert.equal(c.curator, 'robin');
  no(() => go(c, 'kim', { do: 'propose', kind: 'ban', who: 'robin' }), 'can’t be banned');
  const d = club();
  const q = go(d, 'kim', { do: 'propose', kind: 'curator', who: 'robin' });
  go(d, 'robin', { do: 'accept', id: q, yes: false });
  assert.equal(d.proposals.length, 0);
  assert.equal(d.curator, null);
});

test('in a Curated club everything is advice', () => {
  const c = club(PEOPLE, { curated: true });
  assert.equal(canInvite(c, 'kim'), false);
  no(() => go(c, 'kim', { do: 'next', book: book(1) }), 'Only the curator');
  go(c, 'dana', { do: 'next', book: book(1) });
  assert.equal(c.current.title, 'Book 1');
  const p = go(c, 'kim', { do: 'propose', kind: 'target', target: { weekly: 5 } });
  for (const who of ['dana', 'robin', 'noor', 'sam']) go(c, who, { do: 'vote', id: p, yes: true });
  assert.equal(c.target, null);
  assert.equal(c.decided.at(-1).open, true);
  go(c, 'dana', { do: 'follow', id: p, yes: true });
  assert.deepEqual(c.target, { weekly: 5 });
  no(() => go(c, 'dana', { do: 'follow', id: p, yes: true }), 'had ended');

  // A round, too: the winner waits for the curator.
  go(c, 'kim', { do: 'round', book: book(2) });
  for (const who of ['dana', 'robin', 'noor', 'sam']) go(c, who, { do: 'pass' });
  const id = c.round.id;
  for (const who of ['dana', ...PEOPLE]) go(c, who, { do: 'rank', books: [c.round.books[0].id] });
  assert.equal(c.next, null);
  assert.ok(!('pick' in view(c, 'kim', 0).done.decided.at(-1)));
  go(c, 'dana', { do: 'follow', id, yes: true });
  assert.equal(c.next.title, 'Book 2');
  assert.equal(c.next.by, 'kim');

  // Without waiting for the vote to end.
  const q = go(c, 'kim', { do: 'propose', kind: 'finish' });
  go(c, 'dana', { do: 'follow', id: q, yes: true });
  assert.equal(c.current.title, 'Book 2');
  assert.equal(c.shelf.length, 1);
});

test('handing a club on', () => {
  const c = club(PEOPLE, { curated: true });
  go(c, 'dana', { do: 'offer', who: 'kim' });
  assert.equal(c.curator, 'dana');
  go(c, 'dana', { do: 'offer', who: null });
  no(() => go(c, 'kim', { do: 'accept', yes: true }), 'isn’t there');
  go(c, 'dana', { do: 'offer', who: 'robin' });
  go(c, 'robin', { do: 'accept', yes: false });
  assert.equal(c.curator, 'dana');
  go(c, 'dana', { do: 'offer', who: 'robin' });
  go(c, 'robin', { do: 'accept', yes: true });
  assert.equal(c.curator, 'robin');
  // Acting on a proposal before the person agreed is only an offer.
  const p = go(c, 'kim', { do: 'propose', kind: 'curator', who: 'noor' });
  go(c, 'robin', { do: 'follow', id: p, yes: true });
  assert.equal(c.curator, 'robin');
  assert.equal(c.offer.to, 'noor');
});

test('without its curator a club becomes a Round Table', () => {
  const c = club(PEOPLE, { curated: true });
  go(c, 'dana', { do: 'leave' });
  assert.equal(c.curator, null);
  assert.equal(c.decided.at(-1).kind, 'left');
  assert.ok(canInvite(c, 'kim'));
  const d = club(PEOPLE, { curated: true });
  late(d, 89);
  assert.equal(d.curator, 'dana');
  change(d, () => here(d, 'dana', T + 50 * DAY));
  late(d, 120);
  assert.equal(d.curator, 'dana');
  late(d, 141);
  assert.equal(d.curator, null);
});

test('a file that doesn’t come', () => {
  const c = club();
  const b = reading(c);
  no(() => go(c, 'kim', { do: 'drop', book: b.id }), 'may still come');
  assert.equal(go(c, 'kim', { do: 'supply', book: b.id, hash: hash(7), size: 5 }), false);
  late(c, 3.1);
  assert.equal(c.current.asks, true);
  assert.equal(go(c, 'kim', { do: 'supply', book: b.id, hash: hash(7), size: 5 }, T + 4 * DAY), true);
  assert.deepEqual(uploads(c), { [hash(7)]: 'kim' });
  go(c, 'robin', { do: 'drop', book: b.id }, T + 4 * DAY);
  assert.equal(c.current, null);
  assert.ok(c.todo.some((t) => t.drop === hash(7)));

  const d = club();
  reading(d);
  go(d, 'dana', { do: 'leave' });
  assert.equal(d.current.asks, true, 'the one who had it is gone');
});

test('a finished file goes after a month, unless the club reads it again', () => {
  const c = club(['kim'], { curated: true });
  go(c, 'dana', { do: 'next', book: book(1) });
  act(c, 'dana', { do: 'sent', book: c.current.id }, T, { ...ctx, file: { md5: hash(1), size: 9 } });
  go(c, 'dana', { do: 'finish', book: c.current.id });
  assert.equal(c.current, null);
  c.todo = [];
  late(c, 29);
  assert.deepEqual(c.todo, []);
  late(c, 31);
  assert.deepEqual(c.todo, [{ drop: hash(1) }]);
});

test('members only get the parts that changed', () => {
  const c = club();
  const all = view(c, 'dana', 0);
  assert.deepEqual(Object.keys(all), ['rev', 'main', 'places', 'decide', 'done']);
  assert.equal(view(c, 'dana', all.rev), null);
  go(c, 'kim', { do: 'round', book: book(1) });
  assert.deepEqual(Object.keys(view(c, 'dana', all.rev)), ['rev', 'decide']);
  const { rev } = c;
  go(c, 'kim', { do: 'place', book: 'x', page: 3 });
  assert.equal(c.rev, rev, 'nothing to tell');
});

test('nobody sees a secret vote, and everybody a public one', () => {
  const c = club();
  const p = go(c, 'kim', { do: 'propose', kind: 'comments', on: false });
  const [seen] = view(c, 'dana', 0).decide.proposals;
  assert.deepEqual([seen.voted, seen.mine, seen.votes], [['kim'], null, undefined]);
  assert.equal(view(c, 'kim', 0).decide.proposals[0].mine, true);
  no(() => go(c, 'dana', { do: 'withdraw', id: p }), 'Only the person');
});

test('what new members may do with an old book', () => {
  const c = club(['kim'], { curated: true });
  go(c, 'dana', { do: 'next', book: book(1) });
  const { id } = c.current;
  go(c, 'dana', { do: 'finish', book: id });
  c.code = 'OAK 1000';
  join(c, 'sam', 'sam', T, 'OAK 1000');
  assert.equal(mayWrite(c, 'kim', id), true);
  assert.equal(mayWrite(c, 'sam', id), false);
  no(() => go(c, 'sam', { do: 'rate', book: id, stars: 5 }), 'weren’t in the club');
});

test('sitting out, comments and places', () => {
  const c = club();
  const b = reading(c);
  go(c, 'kim', { do: 'sit', book: b.id, out: true });
  assert.deepEqual(c.current.out, ['kim']);
  go(c, 'kim', { do: 'sit', book: b.id, out: false });
  assert.deepEqual(c.current.out, []);
  go(c, 'kim', { do: 'place', book: b.id, page: 10, pages: 100, heading: 'One' });
  assert.equal(view(c, 'dana', 0).places.kim.place.page, 10);
  const p = go(c, 'kim', { do: 'propose', kind: 'target', target: { date: '2027-02-01' } });
  const say = go(c, 'dana', { do: 'say', on: p, text: ' Fine\u0000 with me ' });
  assert.equal(say, undefined);
  assert.equal(c.proposals[0].comments[0].text, 'Fine with me');
  go(c, 'kim', { do: 'unsay', on: p, id: c.proposals[0].comments[0].id });
  assert.equal(c.proposals[0].comments.length, 1, 'only your own');
  no(() => go(c, 'kim', { do: 'propose', kind: 'target', target: { date: '2020-02-01' } }), 'passed');
  c.comments = false;
  no(() => go(c, 'dana', { do: 'say', on: p, text: 'more' }), 'turned off');
});
