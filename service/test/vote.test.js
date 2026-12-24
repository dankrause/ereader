import assert from 'node:assert/strict';
import { test } from 'node:test';
import { majority, ranked } from '../functions/vote.js';

const times = (n, ballot) => Array.from({ length: n }, () => ballot);

test('more than half of the first choices wins at once', () => {
  const { winner, rounds } = ranked(['a', 'b', 'c'], [...times(3, ['a']), ['b'], ['c']]);
  assert.equal(winner, 'a');
  assert.equal(rounds.length, 1);
});

test('votes for the last one move on', () => {
  const { winner, rounds } = ranked(['a', 'm', 'e'], [['a'], ['a'], ['m'], ['m'], ['e', 'a']]);
  assert.equal(winner, 'a');
  assert.deepEqual(rounds[0], { counts: { a: 2, m: 2, e: 1 }, out: ['e'] });
  assert.deepEqual(rounds[1].counts, { a: 3, m: 2 });
});

test('a ballot with nobody left no longer counts for the majority', () => {
  // c goes out and takes two ballots along: a has 3 of 5.
  assert.equal(ranked(['a', 'b', 'c'], [...times(3, ['a']), ...times(2, ['b']), ...times(1, ['c'])]).winner, 'a');
  assert.equal(ranked(['a', 'b', 'c', 'd'], [...times(4, ['a']), ...times(3, ['b']), ...times(2, ['c']), ['d']]).winner, 'a');
});

test('an earlier round breaks a tie for the last place', () => {
  // Round 2 has b and c at 3 each; in round 1, c had fewer.
  const { winner, rounds } = ranked(['a', 'b', 'c', 'd'], [...times(4, ['a']), ...times(3, ['b', 'a']), ...times(2, ['c', 'b']), ['d', 'c', 'b']]);
  assert.deepEqual(rounds[1].counts, { a: 4, b: 3, c: 3 });
  assert.deepEqual(rounds[1].out, ['c']);
  assert.equal(winner, 'b');
});

test('those still tied go out together', () => {
  const { winner, rounds } = ranked(['a', 'b', 'c'], [['a'], ['a'], ['b', 'a'], ['c', 'a']]);
  assert.deepEqual(rounds[0].out, ['b', 'c']);
  assert.equal(winner, 'a');
});

test('a tie at the end has no winner, and neither has a vote without votes', () => {
  assert.equal(ranked(['a', 'b'], [['a'], ['b']]).winner, null);
  assert.equal(ranked(['a', 'b'], []).winner, null);
  assert.equal(ranked(['a', 'b'], [[], []]).winner, null);
});

test('for and against: a tie fails', () => {
  assert.equal(majority([true, false]).passed, false);
  assert.equal(majority([true, true, false]).passed, true);
  assert.equal(majority([]).passed, false);
});
