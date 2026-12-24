/**
 * The mailbox for Nooks that read together without an account: keeps sealed files until other Nooks fetch them. Files
 * lie in rooms, whose names nobody can guess, and which belong to two friends or to a book read together. There is no
 * list of rooms. What is in a file, only those who share its room can read.
 *
 * POST /look  {"rooms": [...]}      what is in these rooms
 * GET  /file/<kind>/<room>/<name>   one file
 * PUT  /file/<kind>/<room>/<name>   puts it there, in place of an older one
 *
 * Kind "a" is a page a Nook wrote, "b" a book. Every question needs the pass that is built into the launcher.
 */
import { createHash, randomUUID, timingSafeEqual } from 'node:crypto';
import { pipeline } from 'node:stream/promises';

const DAY = 86400000;
// A function takes at most 32 MB in one question.
const KINDS = { a: { most: 4 << 20, days: 365 }, b: { most: 31 << 20, days: 30 } };
const MOST_IN_ROOM = 300 << 20;
const MOST_ROOMS = 40;
const PATH = /^\/file\/(([ab])\/([0-9a-f]{32})\/[0-9a-f]{32})$/;

export const isMail = (path) => path === '/look' || path.startsWith('/file/');

function isAllowed(given, pass) {
  const hash = (text) => createHash('sha256').update(text).digest();
  return Boolean(pass) && timingSafeEqual(hash(given ?? ''), hash(`Bearer ${pass}`));
}

export async function mail(req, res, { db, bucket, pass, now }) {
  const problem = (status, error) => res.status(status).json({ error });
  if (!isAllowed(req.get('Authorization'), pass)) return problem(401, 'no pass');
  const rooms = db.collection('rooms');
  const object = (id) => bucket.file(`rooms/${id}`);
  const gone = (files) => Promise.all(files.map((f) => object(f.id).delete({ ignoreNotFound: true })));

  if (req.path === '/look') {
    const names = req.body?.rooms;
    if (req.method !== 'POST' || !Array.isArray(names) || names.length > MOST_ROOMS || !names.every((r) => /^[0-9a-f]{32}$/.test(r))) return problem(400, 'which rooms?');
    const unique = [...new Set(names)];
    const found = unique.length ? await db.getAll(...unique.map((r) => rooms.doc(r))) : [];
    const files = [];
    for (const room of found.filter((r) => r.exists)) {
      const all = Object.values(room.data().files);
      const old = all.filter((f) => now - f.time > KINDS[f.name[0]].days * DAY);
      if (old.length) await clear(room.ref, old).then(gone);
      files.push(...all.filter((f) => !old.includes(f)));
    }
    return res.json({ now, files });
  }

  const path = PATH.exec(req.path);
  if (!path) return problem(404, 'no such place');
  const [, name, kind, room] = path;
  const ref = rooms.doc(room);
  const key = name.slice(-32) + kind;
  if (req.method === 'GET') {
    const file = (await ref.get()).data()?.files[key];
    if (!file) return problem(404, 'no such file');
    res.set('Content-Type', 'application/octet-stream');
    return pipeline(object(file.id).createReadStream(), res);
  }
  if (req.method !== 'PUT') return problem(405, 'only GET and PUT');
  const data = req.rawBody;
  if (!data?.length) return problem(411, 'how long?');
  if (data.length > KINDS[kind].most) return problem(413, 'too long');
  const file = { name, id: randomUUID(), time: now, size: data.length };
  await object(file.id).save(data, { resumable: false, contentType: 'application/octet-stream' });
  const old = await db.runTransaction(async (t) => {
    const files = (await t.get(ref)).data()?.files ?? {};
    const used = Object.entries(files).reduce((sum, [k, f]) => sum + (k === key ? 0 : f.size), 0);
    if (used + file.size > MOST_IN_ROOM) return null;
    t.set(ref, { files: { ...files, [key]: file } });
    return files[key] ? [files[key]] : [];
  });
  if (!old) {
    await gone([file]);
    return problem(507, 'room is full');
  }
  await gone(old);
  return res.json({ id: file.id });

  /** Leaves alone what was replaced in the meantime. */
  function clear(at, some) {
    return db.runTransaction(async (t) => {
      const files = (await t.get(at)).data()?.files ?? {};
      const out = some.filter((f) => Object.values(files).some((g) => g.id === f.id));
      const left = Object.fromEntries(Object.entries(files).filter(([, f]) => !out.some((o) => o.id === f.id)));
      if (Object.keys(left).length) t.set(at, { files: left });
      else t.delete(at);
      return out;
    });
  }
}
