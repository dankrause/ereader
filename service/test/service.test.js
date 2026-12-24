// The whole service in Firebase's emulators, as Nooks use it: see the README.
import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { test } from 'node:test';

const PROJECT = 'demo-nook';
const API = `http://127.0.0.1:5001/${PROJECT}/us-central1/api`;
const AUTH = 'http://127.0.0.1:9099';
const GOOGLE = `${AUTH}/identitytoolkit.googleapis.com/v1/accounts:`;
const json = (body) => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
const md5 = (data) => createHash('md5').update(data).digest('hex');
let ops = 0;
let nooks = 0;
const run = randomBytes(3).toString('hex');

class Nook {
  constructor(name) {
    this.name = name;
    this.ip = { 'X-Forwarded-For': `made up, 192.0.2.${++nooks}` };
    this.email = `${name.toLowerCase()}-${run}@example.com`;
    this.since = { me: 0, clubs: {} };
    this.clubs = {};
  }
  /** As the launcher does. Returns the status, and what the service said. */
  async account(what, body = {}, headers = {}) {
    const q = json(body);
    if (this.token) q.headers.Authorization = `Bearer ${this.token}`;
    const response = await fetch(`${API}/account/${what}`, { ...q, headers: { ...q.headers, ...this.ip, ...headers } });
    const said = await response.json();
    if (said.pass) [this.token, this.again] = [said.pass, said.token];
    return [response.status, said.error ?? said];
  }
  signUp(code) {
    return this.account('create', { name: this.name, email: this.email, password: 'secret12', code });
  }
  async confirm() {
    const { oobCodes } = await (await fetch(`${AUTH}/emulator/v1/projects/${PROJECT}/oobCodes`)).json();
    await fetch(oobCodes.filter((c) => c.email === this.email && c.requestType === 'VERIFY_EMAIL').at(-1).oobLink);
    await this.account('renew', { token: this.again });
    return this;
  }
  ask(path, body) {
    const q = json(body);
    q.headers.Authorization = `Bearer ${this.token}`;
    return fetch(API + path, q);
  }
  /** One question with some deeds; keeps what comes back as the launcher does. */
  async sync(...acts) {
    const response = await this.ask('/sync', { name: this.name, since: this.since, acts: acts.map((a) => ({ op: `${run}-${++ops}`, ...a })), notes: this.notes });
    assert.equal(response.status, 200, this.name);
    const answer = await response.json();
    if (answer.me) {
      this.me = answer.me;
      this.since.me = answer.me.rev;
    }
    for (const [id, view] of Object.entries(answer.clubs)) {
      this.clubs[id] = { ...this.clubs[id], ...view };
      this.since.clubs[id] = view.rev;
    }
    this.last = answer;
    return answer.results.map((r) => r.error ?? r.result);
  }
  put(club, hash, data, n = 0) {
    return fetch(`${API}/book/${club}/${hash}/${n}`, { method: 'PUT', headers: { Authorization: `Bearer ${this.token}`, 'Content-Type': 'application/octet-stream' }, body: data });
  }
  get(club, hash, headers = {}) {
    return fetch(`${API}/book/${club}/${hash}`, { headers: { Authorization: `Bearer ${this.token}`, ...headers } });
  }
}

const [dana, kim, robin, sam] = ['Dana', 'Kim', 'Robin', 'Sam'].map((n) => new Nook(n));
const PART = 8 << 20;
const epub = randomBytes(PART + 300_000);
const jpg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), randomBytes(2000)]);
const book = { title: 'Middlemarch', authors: 'George Eliot', hash: md5(epub), size: epub.length, key: 'mm', about: 'A town.' };
let club;

const FIRST = 'acorn amber 1000';

test('a new account needs a code from a member', async () => {
  assert.match((await dana.signUp())[1], /Type the code/);
  assert.match((await dana.signUp('BIRCH BADGE 1234'))[1], /Nobody gave out/);
  assert.equal((await fetch(`${API}/sync`, json({}))).status, 401);
  assert.equal((await dana.signUp(FIRST))[1].confirmed, false);
  // The first code is good for one person.
  assert.match((await kim.signUp(FIRST))[1], /used already/);
  assert.equal((await dana.ask('/sync', {})).status, 403);
  assert.deepEqual((await dana.account('check'))[1], { confirmed: false });
  await dana.confirm();
  assert.deepEqual((await dana.account('check'))[1], { confirmed: true });
  assert.equal((await dana.account('delete'))[0], 400);

  const codes = await dana.sync({ do: 'vouch' }, { do: 'vouch' }, { do: 'vouch' }, { do: 'vouch' }, { do: 'vouch' }, { do: 'vouch' });
  assert.match(codes[0], /^[A-Z]+ [A-Z]+ \d{4}$/);
  assert.match(codes[5], /Take one back/);
  await dana.sync({ do: 'unvouch', code: codes[4].replaceAll(' ', '') });
  assert.match((await sam.signUp(codes[4]))[1], /Nobody gave out/);

  // A wrong address: the code is good again.
  assert.equal((await kim.signUp(codes[0]))[0], 200);
  await dana.sync();
  assert.equal(Object.keys(dana.me.given).length, 3);
  assert.equal((await kim.account('delete'))[0], 200);
  await dana.sync();
  assert.equal(Object.keys(dana.me.given).length, 4);
  for (const [i, n] of [kim, robin, sam].entries()) {
    n.token = undefined;
    assert.equal((await n.signUp(codes[i].toLowerCase()))[0], 200, n.name);
    await n.confirm();
  }
  assert.match((await new Nook('Eve').signUp(codes[1]))[1], /used already/);
  assert.match((await kim.signUp(codes[3]))[1], /an account with this address/);
});

test('signing in, and a new pass', async () => {
  const again = new Nook('Kim');
  assert.match((await again.account('enter', { email: kim.email, password: 'wrong123' }))[1], /isn’t right/);
  assert.match((await again.account('enter', { email: 'nobody@example.com', password: 'wrong123' }))[1], /isn’t right/);
  const [, said] = await again.account('enter', { email: kim.email.toUpperCase(), password: 'secret12' });
  assert.deepEqual([said.uid.length > 10, said.confirmed], [true, true]);
  assert.equal((await again.ask('/sync', {})).status, 200);
  assert.equal((await again.account('renew', { token: 'nothing' }))[0], 401);
  assert.deepEqual(await again.account('reset', { email: kim.email }), [200, {}]);
  assert.deepEqual(await again.account('reset', { email: 'nobody@example.com' }), [200, {}]);
});

test('an account made at Firebase itself is nobody', async () => {
  const eve = new Nook('Eve');
  const up = await (await fetch(`${GOOGLE}signUp?key=x`, json({ email: eve.email, password: 'secret12', returnSecureToken: true }))).json();
  await fetch(`${GOOGLE}sendOobCode?key=x`, json({ requestType: 'VERIFY_EMAIL', idToken: up.idToken }));
  eve.token = up.idToken;
  eve.again = up.refreshToken;
  await eve.confirm();
  assert.equal((await eve.ask('/sync', { name: 'Eve' })).status, 401);
  assert.equal((await eve.account('check'))[0], 401);
  assert.equal((await eve.get('0'.repeat(16), '0'.repeat(32))).status, 401);
  eve.token = undefined;
  assert.match((await eve.account('enter', { email: eve.email, password: 'secret12' }))[1], /isn’t right/);
  // It doesn't keep the real owner out either.
  const [code] = await dana.sync({ do: 'vouch' });
  assert.equal((await eve.signUp(code))[0], 200);
  assert.equal((await eve.ask('/sync', {})).status, 403);
});

test('friends, also when one of them has no account yet', async () => {
  assert.deepEqual(await dana.sync({ do: 'ask', email: ` ${kim.email.toUpperCase()}` }, { do: 'ask', email: dana.email }, { do: 'ask', email: 'nothing' }), [undefined, 'This is your own address.', 'This isn’t an email address.']);
  await kim.sync();
  const [uid] = Object.keys(kim.me.asking);
  assert.equal(kim.me.asking[uid].name, 'Dana');
  await kim.sync({ do: 'answer', who: uid, how: 'yes' });
  await dana.sync();
  assert.equal(dana.me.friends[kim.me.uid].name, 'Kim');
  await kim.sync({ do: 'name', name: 'Kim B.' });
  await dana.sync();
  assert.equal(dana.me.friends[kim.me.uid].name, 'Kim B.');
});

test('a club, an invitation and a code', async () => {
  [club] = await dana.sync({ do: 'new', name: 'Thursday Readers' });
  assert.equal(dana.clubs[club].main.name, 'Thursday Readers');
  await dana.sync({ do: 'invite', club, who: kim.me.uid });
  await kim.sync();
  assert.deepEqual(kim.me.invites[club].people, ['Dana']);
  await kim.sync({ do: 'reply', club, yes: true });
  assert.deepEqual(Object.values(kim.clubs[club].main.members).map((m) => m.name).sort(), ['Dana', 'Kim B.']);
  const [code] = await kim.sync({ do: 'code', club, on: true });
  assert.match(code, /^[A-Z]+ \d{4}$/);
  const [seen] = await robin.sync({ do: 'look', code: code.toLowerCase().replace(' ', '') });
  assert.equal(seen.name, 'Thursday Readers');
  assert.deepEqual(await robin.sync({ do: 'join', code }), [club]);
  assert.match((await sam.sync({ do: 'join', code: 'NOTHING 1234' }))[0], /No club/);
  await dana.sync({ do: 'code', club, on: false });
  assert.match((await sam.sync({ do: 'join', code }))[0], /No club/);
});

test('a lost answer doesn’t do things twice', async () => {
  const a = { op: `${run}-same`, do: 'new', name: 'Once' };
  const [first] = await sam.sync(a);
  const [second] = await sam.sync(a);
  assert.equal(first, second);
  assert.equal(sam.me.clubs.length, 1);
  await sam.sync({ do: 'leave', club: first });
  assert.deepEqual(sam.me.clubs, []);
});

test('a round, and the book goes around', async () => {
  const [id] = await dana.sync({ do: 'round', club, book, cover: jpg.toString('base64') });
  await kim.sync({ do: 'pass', club });
  await robin.sync({ do: 'pass', club });
  const cover = await kim.ask('/cover', { club, book: id });
  assert.ok(jpg.equals(Buffer.from(await cover.arrayBuffer())));
  assert.equal((await sam.ask('/cover', { club, book: id })).status, 404);
  assert.equal(robin.clubs[club].decide.round.stage, 'vote');
  for (const n of [dana, kim, robin]) await n.sync({ do: 'rank', club, books: [id] });
  assert.equal(robin.clubs[club].main.current.title, 'Middlemarch');

  // Only the one who has it may bring it, and only that file.
  assert.equal((await kim.put(club, book.hash, epub.subarray(0, 9))).status, 403);
  assert.equal((await sam.put(club, book.hash, epub.subarray(0, 9))).status, 404);
  assert.equal((await dana.put(club, md5('other'), epub.subarray(0, 9))).status, 403);
  assert.equal((await dana.put(club, book.hash, epub)).status, 413);
  assert.match((await dana.sync({ do: 'sent', club, book: id, hash: book.hash }))[0], /one piece/);
  assert.equal((await dana.put(club, book.hash, epub.subarray(5, 900))).status, 200);
  assert.match((await dana.sync({ do: 'sent', club, book: id, hash: book.hash }))[0], /one piece/);
  assert.equal((await dana.put(club, book.hash, epub.subarray(PART), 1)).status, 200);
  assert.deepEqual(await (await dana.get(club, `${book.hash}/`)).json(), { parts: { 1: 300_000 } });
  assert.equal((await dana.put(club, book.hash, epub.subarray(0, PART), 0)).status, 200);
  assert.deepEqual(await dana.sync({ do: 'sent', club, book: id, hash: book.hash }), [undefined]);
  assert.equal((await dana.put(club, book.hash, epub.subarray(0, 9))).status, 403, 'nobody can replace it');
  await kim.sync();
  assert.equal(kim.clubs[club].main.current.file, 'there');
  const begin = await kim.get(club, book.hash);
  assert.deepEqual([begin.status, begin.headers.get('content-range')], [206, `bytes 0-${PART - 1}/${epub.length}`]);
  assert.ok(epub.subarray(0, PART).equals(Buffer.from(await begin.arrayBuffer())));
  const rest = await kim.get(club, book.hash, { Range: `bytes=${PART}-` });
  assert.ok(epub.subarray(PART).equals(Buffer.from(await rest.arrayBuffer())));
  assert.equal((await sam.get(club, book.hash)).ok, false);
});

test('annotations: only what is new', async () => {
  const id = dana.clubs[club].main.current.id;
  const mark = (made, text) => ({ made, text, chapter: 0, from: made, to: made + 5, page: '1', note: 'n' });
  await dana.sync({ do: 'notes', club, book: id, put: [mark(1, 'one'), mark(2, 'two')] });
  kim.notes = [{ club, book: id, since: 0 }];
  await kim.sync();
  const [first] = kim.last.notes;
  assert.deepEqual(first.sets.map((s) => [s.who, s.put.map((m) => m.text)]), [[dana.me.uid, ['one', 'two']]]);
  assert.equal(kim.clubs[club].places[dana.me.uid].marks, 2);
  kim.notes[0].since = first.rev;
  await kim.sync();
  assert.deepEqual(kim.last.notes[0].sets, []);
  await dana.sync({ do: 'notes', club, book: id, put: [mark(3, 'three')], drop: [1] });
  await kim.sync();
  assert.deepEqual(kim.last.notes[0].sets, [{ who: dana.me.uid, put: [mark(3, 'three')], drop: [1] }].map((s) => ({ who: s.who, put: kim.last.notes[0].sets[0].put, drop: s.drop })));
  assert.equal(kim.last.notes[0].sets[0].put[0].text, 'three');
  await sam.sync({ do: 'notes', club, book: id, put: [mark(1, 'x')] });
  assert.match(sam.last.results[0].error, /can’t be added/);
});

test('finished, with its story', async () => {
  const id = dana.clubs[club].main.current.id;
  const [p] = await dana.sync({ do: 'propose', club, kind: 'finish' });
  await kim.sync({ do: 'say', club, on: p, text: 'Lovely' }, { do: 'vote', club, id: p, yes: true });
  await robin.sync({ do: 'vote', club, id: p, yes: true });
  assert.equal(robin.clubs[club].done.shelf[0].marks, 2);
  assert.equal(robin.clubs[club].main.current, null);
  const story = await (await robin.ask('/archive', { club, book: id })).json();
  assert.equal(story.how.winner, id);
  assert.equal(story.decided.at(-1).comments[0].text, 'Lovely');
  assert.deepEqual(await (await sam.ask('/archive', { club, book: id })).json(), {});
});

test('nothing new is a short answer', async () => {
  dana.notes = undefined;
  await dana.sync();
  await dana.sync();
  assert.deepEqual([dana.last.clubs, dana.last.me], [{}, undefined]);
});

test('the last one turns off the light', async () => {
  for (const n of [kim, robin, dana]) await n.sync({ do: 'leave', club });
  assert.equal((await dana.get(club, book.hash)).ok, false);
  await dana.sync();
  assert.deepEqual(dana.me.clubs, []);
});

test('too many tries', async () => {
  const eve = new Nook('Mallory');
  const said = [];
  for (let i = 0; i < 25; i++) said.push((await eve.account('enter', { email: eve.email, password: 'wrong123' }, { 'X-Forwarded-For': '198.51.100.7' }))[0]);
  assert.equal(said[0], 400);
  assert.equal(said.at(-1), 429);
  // From somewhere else it still works.
  assert.equal((await eve.account('enter', { email: eve.email, password: 'wrong123' }, { 'X-Forwarded-For': '198.51.100.8' }))[0], 400);
});
