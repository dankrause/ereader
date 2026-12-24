/**
 * The online mailbox of the Book club: keeps sealed files until other Nooks fetch them. Files lie in rooms, whose
 * names nobody can guess, and which belong to two friends, a club or a book read together. There is no list of rooms.
 * What is in a file, only those who share its room can read.
 *
 * POST /look  {"rooms": [...]}      what is in these rooms
 * GET  /file/<kind>/<room>/<name>   one file
 * PUT  /file/<kind>/<room>/<name>   puts it there, in place of an older one
 *
 * Kind "a" is a page a Nook wrote, "b" a book. Every question needs the pass that is built into the launcher.
 */
import { DurableObject } from 'cloudflare:workers';

const PIECE = 1 << 20; // A row holds at most 2 MB.
const DAY = 86400000;
const KINDS = { a: { most: 4 << 20, days: 365 }, b: { most: 95 << 20, days: 30 } };
const MOST_IN_ROOM = 300 << 20;
const MOST_ROOMS = 40; // The free plan allows 50 questions to rooms for each one from outside.
const CLEAN_MS = 7 * DAY;
const PATH = /^\/file\/(([ab])\/([0-9a-f]{32})\/[0-9a-f]{32})$/;

const say = (status, text) => Response.json(text, { status, headers: { 'Cache-Control': 'no-store' } });
const problem = (status, error) => say(status, { error });

async function isAllowed(request, pass) {
  if (!pass) return false;
  const hash = (text) => crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  const [given, wanted] = await Promise.all([hash(request.headers.get('Authorization') ?? ''), hash(`Bearer ${pass}`)]);
  return crypto.subtle.timingSafeEqual(given, wanted);
}

export default {
  async fetch(request, env) {
    if (!(await isAllowed(request, env.PASS))) return problem(401, 'no pass');
    const { pathname } = new URL(request.url);
    const room = (name) => env.ROOMS.get(env.ROOMS.idFromName(name));
    if (pathname === '/look' && request.method === 'POST') {
      const rooms = await request.json().then((q) => q.rooms, () => null);
      if (!Array.isArray(rooms) || rooms.length > MOST_ROOMS || !rooms.every((r) => /^[0-9a-f]{32}$/.test(r))) return problem(400, 'which rooms?');
      const files = await Promise.all([...new Set(rooms)].map((r) => room(r).look()));
      return say(200, { now: Date.now(), files: files.flat() });
    }
    const path = PATH.exec(pathname);
    if (!path) return problem(404, 'no such place');
    if (request.method !== 'GET' && request.method !== 'PUT') return problem(405, 'only GET and PUT');
    if (request.method === 'PUT') {
      const length = Number(request.headers.get('Content-Length') ?? NaN);
      if (!(length > 0)) return problem(411, 'how long?');
      if (length > KINDS[path[2]].most) return problem(413, 'too long');
    }
    return room(path[3]).fetch(request);
  },
};

/** One room, with a small database of its own. */
export class Room extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    // Uploads that broke off leave pieces behind; `begun` knows them.
    this.tables();
  }

  tables() {
    this.sql.exec('create table if not exists files (name text primary key, id text, time integer, size integer)');
    this.sql.exec('create table if not exists begun (id text primary key, time integer)');
    this.sql.exec('create table if not exists pieces (id text, n integer, data blob, primary key (id, n)) without rowid');
  }

  look() {
    return this.sql.exec('select name, id, time, size from files').toArray();
  }

  async fetch(request) {
    const name = PATH.exec(new URL(request.url).pathname)[1];
    return request.method === 'PUT' ? this.put(name, request) : this.get(name);
  }

  get(name) {
    const file = this.sql.exec('select id, size from files where name = ?', name).toArray()[0];
    if (!file) return problem(404, 'no such file');
    let n = 0;
    const { sql } = this;
    const body = new ReadableStream({
      pull(out) {
        const piece = sql.exec('select data from pieces where id = ? and n = ?', file.id, n++).toArray()[0];
        if (piece) out.enqueue(new Uint8Array(piece.data));
        else if (n * PIECE >= file.size) out.close();
        else out.error(new Error('replaced meanwhile'));
      },
    }, { highWaterMark: 1 });
    return new Response(body.pipeThrough(new FixedLengthStream(file.size)), { headers: { 'Content-Type': 'application/octet-stream', 'Cache-Control': 'no-store' } });
  }

  async put(name, request) {
    const size = Number(request.headers.get('Content-Length'));
    const used = this.sql.exec('select coalesce(sum(size), 0) as all_ from files where name != ?', name).one().all_;
    if (used + size > MOST_IN_ROOM) return problem(507, 'room is full');
    const id = crypto.randomUUID();
    if ((await this.ctx.storage.getAlarm()) === null) await this.ctx.storage.setAlarm(Date.now() + CLEAN_MS);
    this.sql.exec('insert into begun values (?, ?)', id, Date.now());
    let got = 0;
    let n = 0;
    const keep = (data) => this.sql.exec('insert into pieces values (?, ?, ?)', id, n++, data);
    try {
      let piece = new Uint8Array(Math.min(PIECE, size));
      let at = 0;
      for await (const some of request.body) {
        got += some.length;
        if (got > size) break;
        for (let from = 0; from < some.length;) {
          const part = some.subarray(from, from + piece.length - at);
          piece.set(part, at);
          at += part.length;
          from += part.length;
          if (at < piece.length) continue;
          keep(piece);
          piece = new Uint8Array(PIECE);
          at = 0;
        }
      }
      if (at > 0) keep(piece.slice(0, at));
    } catch {
      got = -1;
    }
    if (got !== size) {
      this.drop(id);
      return problem(400, 'broke off');
    }
    this.ctx.storage.transactionSync(() => {
      const old = this.sql.exec('select id from files where name = ?', name).toArray()[0];
      if (old) this.sql.exec('delete from pieces where id = ?', old.id);
      this.sql.exec('insert or replace into files values (?, ?, ?, ?)', name, id, Date.now(), size);
      this.sql.exec('delete from begun where id = ?', id);
    });
    return say(200, { id });
  }

  drop(id) {
    this.sql.exec('delete from pieces where id = ?', id);
    this.sql.exec('delete from begun where id = ?', id);
  }

  /** Once a week, clears away what nobody needs any more, and in the end the room itself. */
  async alarm() {
    const now = Date.now();
    for (const { id } of this.sql.exec('select id from begun where time < ?', now - DAY).toArray()) this.drop(id);
    for (const [kind, { days }] of Object.entries(KINDS)) {
      for (const { name, id } of this.sql.exec('select name, id from files where time < ? and name like ?', now - days * DAY, `${kind}/%`).toArray()) {
        this.sql.exec('delete from pieces where id = ?', id);
        this.sql.exec('delete from files where name = ?', name);
      }
    }
    const left = this.sql.exec('select (select count(*) from files) + (select count(*) from begun) as n').one().n;
    if (left) return this.ctx.storage.setAlarm(now + CLEAN_MS);
    await this.ctx.storage.deleteAll();
    this.tables();
  }
}
