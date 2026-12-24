/**
 * The files of the books. They go through the service in parts, as a function takes at most 32 MB in one question.
 *
 * PUT  /book/<club>/<hash>/<n>   part n, all but the last as long as PART. Only from whom the club asked for the file.
 * GET  /book/<club>/<hash>/      how long the parts are that are here
 * GET  /book/<club>/<hash>       the book for members, from the byte that Range names on, at most PART of it
 *
 * The deed "sent" puts the parts together, see [join].
 */
import { createHash } from 'node:crypto';
import { pipeline } from 'node:stream/promises';

export const PART = 8 << 20;
const MOST_PARTS = 13;
const PATH = /^\/book\/([0-9a-f]{16})\/([0-9a-f]{32})(\/(\d{0,2}))?$/;

export const isBook = (path) => path.startsWith('/book/');

const folder = (club, hash) => `clubs/${club}/parts/${hash}.`;

async function partsOf(bucket, club, hash) {
  const [files] = await bucket.getFiles({ prefix: folder(club, hash) });
  return files.map((file) => ({ file, n: Number(file.name.split('.').at(-1)), size: Number(file.metadata.size) })).sort((a, b) => a.n - b.n);
}

export async function book(req, res, { db, bucket, user }) {
  const problem = (status, error) => res.status(status).json({ error });
  const [, club, hash, slash, n] = PATH.exec(req.path) ?? [];
  if (!club) return problem(404, 'There is nothing here.');
  const about = (await db.doc(`clubs/${club}`).get()).data();
  if (!about?.people.includes(user.uid)) return problem(404, 'The book isn’t there any more.');

  if (slash) {
    if (about.uploads?.[hash] !== user.uid) return problem(403, 'The club doesn’t need this file any more.');
    if (req.method === 'GET' && n === '') return res.json({ parts: Object.fromEntries((await partsOf(bucket, club, hash)).map((p) => [p.n, p.size])) });
    if (req.method !== 'PUT' || n === '' || Number(n) >= MOST_PARTS) return problem(404, 'There is nothing here.');
    const data = req.rawBody;
    if (!data?.length || data.length > PART) return problem(413, 'This part is too long.');
    await bucket.file(folder(club, hash) + Number(n)).save(data, { resumable: false, contentType: 'application/octet-stream' });
    return res.json({});
  }

  if (req.method !== 'GET') return problem(404, 'There is nothing here.');
  const file = bucket.file(`clubs/${club}/${hash}`);
  const [there] = await file.exists();
  if (!there) return problem(404, 'The book isn’t there any more.');
  const size = Number((await file.getMetadata())[0].size);
  const start = Number(/^bytes=(\d+)-/.exec(req.get('Range') ?? '')?.[1] ?? 0);
  if (start >= size) return problem(416, 'The book ends before that.');
  const end = Math.min(start + PART, size) - 1;
  res.status(206).set({ 'Content-Type': 'application/epub+zip', 'Content-Range': `bytes ${start}-${end}/${size}`, 'Content-Length': String(end - start + 1), 'Cache-Control': 'no-store' });
  return pipeline(file.createReadStream({ start, end }), res);
}

/** Makes one file of the parts that [uid] has brought, and says what came of it. */
export async function join({ db, bucket, uid, club, hash }) {
  if ((await db.doc(`clubs/${club}`).get()).data()?.uploads?.[hash] !== uid) return undefined;
  const parts = await partsOf(bucket, club, hash);
  const whole = bucket.file(`clubs/${club}/${hash}`);
  // Put together the last time, but the club didn't hear of it.
  if (!parts.length) return (await whole.exists())[0] ? { md5: hash, size: Number((await whole.getMetadata())[0].size) } : undefined;
  const md5 = createHash('md5');
  let size = 0;
  await pipeline(async function* () {
    for (const { file } of parts) {
      for await (const data of file.createReadStream()) {
        md5.update(data);
        size += data.length;
        yield data;
      }
    }
  }, whole.createWriteStream({ resumable: false, contentType: 'application/epub+zip' }));
  const about = { md5: md5.digest('hex'), size };
  if (about.md5 !== hash) await whole.delete({ ignoreNotFound: true });
  await dropParts(bucket, club, hash);
  return about;
}

export const dropParts = (bucket, club, hash) => bucket.deleteFiles({ prefix: folder(club, hash) });
