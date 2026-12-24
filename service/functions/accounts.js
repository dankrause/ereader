/**
 * Accounts. Nooks only know this service; that Firebase keeps the addresses and passwords stays in here. Somebody new
 * needs a code from a member. An account that was made in any other way isn't in `accounts`, and gets nothing.
 *
 * POST /account/create  {name, email, password, code}
 * POST /account/enter   {email, password}
 * POST /account/renew   {token}      a new pass, as each is only good for an hour
 * POST /account/reset   {email}      a mail with a link for a new password
 *
 * And with the pass:
 * POST /account/mail                 the mail that asks to confirm the address, once more
 * POST /account/check                whether that has happened
 * POST /account/delete               for a wrong address, before it is confirmed
 */
import { createHash, timingSafeEqual } from 'node:crypto';
import { getAuth } from 'firebase-admin/auth';
import { Refusal, line } from './club.js';
import * as people from './people.js';

const WINDOW = 15 * 60000;
/** Questions in a quarter of an hour, from one address of the internet or about one email address. */
const MOST = { create: 10, enter: 20, renew: 60, mail: 5, reset: 5, to: 3 };

export class Busy extends Error {}

const refuse = (words) => {
  throw new Refusal(words);
};
const hash = (text) => createHash('sha256').update(text).digest();
export const cleanInvitation = (text) => String(text ?? '').toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 40);

/** The last one is what Google saw; those before it can be made up. With IPv6 a home has endless ones that begin alike. */
export function ipOf(forwarded) {
  const ip = forwarded.split(',').at(-1).trim();
  if (!ip.includes(':') || ip.includes('.')) return ip;
  const [head, tail] = ip.split('::').map((part) => (part ? part.split(':') : []));
  const all = tail ? [...head, ...Array(8 - head.length - tail.length).fill('0'), ...tail] : head;
  return all.slice(0, 4).map((n) => parseInt(n, 16).toString(16)).join(':');
}

const WORDS = {
  EMAIL_EXISTS: 'There is an account with this address already. Choose “I have an account”.',
  INVALID_LOGIN_CREDENTIALS: 'The address or the password isn’t right.',
  EMAIL_NOT_FOUND: 'The address or the password isn’t right.',
  INVALID_PASSWORD: 'The address or the password isn’t right.',
  USER_DISABLED: 'This account has been closed.',
  TOO_MANY_ATTEMPTS_TRY_LATER: 'Too many tries. Wait a few minutes.',
};
/** The renewing token is of no use any more: after a new password, or when the account is gone. */
const OVER = ['TOKEN_EXPIRED', 'USER_NOT_FOUND', 'USER_DISABLED', 'INVALID_REFRESH_TOKEN'];

export function accounts({ db, key, first, savePerson, read }) {
  const at = {
    account: (uid) => db.doc(`accounts/${uid}`),
    invitation: (code) => db.doc(`invitations/${code}`),
    person: (uid) => db.doc(`people/${uid}`),
    limit: (id) => db.doc(`limits/${id}`),
  };
  const known = new Set();

  /** Firebase's own sign-in, which has no other way for passwords and mails. */
  async function google(host, path, body) {
    const test = process.env.FIREBASE_AUTH_EMULATOR_HOST;
    const response = await fetch(`${test ? `http://${test}/` : 'https://'}${host}.googleapis.com/v1/${path}?key=${key()}`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
    });
    const answer = await response.json();
    if (response.ok) return answer;
    const code = String(answer.error?.message ?? response.status).split(' ')[0];
    throw Object.assign(new Error(code), { code });
  }

  const ask = (what, body) => google('identitytoolkit', `accounts:${what}`, body).catch((e) => {
    if (WORDS[e.code]) refuse(WORDS[e.code]);
    throw e;
  });

  /** Counts, also across restarts. Few documents for all, so that nothing has to be cleared: some share one. */
  async function limit(kind, who, now) {
    const ref = at.limit(`${kind}-${hash(who).toString('hex').slice(0, 3)}`);
    const isOver = await db.runTransaction(async (t) => {
      const window = Math.floor(now / WINDOW);
      const old = (await t.get(ref)).data();
      const n = old?.window === window ? old.n + 1 : 1;
      if (n > MOST[kind]) return true;
      t.set(ref, { window, n });
      return false;
    });
    if (isOver) throw new Busy();
  }

  const session = (a) => ({ uid: a.localId ?? a.user_id, pass: a.idToken ?? a.id_token, token: a.refreshToken ?? a.refresh_token, seconds: Number(a.expiresIn ?? a.expires_in) || 3600 });
  const isMember = async (uid) => {
    if (!known.has(uid) && (await at.account(uid).get()).exists) known.add(uid);
    return known.has(uid);
  };

  const userAt = (email) => getAuth().getUserByEmail(email).catch((e) => {
    if (e.code === 'auth/user-not-found') return null;
    throw e;
  });

  const isFirst = (code) => {
    const real = cleanInvitation(first());
    return real.length >= 12 && timingSafeEqual(hash(real), hash(code));
  };

  /** Takes the code out of the world and writes down who came with it. */
  const admit = (uid, email, name, code, now) => db.runTransaction(async (t) => {
    const wrong = 'Nobody gave out this code, or it was used already.';
    if (isFirst(code)) {
      const ref = at.account('first');
      const used = hash(code).toString('hex');
      if ((await t.get(ref)).data()?.used === used) refuse(wrong);
      t.set(ref, { used, uid });
      t.set(at.account(uid), { email, name, at: now, by: null, code });
      return;
    }
    if (!/^[A-Z0-9]+$/.test(code)) refuse('Type the code you got from a member.');
    const found = await t.get(at.invitation(code));
    if (!found.exists || now - found.get('at') > people.INVITATION_MS) refuse(wrong);
    const by = found.get('by');
    const host = read(await t.get(at.person(by)));
    if (host) {
      delete host.given?.[code];
      savePerson(t, host);
    }
    t.delete(found.ref);
    t.set(at.account(uid), { email, name, at: now, by, code, text: found.get('text') });
  });

  /** The account came to nothing, so the code is good again. */
  const dismiss = (uid, now) => db.runTransaction(async (t) => {
    const found = (await t.get(at.account(uid))).data();
    if (!found) return;
    const host = found.by && read(await t.get(at.person(found.by)));
    t.delete(at.account(uid));
    if (!found.by) return void t.delete(at.account('first'));
    if (!host) return;
    (host.given ??= {})[found.code] = { at: now, text: found.text };
    savePerson(t, host);
    t.set(at.invitation(found.code), { by: found.by, at: now, text: found.text });
  });

  async function sendMail(pass, email, now) {
    await limit('to', email, now);
    await ask('sendOobCode', { requestType: 'VERIFY_EMAIL', idToken: pass });
  }

  const open = {
    async create(q, now) {
      const email = people.address(q.email);
      const password = String(q.password ?? '');
      const name = line(q.name, 40);
      if (!name) refuse('Type the name others should see.');
      if (password.length < 6 || password.length > 200) refuse('The password needs at least 6 characters.');
      const auth = getAuth();
      const there = await userAt(email);
      if (there && (await isMember(there.uid))) refuse(WORDS.EMAIL_EXISTS);
      const uid = db.collection('accounts').doc().id;
      await admit(uid, email, name, cleanInvitation(q.code), now);
      try {
        // Somebody made it past us, and can do nothing with it. It mustn't keep the address from its owner.
        if (there) await auth.deleteUser(there.uid);
        await auth.createUser({ uid, email, password });
      } catch (e) {
        await dismiss(uid, now);
        if (e.code === 'auth/email-already-exists') refuse(WORDS.EMAIL_EXISTS);
        throw e;
      }
      const said = session(await ask('signInWithPassword', { email, password, returnSecureToken: true }));
      // The page has a button to send it again.
      await sendMail(said.pass, email, now).catch((e) => console.error('mail', e));
      return { ...said, uid, email, confirmed: false };
    },

    async enter(q, now) {
      const email = people.address(q.email);
      const said = session(await ask('signInWithPassword', { email, password: String(q.password ?? '').slice(0, 200) || refuse('Type a password too.'), returnSecureToken: true }));
      if (!(await isMember(said.uid))) refuse(WORDS.INVALID_LOGIN_CREDENTIALS);
      const { emailVerified } = await getAuth().getUser(said.uid);
      return { ...said, email, confirmed: emailVerified };
    },

    async renew(q) {
      try {
        return session(await google('securetoken', 'token', { grant_type: 'refresh_token', refresh_token: String(q.token ?? '') }));
      } catch (e) {
        if (OVER.includes(e.code)) return null;
        throw e;
      }
    },

    /** Says the same whether there is an account or not. */
    async reset(q, now) {
      const email = people.address(q.email);
      await limit('to', email, now);
      const there = await userAt(email);
      if (there && (await isMember(there.uid))) await ask('sendOobCode', { requestType: 'PASSWORD_RESET', email });
      return {};
    },
  };

  const inside = {
    async mail(user, now) {
      await sendMail(user.pass, user.email, now);
      return {};
    },
    async check(user) {
      return { confirmed: (await getAuth().getUser(user.uid)).emailVerified };
    },
    async delete(user, now) {
      if ((await getAuth().getUser(user.uid)).emailVerified) refuse('This account is in use.');
      await getAuth().deleteUser(user.uid);
      known.delete(user.uid);
      await dismiss(user.uid, now);
      return {};
    },
  };

  return {
    isMember,
    /** The answer, or null for "sign in again", or undefined when there is no such question. */
    async answer(what, q, user, ip, now) {
      if (Object.hasOwn(open, what)) {
        await limit(what, ip, now);
        return open[what](q, now);
      }
      if (!Object.hasOwn(inside, what)) return undefined;
      if (!user) return null;
      if (what === 'mail') await limit(what, ip, now);
      return inside[what](user, now);
    },
  };
}
