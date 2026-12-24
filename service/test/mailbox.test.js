// The mailbox for Nooks without an account, in the emulators: see the README.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';

const home = process.env.HOME_URL ?? 'http://127.0.0.1:5001/demo-nook/us-central1/api';
const pass = process.env.PASS ?? 'test';
const hex = () => randomBytes(16).toString('hex');
const ask = (path, options = {}) => fetch(home + path, { ...options, headers: { Authorization: `Bearer ${pass}`, 'Content-Type': path === '/look' ? 'application/json' : 'application/octet-stream' } });
const look = async (...rooms) => (await (await ask('/look', { method: 'POST', body: JSON.stringify({ rooms }) })).json()).files;
const put = (name, body) => ask(`/file/${name}`, { method: 'PUT', body });
const get = async (name) => Buffer.from(await (await ask(`/file/${name}`)).arrayBuffer());

test('nobody gets in without the pass', async () => {
  assert.equal((await fetch(`${home}/look`, { method: 'POST', body: '{"rooms":[]}' })).status, 401);
  assert.equal((await fetch(`${home}/look`, { method: 'POST', body: '{"rooms":[]}', headers: { Authorization: 'Bearer wrong' } })).status, 401);
});

test('a page arrives as it was, and a newer one takes its place', async () => {
  const room = hex();
  const name = `a/${room}/${hex()}`;
  assert.equal((await ask(`/file/${name}`)).status, 404);
  assert.equal((await put(name, 'first')).status, 200);
  const [before] = await look(room);
  assert.deepEqual([before.name, before.size], [name, 5]);
  assert.equal((await put(name, 'second one')).status, 200);
  const after = await look(room);
  assert.equal(after.length, 1);
  assert.notEqual(after[0].id, before.id);
  assert.equal(String(await get(name)), 'second one');
});

test('books of any length come back whole', async () => {
  const room = hex();
  for (const size of [1, 1 << 20, (1 << 20) + 1, 5_300_000, 2 << 20]) {
    const book = randomBytes(size);
    const name = `b/${room}/${hex()}`;
    assert.equal((await put(name, book)).status, 200);
    assert.ok(book.equals(await get(name)), `${size} bytes`);
  }
});

test('rooms are apart from each other', async () => {
  const [one, two] = [hex(), hex()];
  await put(`a/${one}/${hex()}`, 'one');
  await put(`a/${two}/${hex()}`, 'two');
  assert.equal((await look(one)).length, 1);
  assert.equal((await look(one, two, one)).length, 2);
  assert.equal((await look(hex())).length, 0);
});

test('refuses what makes no sense', async () => {
  assert.equal((await put(`c/${hex()}/${hex()}`, 'x')).status, 404);
  assert.equal((await put(`a/${hex()}/..`, 'x')).status, 404);
  assert.equal((await put(`a/${hex()}/${hex()}`, randomBytes((4 << 20) + 1))).status, 413);
  assert.equal((await ask(`/file/a/${hex()}/${hex()}`, { method: 'DELETE' })).status, 405);
  assert.equal((await ask('/look', { method: 'POST', body: '{"rooms":["../x"]}' })).status, 400);
  assert.equal((await ask('/look', { method: 'POST', body: JSON.stringify({ rooms: Array.from({ length: 41 }, hex) }) })).status, 400);
  assert.equal((await ask('/look', { method: 'POST', body: 'nonsense' })).status, 400);
});
