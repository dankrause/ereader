'use strict';
/* The page for managing the books on the Nook. The server is WebApi.kt. Nothing here asks the Nook anything on a timer
   while it answers, so that web access can turn itself off. Text from books only ever goes in as text, never as HTML. */

const ICONS = {
  search: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.500 4.500"/>', add: '<path d="M12 5v14M5 12h14"/>',
  back: '<path d="M20 12H4.500M11 5l-7 7 7 7"/>', close: '<path d="M6 6l12 12M18 6L6 18"/>',
  books: '<path d="M4 4h4v16H4zM8 4h4v16H8zM13.200 5.200l3.900-1 3.900 14.600-3.900 1z"/>',
  shelf: '<path d="M3 10h18M3 20h18M6 10V4h4v6M13 10V5h4v5M7 20v-5h3v5M14 20v-6h4v6"/>',
  nook: '<rect x="5" y="2.500" width="14" height="19" rx="2.500"/><path d="M8 6h8v10H8zM11 18.800h2"/>',
  down: '<path d="M12 4v11M7 10.500l5 5 5-5M5 20h14"/>', up: '<path d="M12 16V5M7 9.500l5-5 5 5M5 20h14"/>',
  edit: '<path d="M4 20l1-4.500L16.500 4 20 7.500 8.500 19z"/>', trash: '<path d="M4 7h16M9.500 7V4h5v3M6.500 7l1 13h9l1-13M10 11v5M14 11v5"/>',
  check: '<path d="M5 12.500l4.500 4.500L19 7.500"/>', grid: '<path d="M4 4h6.500v6.500H4zM13.500 4H20v6.500h-6.500zM4 13.500h6.500V20H4zM13.500 13.500H20V20h-6.500z"/>',
  list: '<path d="M9 6h11M9 12h11M9 18h11M4 6h1M4 12h1M4 18h1"/>', sort: '<path d="M7 4v16M3.500 16.500L7 20l3.500-3.500M13 6h8M13 11h6M13 16h4"/>',
  tag: '<path d="M3.500 4h8l9 9-7.500 7.500-9.500-9z"/><path d="M8 8.200v.1"/>', file: '<path d="M6 3h8l4 4v14H6zM14 3v4h4"/>',
  warn: '<path d="M12 4L2.500 20h19zM12 10v5M12 17.500v.1"/>', power: '<path d="M12 3v9M6.500 6.500a8 8 0 1011 0"/>',
  off: '<path d="M3 3l18 18M2.500 9a15 15 0 014-2.500M21.500 9A15 15 0 0011 5.100M6 13a9 9 0 014-2M9.500 16.500a4 4 0 015 0M12 20v.1"/>',
  clock: '<circle cx="12" cy="12" r="8.500"/><path d="M12 7v5l3.500 2"/>',
  pick: '<rect x="3.500" y="3.500" width="17" height="17" rx="5"/><path d="M8 12.300l2.800 2.800L16 9.500"/>',
};

/** Makes an element. Strings among the children become text. */
function h(tag, props, ...children) {
  const [name, ...classes] = tag.split('.');
  const el = document.createElement(name);
  if (classes.length) el.className = classes.join(' ');
  for (const [key, value] of Object.entries(props || {})) {
    if (value == null || value === false) continue;
    if (key.startsWith('on')) el.addEventListener(key.slice(2), value);
    else if (key in el && !key.includes('-') && key !== 'list') el[key] = value;
    else el.setAttribute(key, value === true ? '' : value);
  }
  el.append(...children.flat(3).filter((c) => c != null && c !== false));
  return el;
}

function icon(name, size = 24) {
  const el = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', width: size, height: size, 'aria-hidden': 'true' })) el.setAttribute(k, v);
  el.innerHTML = ICONS[name];
  return el;
}

const $ = (id) => document.getElementById(id);
const app = $('app');
const wide = matchMedia('(min-width:840px)');
const SORTS = { opened: 'Recently opened', added: 'Recently added', title: 'Title', author: 'Author' };
const FILTERS = { all: 'All', reading: 'Reading', unread: 'Unread', finished: 'Finished' };

/** Some browsers block this in private windows; then the choice lasts until the page closes. */
const saved = {
  get(key) { try { return localStorage.getItem(key); } catch (e) { return null; } },
  set(key, value) { try { localStorage.setItem(key, value); } catch (e) { /* not kept */ } },
};

let lib = null; // what the Nook last told us
let mode = 'wait'; // wait, code, lost, in, off
let loadedAt = 0;
let words = '';
let filter = 'all';
let sort = saved.get('sort') in SORTS ? saved.get('sort') : 'opened';
let rows = saved.get('rows') === '1';
let picked = null; // ids, while choosing several
let place = { page: 'books' }; // the list in view
let open = null; // id of the book in view
const scrolls = {};

// ---------- talking to the Nook ----------

class Told extends Error {} // a message from the Nook, made for people
class Gone extends Error {} // no answer

async function ask(path, data, ms = 60000) {
  const stop = new AbortController();
  const timer = setTimeout(() => stop.abort(), ms);
  let status, body;
  try {
    const options = { signal: stop.signal, cache: 'no-store' };
    if (data) Object.assign(options, { method: 'POST', headers: { 'X-Nook': '1', 'Content-Type': 'application/json' }, body: JSON.stringify(data) });
    const answer = await fetch('/api/' + path, options);
    status = answer.status;
    body = await answer.json();
  } catch (e) {
    throw new Gone();
  } finally {
    clearTimeout(timer);
  }
  if (status === 401) { setMode('code'); throw new Told(body.error); }
  if (status >= 400) throw Object.assign(new Told(body.error || 'Something went wrong. Try again.'), { status });
  return body;
}

/** For things the person asked for: says what went wrong. True when it worked. */
async function attempt(work) {
  try {
    await work();
    return true;
  } catch (e) {
    if (e instanceof Gone) setMode('lost');
    else if (mode === 'in') toast(e.message);
    return false;
  }
}

function take(library) {
  lib = library;
  loadedAt = Date.now();
  for (const b of lib.books) {
    b.find = fold([b.title, b.authors, b.series, b.about, b.note, ...b.shelves, ...b.tags].join('\n'));
  }
  const ids = new Set(lib.books.map((b) => b.id));
  if (picked) picked = new Set([...picked].filter((id) => ids.has(id)));
}

const load = async () => { take(await ask('library', null, 30000)); setMode('in'); };
const change = (what, data) => attempt(async () => { take(await ask(what, data)); draw(); });
const byId = (id) => lib && lib.books.find((b) => b.id === id);

/** Whether the Nook lets a browser change things, and not only add books. */
const free = () => !lib.addsOnly;

function put(book, oldId = book.id) {
  const books = lib.books.filter((b) => b.id !== oldId && b.id !== book.id);
  take({ ...lib, books: [book, ...books] });
}

/** As in the launcher: without accents, capitals or punctuation. */
const fold = (text) => text.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase().replace(/['’‘`]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

// ---------- where we are ----------

function setMode(next) {
  if (mode === next && next !== 'in') return;
  mode = next;
  if (next === 'lost') for (const u of queue) if (u.state === 'send') Object.assign(u, { state: 'wait', sent: 0 });
  if (next !== 'in') {
    document.querySelectorAll('dialog').forEach((d) => d.close());
    $('toast').className = '';
  }
  draw();
  if (next === 'lost') waitForNook();
  if (next === 'in') nextUpload();
}

/** Only looks whether the Nook is back; that doesn't keep it awake. */
let waiting = 0;
async function waitForNook(now) {
  clearTimeout(waiting);
  if (mode !== 'lost') return;
  if (now || !document.hidden) {
    try {
      const answer = await ask('ping', null, 5000);
      if (mode !== 'lost') return;
      if (answer.in) await load(); else setMode('code');
      return;
    } catch (e) { /* not yet */ }
  }
  waiting = setTimeout(waitForNook, 5000);
}

const placeKey = () => JSON.stringify(place);
const go = (hash) => { location.hash = hash; };
const link = (kind, name) => `#/${kind}/${encodeURIComponent(name)}`;

function route() {
  const code = location.hash.match(/^#(\d{4})$/);
  if (code) {
    // From the picture on the Nook's screen.
    history.replaceState(null, '', '/');
    enter(code[1]);
    return;
  }
  if (mode === 'in' && !open) scrolls[placeKey()] = scrollY;
  const before = placeKey();
  const parts = location.hash.replace(/^#\/?/, '').split('/');
  let name = parts[1] || '';
  try { name = decodeURIComponent(name); } catch (e) { /* as it is */ }
  open = null;
  if (parts[0] === 'book') open = name;
  else if (parts[0] === 'shelf' || parts[0] === 'tag') place = { page: 'books', kind: parts[0], name };
  else if (['shelves', 'nook', 'adding'].includes(parts[0])) place = { page: parts[0] };
  else place = { page: 'books' };
  if (placeKey() !== before) { picked = null; words = ''; }
  if (open && !wide.matches) picked = null;
  draw();
  if (!wide.matches || placeKey() !== before) scrollTo(0, open ? 0 : scrolls[placeKey()] || 0);
}

const placeHash = () => place.kind ? link(place.kind, place.name) : place.page === 'books' ? '#/' : '#/' + place.page;

// ---------- drawing ----------

function draw() {
  drawUploads();
  if (mode === 'wait') return;
  if (mode !== 'in') {
    app.className = '';
    app.replaceChildren(mode === 'code' ? codePage() : mode === 'off' ? offPage() : lostPage());
    const input = app.querySelector('input');
    if (input) input.focus();
    return;
  }
  const book = open && byId(open);
  if (open && !book) open = null;
  // Books that finish uploading redraw the page too, also while you type.
  const at = ['words', 'note'].includes(document.activeElement.id) && document.activeElement;
  const typing = at && [at.id, at.selectionStart, at.selectionEnd];
  const panel = wide.matches && book;
  app.className = 'shell' + (panel ? ' side' : '') + (picked ? ' picking' : '');
  const page = book && !wide.matches ? bookPage(book)
    : place.page === 'shelves' ? shelvesPage()
    : place.page === 'nook' ? nookPage()
    : place.page === 'adding' && !wide.matches ? addingPage()
    : booksPage();
  const bare = !wide.matches && (picked || book || place.page === 'adding');
  // Kept as it is while the same book stays open, so an unsaved note isn't lost.
  const old = app.querySelector('.panel');
  const note = old && panel && old.dataset.id === book.id && old.querySelector('textarea');
  const typed = note && note.value !== note.defaultValue ? note.value : null;
  const side = panel && h('aside.panel.book', { 'aria-label': book.title }, bookParts(book));
  if (side) {
    side.dataset.id = book.id;
    if (typed != null) {
      const area = side.querySelector('textarea');
      area.value = typed;
      area.dispatchEvent(new Event('input'));
    }
  }
  const down = old && side && old.dataset.id === side.dataset.id ? old.scrollTop : 0;
  app.replaceChildren(...[!bare && navigation(), h('main', null, page), side].filter(Boolean));
  if (side) side.scrollTop = down;
  if (typing && $(typing[0])) {
    $(typing[0]).focus({ preventScroll: true });
    $(typing[0]).setSelectionRange(typing[1], typing[2]);
  }
}

function navigation() {
  const tab = (name, label, hash, on) => h('a', { href: hash, 'aria-current': on ? 'page' : null }, h('span', null, icon(name)), label);
  return h('nav', { 'aria-label': 'Main' },
    h('button.fab', { 'aria-label': 'Add books', onclick: choose }, icon('add', 28), h('em', { 'aria-hidden': 'true' }, 'Add')),
    tab('books', 'Books', '#/', (place.page === 'books' && !place.kind) || place.page === 'adding'),
    tab('shelf', 'Shelves', '#/shelves', place.page === 'shelves' || !!place.kind),
    tab('nook', 'Nook', '#/nook', place.page === 'nook'));
}

const count = (n) => n === 1 ? '1 book' : `${n} books`;
const iconButton = (name, label, onclick, extra = '') => h('button.icon' + extra, { 'aria-label': label, title: label, onclick }, icon(name));
const button = (label, onclick, kind = '', name) => h('button.btn' + kind, { type: 'button', onclick }, name && icon(name, 20), label);
const sizeText = (n) => n >= 1e9 ? (n / 1e9).toFixed(1) + ' GB' : Math.max(0.1, n / 1e6).toFixed(1) + ' MB';

function cover(book, small) {
  const box = h('span.cover' + (small ? '.small' : ''), { 'aria-hidden': 'true' }, h('b', null, book.title), h('i', null, book.authors));
  // The address changes with the file, so the browser can keep the picture.
  if (book.cover) box.append(h('img', { src: `/api/cover/${book.id}?${book.added}-${book.size}`, alt: '', loading: 'lazy', decoding: 'async', onerror() { this.remove(); } }));
  return box;
}

// ---------- books ----------

function inPlace() {
  return lib.books.filter((b) => !place.kind || b[place.kind === 'tag' ? 'tags' : 'shelves'].includes(place.name));
}

function shown() {
  const wanted = fold(words).split(' ').filter(Boolean);
  const order = {
    opened: (a, b) => b.opened - a.opened || b.added - a.added, added: (a, b) => b.added - a.added,
    title: (a, b) => compare(a.titleSort, b.titleSort), author: (a, b) => compare(a.authorSort, b.authorSort) || compare(a.titleSort, b.titleSort),
  };
  return inPlace().filter((b) => (filter === 'all' || b.state === filter) && wanted.every((w) => b.find.includes(w))).sort(order[sort]);
}
const compare = (a, b) => a < b ? -1 : a > b ? 1 : 0;

function booksPage() {
  const all = inPlace().length;
  const field = h('label.search', null, icon('search'),
    h('input', { id: 'words', type: 'search', value: words, placeholder: `Search ${count(all)}`, 'aria-label': 'Search books', autocomplete: 'off', oninput() { words = this.value; drawResults(); } }),
    iconButton('close', 'Clear search', () => { words = ''; draw(); $('words').focus(); }));
  field.lastChild.hidden = !words;
  const title = place.name || 'Books';
  const change = place.kind && free() && iconButton('edit', `Edit ${place.kind}`, () => editGroup(place.kind, place.name));
  const top = wide.matches
    ? h('div.top', null, place.kind && iconButton('back', 'Back to shelves', () => go('#/shelves')), h('h1.title.cut', null, title), change, field)
    : [place.kind ? h('header.bar', null, iconButton('back', 'Back to shelves', () => go('#/shelves')), h('h1.grow.cut', null, title), change) : h('h1.sr', null, title), h('div.row', null, field)];
  const chips = h('div.wrap.filters', { role: 'group', 'aria-label': 'Show' }, Object.entries(FILTERS).map(([key, label]) =>
    h('button.chip', { 'aria-pressed': String(filter === key), onclick() { filter = key; draw(); } }, label)));
  const sorter = h('button.sort', { 'aria-label': `Sorted by ${SORTS[sort]}. Change`, onclick: chooseSort }, icon('sort', 20), SORTS[sort]);
  const start = iconButton('pick', 'Choose several books', () => { picked = new Set(); draw(); });
  const setRows = (on) => { rows = on; saved.set('rows', on ? '1' : '0'); draw(); };
  const tools = wide.matches
    ? h('div.tools', null, chips, h('div.row', null, sorter, start, h('div.seg', { role: 'group', 'aria-label': 'View' },
      h('button', { 'aria-label': 'Covers', 'aria-pressed': String(!rows), onclick: () => setRows(false) }, icon('grid', 20)),
      h('button', { 'aria-label': 'List', 'aria-pressed': String(rows), onclick: () => setRows(true) }, icon('list', 20)))))
    : [chips, h('div.tools', null, sorter, h('div.row', null, start, rows ? iconButton('grid', 'Show covers', () => setRows(false)) : iconButton('list', 'Show as a list', () => setRows(true))))];
  const results = h('div', { id: 'results' });
  fillResults(results);
  const busy = sending();
  return [
    !lib.ready && h('p.notice', { role: 'alert' }, 'The Nook’s storage is in use by a computer. Disconnect the cable to change your books.'),
    picked && !wide.matches ? h('h1.sr', null, title) : top,
    picked ? pickedBar() : tools,
    results,
    picked && !wide.matches && h('div.deed', { role: 'group', 'aria-label': 'With the chosen books' }, deeds().map(([name, label, act, bad]) =>
      h('button' + (bad ? '.bad' : ''), { disabled: !picked.size, onclick: act }, icon(name), label))),
    !picked && h('button.fab.float', { onclick: busy ? () => go('#/adding') : choose }, icon(busy ? 'up' : 'add'), busy ? 'Adding…' : 'Add books'),
  ];
}

function drawResults() {
  const box = $('results');
  if (!box) return;
  fillResults(box);
  const clear = $('words').nextElementSibling;
  clear.hidden = !words;
}

function fillResults(box) {
  const books = shown();
  if (!books.length) {
    const [title, text] = !lib.books.length ? ['No books yet', lib.status && !/^\d/.test(lib.status) ? lib.status : 'Add some EPUB files to begin.']
      : words ? ['Nothing found', 'Try fewer or shorter words.']
      : place.kind && !inPlace().length ? ['Nothing here yet', `Open a book, or choose several, to put them on this ${place.kind === 'tag' ? 'tag' : 'shelf'}.`.replace('put them on this tag', 'give them this tag')]
      : [`No ${FILTERS[filter].toLowerCase()} books`, ''];
    box.replaceChildren(h('div.empty', null, h('h2', null, title), text));
    return;
  }
  box.replaceChildren(!rows ? h('div.grid', null, books.map(tile)) : wide.matches ? table(books) : h('div.rows', null, books.map(line)));
}

/** Holding a finger on a book starts choosing several. */
function touchable(el, book) {
  let timer = 0, held = false, x = 0, y = 0;
  const stop = () => clearTimeout(timer);
  el.addEventListener('pointerdown', (e) => {
    held = false; x = e.clientX; y = e.clientY;
    if (e.pointerType === 'touch' && !picked) timer = setTimeout(() => { held = true; picked = new Set([book.id]); if (navigator.vibrate) navigator.vibrate(20); draw(); swallow(); }, 450);
  });
  el.addEventListener('pointermove', (e) => { if (Math.abs(e.clientX - x) + Math.abs(e.clientY - y) > 12) stop(); });
  for (const name of ['pointerup', 'pointercancel', 'pointerleave']) el.addEventListener(name, stop);
  el.addEventListener('contextmenu', (e) => { if (held || matchMedia('(pointer:coarse)').matches) e.preventDefault(); });
  el.addEventListener('click', (e) => {
    if (held) { held = false; return; }
    if (picked || e.ctrlKey || e.metaKey) toggle(book.id); else go('#/book/' + book.id);
  });
  return el;
}

/** The tap that ends a long press would land on the redrawn page and undo the choice. */
function swallow() {
  const eat = (e) => { e.stopPropagation(); e.preventDefault(); };
  addEventListener('click', eat, true);
  addEventListener('pointerup', () => setTimeout(() => removeEventListener('click', eat, true), 80), { once: true });
  addEventListener('pointercancel', () => removeEventListener('click', eat, true), { once: true });
}

function toggle(id) {
  const y = scrollY;
  picked = new Set(picked || []);
  if (!picked.delete(id)) picked.add(id);
  draw();
  scrollTo(0, y);
}

function tile(book) {
  const on = picked && picked.has(book.id);
  const names = [h('span.cut.t', null, book.title), h('span.cut.a', null, book.authors || ' ')];
  const mark = picked ? h('span.mark', null, icon('check', 18))
    : wide.matches && h('span.mark', { title: 'Choose', onclick(e) { e.stopPropagation(); toggle(book.id); } }, icon('check', 18));
  return touchable(h('button.tile' + (on ? '.on' : open === book.id && !picked ? '.open' : ''), { 'aria-pressed': picked ? String(!!on) : null }, cover(book), mark, h('span.names', null, names)), book);
}

function line(book) {
  const on = picked && picked.has(book.id);
  return touchable(h('button.line' + (on ? '.on' : ''), { 'aria-pressed': picked ? String(!!on) : null }, cover(book, true),
    h('div.grow', null, h('div.cut.t', null, book.title), h('div.cut.a', null, book.authors)),
    picked ? on && h('span.ok', null, icon('check', 20)) : book.state !== 'unread' && h('span.pill.' + book.state, null, FILTERS[book.state])), book);
}

function table(books) {
  return h('div.table', null, h('table', null,
    h('thead', null, h('tr', null, h('th.w1', { scope: 'col' }, h('span.sr', null, 'Chosen')), h('th', { scope: 'col' }, 'Title'), h('th.w3', { scope: 'col' }, 'Author'), h('th.w4', { scope: 'col' }, 'Status'), h('th.w5.num', { scope: 'col' }, 'Size'))),
    h('tbody', null, books.map((book) => {
      const on = !!(picked && picked.has(book.id));
      return h('tr' + (on ? '.on' : open === book.id ? '.open' : ''), { onclick: () => picked ? toggle(book.id) : go('#/book/' + book.id) },
        h('td', { onclick: (e) => e.stopPropagation() }, h('input', { type: 'checkbox', checked: on, 'aria-label': `Choose ${book.title}`, onchange: () => toggle(book.id) })),
        h('th', { scope: 'row' }, h('div.row', null, cover(book, true), h('div.grow', null, h('a.cut.t', { href: '#/book/' + book.id, onclick(e) { if (picked) e.preventDefault(); } }, book.title), h('div.cut.f', null, book.file)))),
        h('td.cut', null, book.authors), h('td', null, h('span.pill.' + book.state, null, FILTERS[book.state])), h('td.num', null, sizeText(book.size)));
    }))));
}

function deeds() {
  const books = () => [...picked].map(byId).filter(Boolean);
  return [
    free() && ['shelf', wide.matches ? 'Add to shelf' : 'Shelf', () => chooseGroups('shelf', books())],
    free() && ['tag', 'Tag', () => chooseGroups('tag', books())],
    ['down', 'Download', () => download(books())],
    free() && ['trash', 'Delete', () => askDelete(books()), true],
  ].filter(Boolean);
}

function pickedBar() {
  const visible = shown().map((b) => b.id);
  const everything = visible.length > 0 && visible.every((id) => picked.has(id));
  return h('div.picked' + (wide.matches ? '.dark' : ''), null, iconButton('close', 'Stop choosing', () => { picked = null; draw(); }),
    h('b', { 'aria-live': 'polite' }, picked.size ? count(picked.size) : 'Choose books'),
    button(everything ? 'None' : 'All', () => { picked = new Set(everything ? [] : visible); draw(); }, '.text'),
    wide.matches && deeds().map(([name, label, act, bad]) => { const b = button(label, act, '.text' + (bad ? '.bad' : ''), name); b.disabled = !picked.size; return b; }));
}

function download(books) {
  const save = (url) => { const a = h('a', { href: url, download: '' }); document.body.append(a); a.click(); a.remove(); };
  if (books.length === 1) save('/api/file/' + books[0].id);
  else attempt(async () => save((await ask('zip', { ids: books.map((b) => b.id) })).url));
}

// ---------- one book ----------

function bookPage(book) {
  return [h('header.bar', null, iconButton('back', 'Back', () => go(placeHash()))), h('div.book', null, bookParts(book))];
}

function bookParts(book) {
  const groups = [...book.shelves.map((n) => ['shelf', n]), ...book.tags.map((n) => ['tag', n])];
  const state = book.state !== 'unread' && h('span.pill.' + book.state, null, FILTERS[book.state]);
  const area = wide.matches && h('textarea', { id: 'note', placeholder: free() ? 'Write a note' : 'Nothing here yet.', value: book.note, readOnly: !free(), oninput() { keep.hidden = this.value === book.note; } });
  if (area) area.defaultValue = book.note;
  const keep = h('button.btn.text', { hidden: true, onclick: () => change('note', { id: book.id, note: area.value }).then((ok) => ok && toast('Note saved')) }, 'Save');
  return [
    wide.matches && h('div.shut', null, iconButton('close', 'Close', () => go(placeHash()))),
    h('div.head', null, cover(book), h('div.grow', null, state, h('h1', null, book.title), h('div.dim', null, book.authors), book.series && h('div.dim', null, book.series), h('div.dim', null, openedText(book)))),
    h('div.acts', null,
      h('a.act', { href: '/api/file/' + book.id, download: book.file }, icon('down'), 'Download'),
      free() && h('button.act', { onclick: () => askRename(book) }, icon('edit'), 'Rename'),
      free() && h('button.act.bad', { onclick: () => askDelete([book]) }, icon('trash'), 'Delete')),
    free() && h('label.done', null, 'Finished', h('input.switch', { type: 'checkbox', role: 'switch', checked: book.state === 'finished', onchange() { change('finished', { id: book.id, on: this.checked }).then((ok) => { if (!ok) this.checked = !this.checked; }); } })),
    (free() || groups.length > 0) && h('section', null, h('div.sec', null, h('h2', null, 'Shelves and tags')), h('div.wrap', null,
      groups.map(([kind, name]) => h('button.chip', { onclick: () => go(link(kind, name)) }, icon(kind, 18), h('span.cut', null, name))),
      free() && h('button.chip', { onclick: () => chooseGroups(null, [book]) }, icon('add', 18), groups.length ? 'Change' : 'Add'))),
    area ? h('section', null, h('div.sec', null, h('h2', null, h('label', { htmlFor: 'note' }, 'My note')), keep), area)
      : h('section', null, h('div.sec', null, h('h2', null, 'My note'), free() && button(book.note ? 'Edit' : 'Add', () => editNote(book), '.text')), h('p.note' + (book.note ? '' : '.dim'), null, book.note || 'Nothing here yet.')),
    h('dl', null, [['File', book.file], ['Folder', book.folder], ['Size', sizeText(book.size)], ['Added', new Date(book.added).toLocaleDateString()]].map(([a, b]) => h('div', null, h('dt', null, a), h('dd', null, b)))),
  ];
}

function openedText(book) {
  if (!book.opened) return 'Not opened yet';
  const day = (d) => new Date(d).setHours(0, 0, 0, 0);
  const days = Math.round((day(Date.now()) - day(book.opened)) / 86400000);
  const page = book.pages ? `Page ${book.page} of ${book.pages} · last opened ` : 'Last opened ';
  return page + (days <= 0 ? 'today' : days === 1 ? 'yesterday' : days < 7 ? `${days} days ago` : new Date(book.opened).toLocaleDateString());
}

// ---------- shelves, tags, the Nook ----------

function shelvesPage() {
  const books = (key, name) => lib.books.filter((b) => b[key].includes(name));
  return [
    h('h1.title', null, 'Shelves'),
    h('div.shelves', null, lib.shelves.map((name) => {
      const mine = books('shelves', name);
      return h('a.shelf', { href: link('shelf', name) }, h('div.stack', null, mine.slice(0, 3).map((b) => cover(b))), h('div', null, h('div.cut.t', null, name), h('div.a', null, count(mine.length))));
    }), free() && h('button.shelf.new', { onclick: () => newGroup('shelf') }, icon('add', 28), 'New shelf')),
    h('section.tags', null, h('div.sec', null, h('h2', null, 'Tags'), free() && button('New tag', () => newGroup('tag'), '.text', 'add')),
      lib.tags.length ? h('div.wrap', null, lib.tags.map((name) => h('button.chip', { onclick: () => go(link('tag', name)) }, icon('tag', 18), h('span.cut', null, name), h('small', null, String(books('tags', name).length)))))
        : h('p.dim', null, 'No tags yet.')),
  ];
}

function nookPage() {
  const line = (name, title, text, end) => h('div', null, icon(name), h('div.grow', null, h('b', null, title), h('small', null, text)), end);
  return [h('h1.title', null, 'Your Nook'), h('div.narrow', null,
    h('section.space', null, 'Free space', h('strong', null, sizeText(lib.free)), h('progress.thick', { max: 100, value: lib.total ? 100 - lib.free * 100 / lib.total : 0, 'aria-label': 'Space in use' }),
      `${count(lib.books.length)}, ${sizeText(lib.books.reduce((n, b) => n + b.size, 0))}`),
    h('section.group', null,
      line('clock', 'Web access turns off by itself', `After ${lib.idle} minutes without use`),
      line('down', 'Notes and marks', 'Your notes, finished marks, shelves and tags in one file', h('a.icon.tonal', { href: '/api/backup', download: '', 'aria-label': 'Download notes and marks' }, icon('down')))),
    free() ? [feedSection(), clubSection()] : h('p.dim', null, 'You can add books and take copies here. To change more, allow it on the Nook: Settings, “Wi-Fi and web access”.'),
    button('Turn off web access', () => attempt(async () => { await ask('off', {}); setMode('off'); }), '.big', 'power'),
    h('p.dim', null, 'Web access keeps the Nook awake and uses its battery. To turn it on again, use Settings on the Nook.'))];
}

/** The feeds of the Nook: added by address or from the list of another program. */
let feeds = null;
function feedSection() {
  const box = h('section.friends');
  const failed = (e) => { if (e instanceof Gone) setMode('lost'); else toast(e.message); };
  let found = [];
  let isBusy = false;
  const send = async (data) => {
    if (isBusy) return false;
    isBusy = true;
    try {
      const answer = await ask('feed', data);
      found = answer.found || [];
      if (answer.feeds) feeds = answer.feeds;
      if (answer.words) toast(answer.words);
      fill();
      return true;
    } catch (e) {
      failed(e);
      return false;
    } finally {
      isBusy = false;
    }
  };
  const input = h('input', { type: 'text', inputMode: 'url', autocapitalize: 'none', autocomplete: 'off', spellcheck: false, 'aria-label': 'Address of a website or feed', placeholder: 'Address of a website or feed' });
  const add = h('button.btn.tonal', null, 'Find feeds');
  const form = h('form', { async onsubmit(e) {
    e.preventDefault();
    const address = input.value.trim();
    if (!address) return;
    // Looking at a website can take a while.
    add.textContent = 'Looking…';
    if (await send({ do: 'find', address })) input.value = '';
    add.textContent = 'Find feeds';
  } }, h('div.field', null, input), add);
  const list = h('input', { type: 'file', accept: '.opml,.xml,text/xml,text/x-opml', hidden: true, async onchange() {
    const file = this.files[0];
    if (!file) return;
    const text = await file.text();
    this.value = '';
    send({ do: 'list', text });
  } });
  const remove = (feed) => dialog(`Remove “${feed.name}”?`, h('p', null, 'Its articles go too. The ones you saved stay.'), 'Remove', async () => {
    feeds = (await ask('feed', { do: 'remove', address: feed.address })).feeds;
    fill();
  });
  const row = (feed, end) => h('li', null, h('div.grow', null, h('b', null, feed.name), h('small', null, feed.about)), end);
  const fill = () => box.replaceChildren(h('b', null, 'Feeds'), h('p.dim', null, 'New articles from websites, to read on the Nook.'),
    ...(!feeds ? [h('p.dim', null, 'Looking…')] : [
      form,
      found.length > 0 && h('p.dim', null, 'This website has several. Choose the ones you want.'),
      found.length > 0 && h('ul.feeds', null, found.map((feed) => row(feed, button('Follow', async () => {
        const rest = found.filter((one) => one !== feed);
        if (await send({ do: 'add', address: feed.address })) { found = rest; fill(); }
      }, '.tonal')))),
      feeds.length > 0 && h('ul.feeds', null, feeds.map((feed) => row(feed, iconButton('trash', `Remove ${feed.name}`, () => remove(feed))))),
      h('div.wrap', null, button('Add a list (OPML)', () => list.click(), '.tonal'), feeds.length > 0 && h('a.btn.tonal', { href: '/api/feedlist', download: '' }, 'Download the list'), list),
    ].filter(Boolean)));
  fill();
  // Asked each time, as feeds are added and removed on the Nook too.
  ask('feeds').then((answer) => { feeds = answer.feeds; fill(); }, failed);
  return box;
}

/** Friends far away: invitations written and taken. */
let club = null;
function clubSection() {
  const box = h('section.friends');
  const fill = () => box.replaceChildren(...(!club ? [h('p.dim', null, 'Looking…')] : club.mailbox ? friends() : off()));
  const failed = (e) => { if (e instanceof Gone) setMode('lost'); else toast(e.message); };
  const title = () => h('b', null, 'Connect with a Nook far away');
  const off = () => [title(), h('p.dim', null, 'The online mailbox is off. You can turn it on on the Nook: Settings, “Book club”.')];
  const friends = () => {
    const text = h('textarea', { readOnly: true, hidden: true, 'aria-label': 'Your invitation' });
    const copy = button('Copy', async () => {
      text.select();
      // Without a secure connection browsers offer only the old way.
      if (document.execCommand('copy')) toast('Copied'); else toast('Copy the marked text yourself');
    }, '.tonal');
    copy.hidden = true;
    const area = h('textarea', { 'aria-label': 'The invitation you got', placeholder: 'Paste an invitation you got: NOOK-…-END' });
    return [title(),
      h('p.dim', null, 'Write an invitation and send it to one person by mail or chat. Send it only to them: whoever has the text can use it, once, for two weeks.'),
      h('div.wrap', null, button('Write an invitation', async () => {
        try { text.value = (await ask('invite', {})).text; text.hidden = copy.hidden = false; text.select(); } catch (e) { failed(e); }
      }, '.tonal'), copy), text, area,
      h('div.wrap', null, button('Take the invitation', async () => {
        try { club = await ask('accept', { text: area.value }); toast(club.words); fill(); } catch (e) { failed(e); }
      }, '.tonal'))];
  };
  fill();
  // Asked each time, as the mailbox can be turned off on the Nook.
  ask('club').then((c) => { club = c; fill(); }, failed);
  return box;
}

// ---------- pages without the library ----------

let wrongCode = '';
let typed = '';

function codePage() {
  const boxes = [0, 1, 2, 3].map(() => h('span', { 'aria-hidden': 'true' }));
  const show = () => boxes.forEach((b, i) => { b.textContent = typed[i] || ''; b.classList.toggle('at', i === Math.min(typed.length, 3)); });
  const input = h('input', { type: 'text', inputMode: 'numeric', autocomplete: 'one-time-code', 'aria-label': 'The 4 digits on your Nook', 'aria-describedby': 'wrong', value: typed, oninput() {
    typed = this.value.replace(/\D/g, '').slice(0, 4);
    this.value = typed;
    show();
    if (typed.length === 4) enter(typed);
  } });
  show();
  const left = queue.filter((u) => u.state === 'wait').length;
  return h('div.full', null, h('div.mark', null, icon('nook', 44)), h('h1', null, 'Enter the code on your Nook'),
    h('p', null, 'It’s on the Nook’s screen while web access is on. You’ll get a new code each time.' + (left ? ` Then ${left === 1 ? 'the last book goes' : `the other ${left} books go`} across.` : '')),
    h('form', { onsubmit(e) { e.preventDefault(); if (typed.length === 4) enter(typed); } }, h('div.code', null, input, boxes),
      h('p.wrong', { id: 'wrong', role: 'alert' }, wrongCode), h('button.btn.fill.big', null, 'Connect')));
}

let entering = false;
async function enter(code) {
  if (entering) return;
  entering = true;
  try {
    await ask('login', { code }, 15000);
    wrongCode = '';
    typed = '';
    await load();
  } catch (e) {
    typed = '';
    if (e instanceof Gone) setMode('lost');
    else { wrongCode = e.message; mode = 'code'; draw(); }
  } finally {
    entering = false;
  }
}

function lostPage() {
  const added = queue.filter((u) => u.state === 'done').length;
  const left = queue.filter((u) => u.state === 'wait').length;
  return h('div.full', null, h('div.mark.warn', null, icon('off', 44)), h('h1', null, 'Your Nook isn’t answering'),
    h('p', null, 'Web access may have turned itself off, or the Wi-Fi dropped. This page keeps trying.'),
    h('ol', null, h('li', null, 'Wake the Nook and check its Wi-Fi.'), h('li', null, 'Turn on web access in Settings.'), h('li', null, 'Enter the new code here.')),
    left > 0 && h('p', null, `${added ? `${count(added)} ${added === 1 ? 'was' : 'were'} added. ` : ''}${count(left)} will go across when it’s back, if you keep this page open.`),
    h('button.btn.fill.big', { onclick: () => waitForNook(true) }, 'Try again'));
}

const offPage = () => h('div.full', null, h('div.mark', null, icon('power', 44)), h('h1', null, 'Web access is off'),
  h('p', null, 'You can close this page. To use it again, turn on web access in Settings on the Nook.'),
  h('button.btn.big', { onclick: () => { setMode('lost'); } }, 'Connect again'));

// ---------- adding ----------

/** state: wait, send, done, have (you own it), bad */
let queue = [];
let hidden = false;
const sending = () => queue.some((u) => u.state === 'wait' || u.state === 'send');
const choose = () => { if (lib && !lib.ready) toast('Disconnect the Nook’s cable first.'); else $('picker').click(); };

function add(files) {
  if (!files.length) return;
  // A new round starts a new list.
  if (!sending()) queue = queue.filter((u) => u.state === 'have');
  for (const file of files) {
    const good = /\.epub$/i.test(file.name);
    const message = !good ? 'Not added. Only EPUB books work here.' : !file.size ? 'Not added. This file is empty.' : '';
    queue.push({ file, name: file.name, state: message ? 'bad' : 'wait', sent: 0, tries: 0, message });
  }
  hidden = false;
  if (!wide.matches) go('#/adding');
  draw();
  nextUpload();
}

function nextUpload() {
  if (mode !== 'in' || queue.some((u) => u.state === 'send')) return;
  const u = queue.find((one) => one.state === 'wait');
  if (!u) return;
  u.state = 'send';
  u.sent = 0;
  u.before = u.before || new Set(lib.books.map((b) => b.id));
  const x = u.request = new XMLHttpRequest();
  let quiet = 0;
  // The Nook may lose its Wi-Fi without the browser noticing for minutes. Short drops mend themselves within seconds.
  // Once everything is sent, the Nook still has to read the book, and that takes longer.
  const alive = () => { clearTimeout(quiet); quiet = setTimeout(() => x.abort(), u.sent < u.file.size ? 30000 : 90000); };
  const over = (fields) => {
    clearTimeout(quiet);
    if (u.state !== 'send') return;
    Object.assign(u, fields, { request: null });
    draw();
    nextUpload();
  };
  const lost = () => {
    clearTimeout(quiet);
    if (u.state !== 'send') return;
    // Without an end, a book that always fails would keep the Nook awake.
    if (++u.tries >= 5) over({ state: 'bad', message: 'Not added. The connection broke off too often.' }); else setMode('lost');
  };
  x.open('POST', '/api/upload?name=' + encodeURIComponent(u.name) + (u.keep ? '&keep=1' : ''));
  x.setRequestHeader('X-Nook', '1');
  x.setRequestHeader('Content-Type', 'application/epub+zip');
  x.upload.onprogress = (e) => { u.sent = e.loaded; alive(); tellProgress(u); };
  x.onerror = x.onabort = async () => {
    // A file that was moved or deleted looks the same as a lost connection.
    try { await u.file.slice(0, 1).arrayBuffer(); } catch (e) { over({ state: 'bad', message: 'This file can’t be read any more.' }); return; }
    lost();
  };
  x.onload = () => {
    let body = {};
    try { body = JSON.parse(x.responseText); } catch (e) { /* no message then */ }
    if (x.status === 401) { clearTimeout(quiet); u.state = 'wait'; setMode('code'); return; }
    if (x.status !== 200) return over({ state: 'bad', message: body.error || 'Something went wrong. Try again.' });
    const same = body.token && byId(body.have);
    if (same && u.tries && !u.before.has(same.id) && same.size === u.file.size) {
      // It arrived the first time, only the answer got lost.
      ask('upload/' + body.token, { keep: false }).catch(() => {});
      return over({ state: 'done', id: same.id });
    }
    if (body.token) return over({ state: 'have', token: body.token, title: body.title, authors: body.authors, id: body.have });
    put(body.book);
    lib.free -= u.file.size;
    over({ state: 'done', id: body.book.id });
  };
  alive();
  draw();
  x.send(u.file);
}

function cancel(u) {
  const request = u.request;
  queue = queue.filter((one) => one !== u);
  u.state = 'gone';
  if (request) request.abort();
  draw();
  nextUpload();
}

const settle = (u, keep) => attempt(async () => {
  let answer;
  try {
    answer = await ask('upload/' + u.token, { keep });
  } catch (e) {
    if (e.status !== 404) throw e;
    // Web access was off in between, and the Nook no longer has the file.
    if (keep) { Object.assign(u, { state: 'wait', keep, sent: 0 }); draw(); nextUpload(); return; }
    answer = {};
  }
  if (answer.book) { put(answer.book); Object.assign(u, { state: 'done', id: answer.book.id }); } else queue = queue.filter((one) => one !== u);
  draw();
});

const share = (u) => u.file.size ? Math.min(100, u.sent * 100 / u.file.size) : 0;
/** The last bit is the Nook reading the book. */
const sentText = (u) => u.sent >= u.file.size ? 'Almost there' : `${(u.sent / 1e6).toFixed(1)} of ${sizeText(u.file.size)}`;

function totals() {
  const mine = queue.filter((u) => ['wait', 'send', 'done'].includes(u.state));
  const done = mine.filter((u) => u.state === 'done').length;
  const all = mine.reduce((n, u) => n + u.file.size, 0);
  const sent = mine.reduce((n, u) => n + (u.state === 'done' ? u.file.size : Math.min(u.sent, u.file.size)), 0);
  const title = !mine.length ? 'Nothing added yet' : done === mine.length ? `${count(done)} added` : `${done} of ${mine.length} added`;
  return { done, title, part: all ? sent * 100 / all : 0, text: sending() ? 'Keep this page open until they’re all across.' : queue.some((u) => u.state === 'have') ? 'Some books need an answer.' : done ? 'You can close this page.' : '' };
}

/** Without drawing everything again. */
function tellProgress(u) {
  document.querySelectorAll('[data-sent]').forEach((el) => { if (el.tagName === 'PROGRESS') el.value = share(u); else el.textContent = sentText(u); });
  document.querySelectorAll('[data-total]').forEach((el) => { el.value = totals().part; });
}

function uploadList() {
  const kind = (name) => h('span.kind', null, icon(name));
  return h('ul.rows', null, queue.map((u) => {
    const book = u.id && byId(u.id);
    const names = (title, ...rest) => h('div.grow', null, h('div.cut.t', null, title), rest);
    const sub = (text, data) => h('div.a', data, text);
    if (u.state === 'done') return h('li.up', null, h('div.row', null, book ? cover(book, true) : kind('file'), names(book ? book.title : u.name, sub(book ? book.authors : '')), h('span.ok', { role: 'img', 'aria-label': 'Added' }, icon('check', 20))));
    if (u.state === 'have') return h('li.up.have', null, h('div.row', null, book ? cover(book, true) : kind('file'), names(u.title, sub('Already on the Nook'))),
      h('div.ask', null, button('Keep both', () => settle(u, true), '.text'), button('Skip', () => settle(u, false), '.fill')));
    if (u.state === 'bad') return h('li.up.bad', null, h('div.row', null, kind('warn'), names(u.name, sub(u.message)), iconButton('close', `Dismiss ${u.name}`, () => cancel(u))));
    return h('li.up', null, h('div.row', null, kind('file'),
      u.state === 'send' ? names(u.name, sub(sentText(u), { 'data-sent': true }), h('progress', { max: 100, value: share(u), 'data-sent': true, 'aria-label': u.name })) : names(u.name, sub('Waiting')),
      iconButton('close', `Cancel ${u.name}`, () => cancel(u))));
  }));
}

const shelveAdded = () => chooseGroups('shelf', queue.filter((u) => u.state === 'done').map((u) => byId(u.id)).filter(Boolean));

function addingPage() {
  const t = totals();
  const shelve = free() && button('Put on a shelf', shelveAdded, '', 'shelf');
  if (shelve) shelve.disabled = !t.done;
  return [h('header.bar', null, iconButton('back', 'Back to books', () => go('#/')), h('h1.grow', null, 'Adding books')),
    queue.length ? h('section.total', null, h('h2', { 'aria-live': 'polite' }, t.title), t.text, h('progress.thick', { max: 100, value: t.part, 'data-total': true, 'aria-label': 'All books' }))
      : h('div.empty', null, h('h2', null, 'Nothing to add'), 'Choose EPUB files from this device.'),
    uploadList(), h('div.foot', null, shelve, button('Add more', choose, '.fill', 'add'))];
}

/** On a computer this stays in the corner, whatever page is open. */
function drawUploads() {
  const box = $('uploads');
  const on = mode === 'in' && wide.matches && queue.length > 0 && !hidden;
  box.className = on ? 'show' : '';
  if (!on) { box.replaceChildren(); return; }
  const t = totals();
  const y = box.scrollTop;
  box.replaceChildren(h('div.bar', null, h('div.grow', null, h('h2', { 'aria-live': 'polite' }, t.title), h('div.dim', null, t.text)),
    t.done > 0 && free() && !sending() && iconButton('shelf', 'Put on a shelf', shelveAdded),
    iconButton('close', sending() ? 'Hide' : 'Close', () => { hidden = true; if (!sending()) queue = queue.filter((u) => u.state === 'have'); draw(); })), uploadList());
  box.scrollTop = y;
}

// ---------- dialogs ----------

let toasting = 0;
function toast(text) {
  const box = $('toast');
  box.textContent = text;
  box.className = 'show';
  clearTimeout(toasting);
  toasting = setTimeout(() => { box.className = ''; }, 5000);
}

/** [act] may throw to keep the dialog open with a message. Without one, there is only a way to close it. */
function dialog(title, content, label, act, kind = '.fill') {
  const wrong = h('div.wrong', { role: 'alert' });
  const ok = act && h('button.btn' + kind, null, label);
  const box = h('dialog', { 'aria-label': title, onclose() { box.remove(); }, onclick(e) { if (e.target === box) box.close(); } },
    h('form', { onclick: (e) => e.stopPropagation(), async onsubmit(e) {
      e.preventDefault();
      if (!act || ok.disabled) return;
      ok.disabled = true;
      wrong.textContent = '';
      try {
        await act();
        box.close();
      } catch (error) {
        if (error instanceof Gone) setMode('lost'); else wrong.textContent = error.message;
      } finally {
        ok.disabled = false;
      }
    } }, h('h2', null, title), content, wrong,
    h('div.ends', null, h('button.btn' + (act ? '.text' : '.fill'), { type: 'button', onclick: () => box.close() }, act ? 'Cancel' : label), ok)));
  document.body.append(box);
  box.showModal();
  const first = box.querySelector('input:not([type=checkbox]),textarea');
  if (first) { first.focus(); if (first.select && first.tagName === 'INPUT') first.select(); }
  return box;
}

function nameField(label, value, end) {
  const input = h('input', { id: 'name', value, autocomplete: 'off', maxLength: 110 });
  return [input, [h('label.name', { htmlFor: 'name' }, label), h('div.field', null, input, end && h('span.dim', null, end))]];
}

function askRename(book) {
  const [input, field] = nameField('File name', book.file.replace(/\.epub$/i, ''), '.epub');
  dialog('Rename the file', [field, h('p.hint', null, 'The title inside the book stays the same.')], 'Rename', async () => {
    const { book: now } = await ask('rename', { id: book.id, name: input.value });
    put(now, book.id);
    // The address of a book depends on its file.
    history.replaceState(null, '', '#/book/' + now.id);
    open = now.id;
    draw();
  });
}

function askDelete(books) {
  const one = books.length === 1;
  dialog(one ? `Delete ${books[0].title}?` : `Delete ${count(books.length)}?`,
    h('p', null, `The ${one ? 'file' : 'files'} will be removed from your Nook. There’s no undo, so download a copy first if you want to keep ${one ? 'it' : 'them'}.`), 'Delete', async () => {
      const from = open;
      take(await ask('delete', { ids: books.map((b) => b.id) }));
      picked = null;
      if (from && !byId(from)) go(placeHash());
      draw();
      toast(one ? 'Deleted' : `${count(books.length)} deleted`);
    }, '.err');
}

function editNote(book) {
  const area = h('textarea', { 'aria-label': 'My note', value: book.note, rows: 7 });
  dialog('My note', h('div.pick', null, area), 'Save', async () => { take(await ask('note', { id: book.id, note: area.value })); draw(); });
}

function chooseSort() {
  const box = dialog('Sort by', h('div.pick', { role: 'radiogroup', 'aria-label': 'Sort by' }, Object.entries(SORTS).map(([key, label]) =>
    h('button.option', { type: 'button', role: 'radio', 'aria-checked': String(sort === key), onclick() { sort = key; saved.set('sort', key); box.close(); draw(); } }, label, sort === key && icon('check', 20)))), 'Close');
}

const WORD = { shelf: 'shelf', tag: 'tag' };

function newGroup(kind) {
  const [input, field] = nameField('Name', '');
  dialog(`New ${WORD[kind]}`, field, 'Create', async () => { take(await ask('group', { do: 'new', kind, name: input.value })); draw(); });
}

function editGroup(kind, name) {
  const [input, field] = nameField('Name', name);
  const box = dialog(`Edit ${WORD[kind]}`, [field, h('p.hint', null, 'Renaming or removing it leaves your books as they are.'),
    h('div.pick', null, button(`Remove this ${WORD[kind]}`, () => attempt(async () => {
      take(await ask('group', { do: 'remove', kind, name }));
      box.close();
      go('#/shelves');
    }), '.text', 'trash'))], 'Rename', async () => {
    const to = input.value.trim().replace(/\s+/g, ' ');
    if (to !== name) take(await ask('group', { do: 'rename', kind, name, to }));
    history.replaceState(null, '', link(kind, to));
    place = { ...place, name: to };
    draw();
  });
}

/** Shelves, tags or both, as switches. With several books, a switch is on when all of them are there. */
function chooseGroups(only, books) {
  const ids = books.map((b) => b.id);
  const box = h('div.pick');
  const fill = () => {
    const now = ids.map(byId).filter(Boolean);
    box.replaceChildren(...['shelf', 'tag'].filter((k) => !only || k === only).map((kind) => {
      const key = kind === 'tag' ? 'tags' : 'shelves';
      const flip = (name, on) => attempt(async () => { take(await ask('group', { do: on ? 'put' : 'take', kind, name, ids })); fill(); draw(); });
      const input = h('input', { 'aria-label': `New ${WORD[kind]}`, placeholder: `New ${WORD[kind]}`, autocomplete: 'off', maxLength: 80, onkeydown(e) { if (e.key === 'Enter') { e.preventDefault(); make(); } } });
      const make = () => { if (input.value.trim()) flip(input.value, true); };
      return h('section', null, !only && h('div.sec', null, h('h2', null, kind === 'tag' ? 'Tags' : 'Shelves')),
        h('div.wrap', null, lib[key].map((name) => {
          const on = now.length > 0 && now.every((b) => b[key].includes(name));
          return h('button.chip', { type: 'button', 'aria-pressed': String(on), onclick: () => flip(name, !on) }, icon(on ? 'check' : kind, 18), h('span.cut', null, name));
        })), h('div.field', { className: 'field newname' }, input, h('button.icon', { type: 'button', 'aria-label': `Add this ${WORD[kind]}`, onclick: make }, icon('add'))));
    }));
  };
  fill();
  dialog(books.length === 1 ? books[0].title : count(books.length), box, 'Done').querySelector('.ends button').focus();
}

// ---------- start ----------

$('picker').addEventListener('change', function () { const files = [...this.files]; this.value = ''; add(files); });

let dragging = 0;
const holdsFiles = (e) => mode === 'in' && e.dataTransfer && [...e.dataTransfer.types].includes('Files');
function showDrop(e) {
  const n = [...e.dataTransfer.items].filter((i) => i.kind === 'file').length;
  $('drop').replaceChildren(h('div.mark', null, icon('up', 56)), h('h2', null, n ? `Drop to add ${count(n)}` : 'Drop to add books'), 'They’ll go into My Files on the Nook.');
  $('drop').hidden = false;
}
addEventListener('dragenter', (e) => { if (holdsFiles(e)) { e.preventDefault(); if (dragging++ === 0) showDrop(e); } });
addEventListener('dragover', (e) => { if (holdsFiles(e)) e.preventDefault(); });
addEventListener('dragleave', (e) => { if (holdsFiles(e) && --dragging <= 0) { dragging = 0; $('drop').hidden = true; } });
addEventListener('drop', (e) => {
  if (!holdsFiles(e)) return;
  e.preventDefault();
  dragging = 0;
  $('drop').hidden = true;
  if (lib.ready) add([...e.dataTransfer.files]); else toast('Disconnect the Nook’s cable first.');
});

addEventListener('keydown', (e) => {
  if (e.key !== 'Escape' || mode !== 'in' || document.querySelector('dialog')) return;
  if (picked) { picked = null; draw(); } else if (open) go(placeHash());
});
addEventListener('beforeunload', (e) => { if (sending()) e.preventDefault(); });
addEventListener('hashchange', route);
wide.addEventListener('change', draw);
// Back to this page after a while: the Nook may have changed, or gone to sleep.
document.addEventListener('visibilitychange', () => {
  if (document.hidden) return;
  if (mode === 'lost') waitForNook(true);
  else if (mode === 'in' && !sending() && Date.now() - loadedAt > 20000 && !document.querySelector('dialog')) attempt(load);
});

if (/^#\d{4}$/.test(location.hash)) route();
else {
  route();
  load().catch((e) => { if (e instanceof Gone) setMode('lost'); else if (mode === 'wait') setMode('code'); });
}
