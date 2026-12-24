import assert from 'node:assert/strict';
import { test } from 'node:test';
import { ipOf } from '../functions/accounts.js';
import { Refusal } from '../functions/club.js';
import { marked, noNotes, read, write } from '../functions/notes.js';
import { answer, ask, block, done, invite, isDone, newPerson, tried, welcome } from '../functions/people.js';

const two = () => [newPerson('d', 'dana@example.com', 'Dana'), newPerson('k', 'kim@example.com', 'Kim')];
const no = (how) => assert.throws(how, Refusal);

test('friends are people who both want to be', () => {
  const [dana, kim] = two();
  ask(dana, kim.email, kim, 1);
  assert.deepEqual(dana.friends, {});
  answer(kim, dana, 'yes');
  assert.equal(dana.friends.k.name, 'Kim');
  assert.equal(kim.friends.d.email, 'dana@example.com');
  assert.deepEqual([dana.asked, kim.asking], [{}, {}]);
});

test('two that ask each other are friends at once', () => {
  const [dana, kim] = two();
  ask(dana, kim.email, kim, 1);
  ask(kim, dana.email, dana, 2);
  assert.ok(dana.friends.k && kim.friends.d);
  assert.deepEqual([dana.asked, dana.asking, kim.asked, kim.asking], [{}, {}, {}, {}]);
});

test('a question waits for an address without an account', () => {
  const [dana, kim] = two();
  ask(dana, 'kim@example.com', null, 1);
  assert.ok(dana.asked['kim@example.com']);
  welcome(kim, { d: { name: 'Dana', email: dana.email, at: 1 } });
  answer(kim, dana, 'yes');
  assert.ok(dana.friends.k);
});

test('somebody who is blocked notices nothing, and reaches nobody', () => {
  const [dana, kim] = two();
  ask(dana, kim.email, kim, 1);
  answer(kim, dana, 'block');
  assert.ok(dana.asked['kim@example.com']);
  ask(dana, kim.email, kim, 2);
  assert.deepEqual(kim.asking, {});
  const [a, b] = two();
  ask(a, b.email, b, 1);
  answer(b, a, 'yes');
  invite(a, b, { club: 'x' }, 1);
  block(b, a);
  assert.deepEqual([b.invites, a.friends], [{}, {}]);
  no(() => invite(a, b, { club: 'x' }, 1));
});

test('codes can’t be tried all day', () => {
  const [dana] = two();
  for (let i = 0; i < 20; i++) tried(dana, 1000);
  no(() => tried(dana, 1000));
  tried(dana, 1000 + 86400000);
});

test('what was done isn’t done twice', () => {
  const [dana] = two();
  done(dana, 'x', 5);
  assert.ok(isDone(dana, 'x'));
  assert.ok(!isDone(dana, 'y'));
});

test('annotations go out piece by piece', () => {
  const n = noNotes();
  write(n, { put: [{ made: 1, text: 'one', chapter: 0, from: 1, to: 4, page: '1' }, { made: 2, text: '', note: 'yes', answers: 'k:5' }], about: 'Good' }, 5);
  assert.equal(marked(n), 1);
  assert.deepEqual([read(n, 0).put.length, read(n, 0).about, read(n, 5)], [2, 'Good', {}]);
  write(n, { put: [{ made: 3, text: 'three', chapter: 1 }], drop: [1] }, 6);
  const next = read(n, 5);
  assert.deepEqual([next.put.map((m) => m.made), next.drop, next.about], [[3], [1], undefined]);
  write(n, { clear: true }, 7);
  assert.deepEqual(read(n, 6), { drop: [2, 3], about: '' });
});

test('one home counts as one address', () => {
  assert.equal(ipOf('1.2.3.4, 198.51.100.7'), '198.51.100.7');
  assert.equal(ipOf('2001:db8:1:2:3:4:5:6'), '2001:db8:1:2');
  assert.equal(ipOf('made up,2001:0db8:1:2::9'), '2001:db8:1:2');
  assert.equal(ipOf('2001:db8::9'), '2001:db8:0:0');
});
