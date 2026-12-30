// Nagu server: accounts, sync and reminder pushes. One Durable Object holds all data in SQLite.
import { DurableObject } from 'cloudflare:workers';
import * as L from '../public/logic.js';
import * as C from '../public/chat.js';

const json = (data, status = 200) => new Response(JSON.stringify(data), {
  status, headers: { 'content-type': 'application/json', 'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization, content-type', 'access-control-allow-methods': 'GET, POST, PUT, DELETE, OPTIONS' },
});
import { enc, b64u, unb64u, rand, encryptPush } from './push.js';

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method === 'OPTIONS') return json({});
    if (url.pathname.startsWith('/api/')) {
      const stub = env.NAGU.get(env.NAGU.idFromName('main'));
      return stub.fetch(req);
    }
    return env.ASSETS.fetch(req);
  },
};

export class Nagu extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, name TEXT UNIQUE COLLATE NOCASE, salt TEXT, hash TEXT, created INTEGER, fails INTEGER DEFAULT 0, failAt INTEGER DEFAULT 0);
      CREATE TABLE IF NOT EXISTS sessions (token TEXT PRIMARY KEY, user TEXT, created INTEGER, seen INTEGER);
      CREATE TABLE IF NOT EXISTS items (user TEXT, id TEXT, json TEXT, upd INTEGER, srv INTEGER, PRIMARY KEY (user, id));
      CREATE TABLE IF NOT EXISTS settings (user TEXT PRIMARY KEY, json TEXT, upd INTEGER);
      CREATE TABLE IF NOT EXISTS subs (endpoint TEXT PRIMARY KEY, user TEXT, json TEXT, created INTEGER);
      CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT);
      CREATE TABLE IF NOT EXISTS chat (user TEXT, id TEXT, t INTEGER, who TEXT, text TEXT, kind TEXT, cat TEXT, quick TEXT, srv INTEGER, PRIMARY KEY (user, id));
      CREATE INDEX IF NOT EXISTS chat_srv ON chat (user, srv);`);
  }

  // ---------- small helpers ----------
  kv(k, v) {
    if (v === undefined) { const r = this.sql.exec('SELECT v FROM kv WHERE k = ?', k).toArray()[0]; return r ? r.v : null; }
    this.sql.exec('INSERT INTO kv (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v', k, v);
  }
  userOf(req) {
    const tok = (req.headers.get('authorization') || '').replace(/^Bearer\s+/i, '');
    if (!tok) return null;
    const r = this.sql.exec('SELECT user FROM sessions WHERE token = ?', tok).toArray()[0];
    if (!r) return null;
    this.sql.exec('UPDATE sessions SET seen = ? WHERE token = ?', Date.now(), tok);
    return r.user;
  }
  settings(user) {
    const r = this.sql.exec('SELECT json, upd FROM settings WHERE user = ?', user).toArray()[0];
    return r ? { ...JSON.parse(r.json), upd: r.upd } : { upd: 0 };
  }
  /** What Nagu remembers about your day (good-morning reply, last check-in...). */
  ustate(user, v) {
    if (v === undefined) { try { return JSON.parse(this.kv('st:' + user) || '{}'); } catch (e) { return {}; } }
    this.kv('st:' + user, JSON.stringify(v));
  }
  putSettings(user, raw, upd) {
    const s = { ...raw }; delete s.upd;
    this.sql.exec('INSERT INTO settings (user, json, upd) VALUES (?, ?, ?) ON CONFLICT(user) DO UPDATE SET json = excluded.json, upd = excluded.upd', user, JSON.stringify(s), upd);
  }
  srv() { return (this._srv = Math.max(Date.now(), (this._srv || 0) + 1)); }
  addChat(user, m) {
    const srv = this.srv();
    this.sql.exec('INSERT OR IGNORE INTO chat (user, id, t, who, text, kind, cat, quick, srv) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)', user, m.id, m.t, m.who, m.text, m.kind || null, m.cat || null, m.quick && m.quick.length ? JSON.stringify(m.quick) : null, srv);
    return { ...m, srv };
  }
  chatRows(user, where, ...args) {
    return this.sql.exec('SELECT id, t, who, text, kind, cat, quick, srv FROM chat WHERE user = ? AND ' + where, user, ...args).toArray()
      .map(r => ({ ...r, quick: r.quick ? JSON.parse(r.quick) : [] }));
  }
  items(user) { return this.sql.exec('SELECT json FROM items WHERE user = ?', user).toArray().map(r => JSON.parse(r.json)); }
  putItem(user, it) { this.sql.exec('INSERT INTO items (user, id, json, upd, srv) VALUES (?, ?, ?, ?, ?) ON CONFLICT(user, id) DO UPDATE SET json = excluded.json, upd = excluded.upd, srv = excluded.srv', user, it.id, JSON.stringify(it), it.upd || Date.now(), Date.now()); }

  async hashPw(pw, saltB64) {
    const key = await crypto.subtle.importKey('raw', enc.encode(pw), 'PBKDF2', false, ['deriveBits']);
    const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: unb64u(saltB64), iterations: 10000 }, key, 256);
    return b64u(bits);
  }
  newSession(user) {
    const token = b64u(rand(32)), now = Date.now();
    this.sql.exec('INSERT INTO sessions (token, user, created, seen) VALUES (?, ?, ?, ?)', token, user, now, now);
    return token;
  }

  // ---------- the API ----------
  async fetch(req) {
    const url = new URL(req.url), p = url.pathname, now = Date.now();
    let body = {};
    if (req.method === 'POST' || req.method === 'PUT') { try { body = await req.json(); } catch (e) { body = {}; } }
    try {
      if (p === '/api/register' && req.method === 'POST') {
        const name = String(body.username || '').trim(), pw = String(body.password || '');
        if (name.length < 2 || name.length > 40) return json({ error: 'Choose a username of 2 to 40 characters.' }, 400);
        if (pw.length < 6) return json({ error: 'Choose a password of at least 6 characters.' }, 400);
        if (this.sql.exec('SELECT id FROM users WHERE name = ?', name).toArray().length) return json({ error: 'That username is taken. Try another, or log in.' }, 409);
        const id = 'u' + b64u(rand(9)), salt = b64u(rand(16));
        this.sql.exec('INSERT INTO users (id, name, salt, hash, created) VALUES (?, ?, ?, ?, ?)', id, name, salt, await this.hashPw(pw, salt), now);
        if (body.settings) this.sql.exec('INSERT INTO settings (user, json, upd) VALUES (?, ?, ?)', id, JSON.stringify({ ...body.settings, name: body.settings.name || name }), now);
        return json({ token: this.newSession(id), user: { id, name } });
      }
      if (p === '/api/login' && req.method === 'POST') {
        const name = String(body.username || '').trim(), pw = String(body.password || '');
        const u = this.sql.exec('SELECT * FROM users WHERE name = ?', name).toArray()[0];
        if (!u) return json({ error: 'No account with that username. Check the spelling, or create one.' }, 401);
        if (u.fails >= 5 && now - u.failAt < 15 * L.MIN) return json({ error: 'Too many wrong passwords. Try again in 15 minutes.' }, 429);
        if (await this.hashPw(pw, u.salt) !== u.hash) {
          this.sql.exec('UPDATE users SET fails = ?, failAt = ? WHERE id = ?', (now - u.failAt < 15 * L.MIN ? u.fails : 0) + 1, now, u.id);
          return json({ error: 'Wrong password.' }, 401);
        }
        this.sql.exec('UPDATE users SET fails = 0 WHERE id = ?', u.id);
        return json({ token: this.newSession(u.id), user: { id: u.id, name: u.name } });
      }
      if (p === '/api/vapid') return json({ key: (await this.vapid()).pub });

      const user = this.userOf(req);
      if (!user) return json({ error: 'Please log in again.' }, 401);

      if (p === '/api/logout' && req.method === 'POST') {
        this.sql.exec('DELETE FROM sessions WHERE token = ?', (req.headers.get('authorization') || '').replace(/^Bearer\s+/i, ''));
        if (body.endpoint) this.sql.exec('DELETE FROM subs WHERE endpoint = ?', body.endpoint);
        return json({ ok: true });
      }
      if (p === '/api/me') { const u = this.sql.exec('SELECT id, name FROM users WHERE id = ?', user).toArray()[0]; return json({ user: u }); }
      if (p === '/api/sync') {
        const since = +url.searchParams.get('since') || 0;
        this.sweepUser(user, now);
        const rows = this.sql.exec('SELECT json FROM items WHERE user = ? AND srv > ?', user, since).toArray().map(r => JSON.parse(r.json));
        return json({ items: rows, settings: this.settings(user), now });
      }
      if (p === '/api/plan') {
        this.sweepUser(user, now);
        const S = L.settingsOf(this.settings(user));
        const items = this.items(user), st = this.ustate(user);
        const msgs = C.botPlan(S, items, st, now - 3 * L.MIN, 24).map(m => ({ id: m.id, t: m.t, kind: m.kind, text: m.text, quick: m.quick || [] }));
        const recent = this.chatRows(user, "who = 'nagu' AND kind != 'reply' AND t > ? ORDER BY t", now - 15 * L.MIN).map(m => ({ id: m.id, t: m.t, kind: m.kind, text: m.text, quick: m.quick || [] }));
        return json({ now, sound: S.sound !== false, voice: S.voice !== false, kidVoice: S.kidVoice !== false, name: S.name || '', items: L.plan(items, now, S), msgs, recent });
      }
      if (p === '/api/chat' && req.method === 'GET') {
        const since = +url.searchParams.get('since') || 0;
        const rows = since ? this.chatRows(user, 'srv > ? ORDER BY srv LIMIT 1000', since) : this.chatRows(user, 't > ? ORDER BY srv LIMIT 1000', now - 30 * L.DAY);
        return json({ messages: rows, cursor: rows.length ? rows[rows.length - 1].srv : since, now });
      }
      if (p === '/api/chat' && req.method === 'POST') {
        const text = String(body.text || '').trim().slice(0, 500);
        if (!text) return json({ error: 'Write something first.' }, 400);
        const id = typeof body.id === 'string' && /^[\w-]{4,64}$/.test(body.id) ? body.id : 'm' + now.toString(36) + b64u(rand(4));
        const dup = this.chatRows(user, '(id = ? OR id = ?)', id, 'r' + id);
        if (dup.length) return json({ messages: dup, settings: null, items: [], now });
        const raw = this.settings(user), S = L.settingsOf(raw), items = this.items(user);
        const r = C.read(text, S, items, now), eff = C.effects(r, raw, now);
        let S2 = S, changedSettings = null;
        if (eff.changed) { this.putSettings(user, eff.raw, Math.max(now, (raw.upd || 0) + 1)); changedSettings = this.settings(user); S2 = L.settingsOf(changedSettings); }
        const changed = [];
        if (r.intent === 'done') for (const iid of r.ids) {
          const it = items.find(i => i.id === iid);
          if (!it) continue;
          L.markDone(it, now, S2); this.putItem(user, it); changed.push(it);
          for (const w of L.wakeWaiting(this.items(user), iid, now)) { this.putItem(user, w); changed.push(w); }
        }
        this.ustate(user, C.afterMe(this.ustate(user), r, now, S2));
        const rp = C.reply(r, { S: S2, now, items: this.items(user), teachMs: eff.teachMs });
        const me = this.addChat(user, { id, t: now, who: 'me', text, kind: r.intent, cat: r.cat || null, quick: [] });
        const nm = this.addChat(user, { id: 'r' + id, t: now + 1, who: 'nagu', text: rp.text, kind: 'reply', cat: null, quick: rp.quick });
        await this.reschedule();
        return json({ messages: [me, nm], settings: changedSettings, items: changed, now });
      }
      if (p === '/api/items' && req.method === 'POST') {
        const incoming = Array.isArray(body.items) ? body.items.slice(0, 500) : [];
        const saved = [];
        for (const it of incoming) {
          if (!it || typeof it.id !== 'string' || it.id.length > 64) continue;
          const cur = this.sql.exec('SELECT json, upd FROM items WHERE user = ? AND id = ?', user, it.id).toArray()[0];
          if (cur && cur.upd >= (it.upd || 0)) continue;
          const was = cur ? JSON.parse(cur.json) : null;
          this.putItem(user, it);
          saved.push(it.id);
          if (it.kind !== 'habit' && it.status === 'done' && (!was || was.status !== 'done')) this.wake(user, it.id, it.doneAt || now);
          if (it.kind === 'habit' && was) {
            const k = L.dayKey(now, L.settingsOf(this.settings(user)).tz);
            if (it.log && it.log[k] && it.log[k].done && !(was.log && was.log[k] && was.log[k].done)) this.wake(user, it.id, now);
          }
        }
        await this.reschedule();
        return json({ ok: true, saved, now });
      }
      if (p === '/api/act' && req.method === 'POST') {
        const S = L.settingsOf(this.settings(user));
        const r = this.sql.exec('SELECT json FROM items WHERE user = ? AND id = ?', user, String(body.id || '')).toArray()[0];
        if (!r) return json({ error: 'Not found' }, 404);
        const it = JSON.parse(r.json);
        if (body.act === 'done') { L.markDone(it, now, S); this.putItem(user, it); this.wake(user, it.id, now); }
        else if (body.act === 'later') { L.notYet(it, now, S); this.putItem(user, it); }
        await this.reschedule();
        return json({ ok: true, item: it });
      }
      if (p === '/api/settings' && req.method === 'PUT') {
        const cur = this.settings(user);
        if ((body.upd || 0) > (cur.upd || 0)) {
          const s = { ...body }; delete s.upd;
          this.sql.exec('INSERT INTO settings (user, json, upd) VALUES (?, ?, ?) ON CONFLICT(user) DO UPDATE SET json = excluded.json, upd = excluded.upd', user, JSON.stringify(s), body.upd);
          await this.reschedule();
        }
        return json({ ok: true, settings: this.settings(user) });
      }
      if (p === '/api/subscribe' && req.method === 'POST') {
        const sub = body.subscription;
        if (!sub || !sub.endpoint || !sub.keys || !sub.keys.p256dh || !sub.keys.auth) return json({ error: 'Bad subscription' }, 400);
        this.sql.exec('INSERT INTO subs (endpoint, user, json, created) VALUES (?, ?, ?, ?) ON CONFLICT(endpoint) DO UPDATE SET user = excluded.user, json = excluded.json', sub.endpoint, user, JSON.stringify(sub), now);
        await this.reschedule();
        return json({ ok: true });
      }
      if (p === '/api/test-push' && req.method === 'POST') {
        const n = await this.pushUser(user, { title: 'Nagu', body: 'Test reminder: this is how I\'ll find you, even when the app is closed.', tag: 'test' });
        return json({ ok: true, sent: n });
      }
      return json({ error: 'Not found' }, 404);
    } catch (e) {
      return json({ error: 'Server error: ' + (e && e.message || e) }, 500);
    }
  }

  wake(user, doneId, now) {
    const all = this.items(user);
    for (const w of L.wakeWaiting(all, doneId, now)) this.putItem(user, w);
  }
  sweepUser(user, now) {
    const all = this.items(user);
    for (const t of L.sweep(all, now)) this.putItem(user, t);
  }

  // ---------- reminders: wake up at the next reminder of anyone with push turned on ----------
  async reschedule() {
    const now = Date.now(), last = +(this.kv('lastRun') || now);
    if (!this.kv('lastRun')) this.kv('lastRun', String(now));
    let next = Infinity;
    const users = this.sql.exec('SELECT DISTINCT user FROM subs').toArray().map(r => r.user);
    for (const u of users) {
      const S = L.settingsOf(this.settings(u));
      for (const it of this.items(u)) { const t = L.nextReminder(it, Math.max(last, now - 1000), S); if (t && t < next) next = t; }
    }
    for (const u of this.sql.exec('SELECT id FROM users').toArray().map(r => r.id)) {  // Nagu's own messages, for everyone
      const S = L.settingsOf(this.settings(u));
      if (!S.morning && !S.checkins) continue;
      const st = this.ustate(u), m = C.botPlan(S, this.items(u), st, Math.max(st.botUpTo || 0, now - 2 * L.MIN), 24)[0];
      if (m) next = Math.min(next, Math.max(m.t, now + 500));
    }
    const daily = now + 6 * L.HOUR;
    await this.ctx.storage.setAlarm(Math.min(next, daily));
  }
  async alarm() {
    const now = Date.now(), last = +(this.kv('lastRun') || now - L.MIN);
    const from = Math.max(last, now - 10 * L.MIN);
    this.kv('lastRun', String(now));
    const users = this.sql.exec('SELECT DISTINCT user FROM subs').toArray().map(r => r.user);
    for (const u of users) {
      const S = L.settingsOf(this.settings(u));
      this.sweepUser(u, now);
      const due = this.items(u).filter(it => { const t = L.nextReminder(it, from, S); return t && t <= now + 1000; });
      for (const it of due) {
        const lv = L.level(it, now, S), n = L.nagCount(it, now, S);
        await this.pushUser(u, { title: it.title, body: L.line(it, now, S), id: it.id, tag: 'nag-' + it.id, n, level: lv, every: it.every || 7 });
      }
    }
    for (const u of this.sql.exec('SELECT id FROM users').toArray().map(r => r.id)) await this.sendBots(u, now);
    await this.reschedule();
  }
  /** Send Nagu's own messages that are due: into the chat, and as a notification on devices with push. */
  async sendBots(u, now) {
    const S = L.settingsOf(this.settings(u));
    if (!S.morning && !S.checkins) return;
    let st = this.ustate(u), from = Math.max(st.botUpTo || 0, now - 30 * L.MIN);
    for (let i = 0; i < 6; i++) {
      const m = C.botPlan(S, this.items(u), st, from, Math.max(0.01, (now + 1000 - from) / L.HOUR))[0];
      if (!m || m.t > now + 1000) break;
      this.addChat(u, { id: m.id, t: m.t, who: 'nagu', text: m.text, kind: m.kind, cat: null, quick: m.quick });
      await this.pushUser(u, { title: 'Nagu', body: m.text, tag: 'nagu-chat', chat: true, kind: m.kind });
      st = C.afterBot(st, m);
      from = m.t;
    }
    this.ustate(u, st);
  }

  // ---------- Web Push (VAPID + aes128gcm, RFC 8291) ----------
  async vapid() {
    if (this._vapid) return this._vapid;
    let saved = this.kv('vapid');
    if (!saved) {
      const kp = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']);
      const priv = await crypto.subtle.exportKey('jwk', kp.privateKey), pub = b64u(await crypto.subtle.exportKey('raw', kp.publicKey));
      saved = JSON.stringify({ priv, pub });
      this.kv('vapid', saved);
    }
    const v = JSON.parse(saved);
    v.key = await crypto.subtle.importKey('jwk', v.priv, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['sign']);
    return (this._vapid = v);
  }
  async pushUser(user, payload) {
    const subs = this.sql.exec('SELECT endpoint, json FROM subs WHERE user = ?', user).toArray();
    let sent = 0;
    for (const s of subs) {
      try {
        const res = await this.sendPush(JSON.parse(s.json), JSON.stringify(payload));
        if (res.status === 404 || res.status === 410) this.sql.exec('DELETE FROM subs WHERE endpoint = ?', s.endpoint);
        else if (res.ok) sent++;
      } catch (e) { /* try the next device */ }
    }
    return sent;
  }
  async sendPush(sub, text) {
    const v = await this.vapid(), ep = new URL(sub.endpoint);
    const header = b64u(enc.encode(JSON.stringify({ typ: 'JWT', alg: 'ES256' })));
    const claims = b64u(enc.encode(JSON.stringify({ aud: ep.origin, exp: Math.floor(Date.now() / 1000) + 12 * 3600, sub: 'mailto:nagu-reminders@users.noreply.github.com' })));
    const sig = await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, v.key, enc.encode(header + '.' + claims));
    const jwt = header + '.' + claims + '.' + b64u(sig);
    const body = await encryptPush(sub, enc.encode(text));
    return fetch(sub.endpoint, { method: 'POST', body, headers: { authorization: `vapid t=${jwt}, k=${v.pub}`, 'content-encoding': 'aes128gcm', 'content-type': 'application/octet-stream', ttl: '600', urgency: 'high' } });
  }
}

