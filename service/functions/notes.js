/**
 * What one person shares about one club book: highlights with their notes, answers, and a note about the book. Every
 * piece has the number of the club's version it came with, so that a Nook only gets what it doesn't have.
 */
import { Refusal, line, lines } from './club.js';

const MOST_MARKS = 5000;
const MOST_BYTES = 900_000;

export const noNotes = () => ({ about: '', aboutRev: 0, marks: {}, gone: {} });

const num = (n, least = 0) => Math.max(least, Math.trunc(Number(n)) || 0);

function clean(m) {
  const mark = { text: lines(m.text, 3000), note: lines(m.note, 5000), page: line(m.page, 10), heading: line(m.heading, 200) };
  if (m.answers) mark.answers = line(m.answers, 80);
  else Object.assign(mark, { chapter: Math.trunc(Number(m.chapter ?? -1)), from: num(m.from), to: num(m.to) });
  return mark;
}

/** Only what changed comes in: `put`, `drop`, `about`; or `clear` when somebody stops sharing. */
export function write(notes, a, rev) {
  if (a.clear) {
    for (const made of Object.keys(notes.marks)) notes.gone[made] = rev;
    Object.assign(notes, { marks: {}, about: '', aboutRev: rev });
    return;
  }
  for (const m of a.put ?? []) {
    const made = String(num(m.made, 1));
    notes.marks[made] = { ...clean(m), rev };
    delete notes.gone[made];
  }
  for (const n of a.drop ?? []) {
    const made = String(num(n, 1));
    if (!notes.marks[made]) continue;
    delete notes.marks[made];
    notes.gone[made] = rev;
  }
  if (a.about !== undefined) Object.assign(notes, { about: lines(a.about, 10_000), aboutRev: rev });
  if (Object.keys(notes.marks).length > MOST_MARKS || JSON.stringify(notes).length > MOST_BYTES) throw new Refusal('There is no room for more annotations in this book.');
}

/** How many highlights, without answers to others. */
export const marked = (notes) => Object.values(notes.marks).filter((m) => !m.answers).length;

export function read(notes, since) {
  const put = Object.entries(notes.marks).filter(([, m]) => m.rev > since).map(([made, { rev, ...m }]) => ({ made: Number(made), ...m }));
  const drop = since ? Object.entries(notes.gone).filter(([, rev]) => rev > since).map(([made]) => Number(made)) : [];
  return { ...(put.length && { put }), ...(drop.length && { drop }), ...(notes.aboutRev > since && { about: notes.about }) };
}
