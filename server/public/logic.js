// Nagu shared logic, used by the server and by the web app.
// Time zones, prayer times, the reminder schedule, and the phrase rules from the Nagu phrase guide.

export const MIN = 6e4, HOUR = 36e5, DAY = 864e5;
export const ALLD = [0, 1, 2, 3, 4, 5, 6];
export const DAYN = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
export const pad = n => String(n).padStart(2, '0');
export const toM = s => { const [h, m] = String(s || '0:0').split(':').map(Number); return (h || 0) * 60 + (m || 0); };

export const DEFAULT_WORDS = [
  ['waking up', 'wake'], ['wake up', 'wake'], ['breakfast', 'wake+30'], ['morning', 'wake'], ['noon', '12:00'], ['midday', '12:00'],
  ['lunch', '14:00'], ['school', '14:00'], ['class', '14:00'], ['afternoon', '15:00'], ['evening', '18:00'],
  ['work', '18:00'], ['tonight', '20:00'], ['night', '20:00'], ['dinner', '21:00'], ['bed', 'sleep'], ['sleeping', 'sleep'], ['sleep', 'sleep'], ['midnight', '00:00'],
];
export const DEFAULTS = {
  name: '', tz: 'Asia/Dubai', city: 'Sharjah', lat: 25.3463, lng: 55.4209, hanafi: false,
  adj: { fajr: 0, dhuhr: 0, asr: 0, maghrib: 0, isha: 0 }, prayerGap: 10, habitTime: '19:00',
  level: 'stubborn', quiet: true, usualSleep: '03:00', usualWake: '12:00', nights: {}, askSleep: true,
  sound: true, voice: true, words: null,
  // Nagu's chat: good-morning message, hourly check-ins, quiet while teaching, voice
  morning: '11:40', gmRepeat: 10, checkins: true, checkGap: 60, student: 'Qudsia', kidVoice: true,
  studyTime: '20:00', studyUntil: '23:30', dnd: null,
};
export const settingsOf = s => ({ ...DEFAULTS, ...(s || {}), adj: { ...DEFAULTS.adj, ...((s || {}).adj || {}) }, nights: { ...((s || {}).nights || {}) } });

// ---------- time zones ----------
const FMT = {};
export function local(ms, tz) {
  const f = FMT[tz] || (FMT[tz] = new Intl.DateTimeFormat('en-US', { timeZone: tz, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', weekday: 'short' }));
  const o = {};
  for (const p of f.formatToParts(new Date(ms))) o[p.type] = p.value;
  return { y: +o.year, m: +o.month, d: +o.day, h: (+o.hour) % 24, mi: +o.minute, s: +o.second, wd: DAYN.indexOf(o.weekday) };
}
export function offsetMin(ms, tz) {
  const p = local(ms, tz);
  return Math.round((Date.UTC(p.y, p.m - 1, p.d, p.h, p.mi, p.s) - Math.floor(ms / 1000) * 1000) / MIN);
}
export function fromLocal(y, m, d, h, mi, tz) {
  const base = Date.UTC(y, m - 1, d, h, mi);
  let t = base;
  for (let i = 0; i < 3; i++) { const n = base - offsetMin(t, tz) * MIN; if (n === t) break; t = n; }
  return t;
}
export const dayKey = (ms, tz) => { const p = local(ms, tz); return p.y + '-' + pad(p.m) + '-' + pad(p.d); };
export const dayStart = (ms, tz) => { const p = local(ms, tz); return fromLocal(p.y, p.m, p.d, 0, 0, tz); };
export function addDays(ms, n, tz) {
  const p = local(ms, tz), q = new Date(Date.UTC(p.y, p.m - 1, p.d + n));
  return fromLocal(q.getUTCFullYear(), q.getUTCMonth() + 1, q.getUTCDate(), p.h, p.mi, tz);
}
export const weekday = (ms, tz) => local(ms, tz).wd;
export const atClock = (dayMs, h, mi, tz) => { const p = local(dayMs, tz); return fromLocal(p.y, p.m, p.d, h, mi, tz); };

// ---------- prayer times (sun position, as in praytimes.org) ----------
const rad = d => d * Math.PI / 180, deg = r => r * 180 / Math.PI;
const dsin = d => Math.sin(rad(d)), dcos = d => Math.cos(rad(d)), dtan = d => Math.tan(rad(d));
const fixA = a => a - 360 * Math.floor(a / 360), fixH = a => a - 24 * Math.floor(a / 24);
function sun(jd) {
  const D = jd - 2451545.0, g = fixA(357.529 + 0.98560028 * D), q = fixA(280.459 + 0.98564736 * D);
  const L = fixA(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g)), e = 23.439 - 0.00000036 * D;
  const RA = deg(Math.atan2(dcos(e) * dsin(L), dcos(L))) / 15;
  return { decl: deg(Math.asin(dsin(e) * dsin(L))), eqt: q / 15 - fixH(RA) };
}
function julian(y, m, d) { if (m <= 2) { y -= 1; m += 12; } const A = Math.floor(y / 100), B = 2 - A + Math.floor(A / 4); return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + B - 1524.5; }
export function prayerTimes(y, m, d, lat, lng, tzHours, hanafi) {
  const jd = julian(y, m, d) - lng / (15 * 24);
  const mid = t => fixH(12 - sun(jd + t).eqt);
  const angleT = (angle, t, before) => {
    const decl = sun(jd + t).decl, v = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat));
    const tt = deg(Math.acos(Math.max(-1, Math.min(1, v)))) / 15;
    return mid(t) + (before ? -tt : tt);
  };
  const asrT = (f, t) => { const decl = sun(jd + t).decl; return angleT(-deg(Math.atan(1 / (f + dtan(Math.abs(lat - decl))))), t); };
  let T = { fajr: 5, sunrise: 6, dhuhr: 12, asr: 13, maghrib: 18, isha: 18 };
  for (let i = 0; i < 2; i++) {
    const p = k => T[k] / 24;
    T = { fajr: angleT(18.2, p('fajr'), true), sunrise: angleT(0.833, p('sunrise'), true), dhuhr: mid(p('dhuhr')), asr: asrT(hanafi ? 2 : 1, p('asr')), maghrib: angleT(0.833, p('maghrib')), isha: angleT(18.2, p('isha')) };
  }
  const out = {};
  for (const k in T) out[k] = T[k] + tzHours - lng / 15;
  out.dhuhr += 1 / 60;
  return out; // local hours, e.g. 17.68
}
export const PRAYERS = ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'];
/** A time spec on a given day: "19:30" or "prayer:maghrib+10". */
export function specTime(spec, dayMs, S) {
  const tz = S.tz, p = local(dayMs, tz);
  let m = /^(\d{1,2}):(\d{2})$/.exec(spec || '');
  if (m) return fromLocal(p.y, p.m, p.d, +m[1] % 24, +m[2], tz);
  m = /^(wake|sleep)([+-]\d+)?$/.exec(spec || '');
  if (m) return (m[1] === 'wake' ? wakeOn(dayMs, S) : sleepOn(dayMs, S)) + (+(m[2] || 0)) * MIN;
  m = /^prayer:(fajr|sunrise|dhuhr|asr|maghrib|isha)([+-]\d+)?$/.exec(spec || '');
  if (m) {
    const midnight = fromLocal(p.y, p.m, p.d, 0, 0, tz), tzH = offsetMin(midnight + 12 * HOUR, tz) / 60;
    const pt = prayerTimes(p.y, p.m, p.d, S.lat, S.lng, tzH, S.hanafi);
    return midnight + (Math.round(pt[m[1]] * 60) + (S.adj[m[1]] || 0) + (+(m[2] || 0))) * MIN;
  }
  return specTime(S.habitTime || '19:00', dayMs, S);
}
// ---------- your sleep ----------
// A night is named by the date you go to bed. nights[date] = {sleep: "03:00", wake: "12:00"}.
const night = (dayMs, S) => S.nights[dayKey(dayMs, S.tz)] || {};
/** When you go to sleep on the night that starts on this day (after midnight counts as the next day). */
export function sleepOn(dayMs, S) {
  const v = night(dayMs, S).sleep || S.usualSleep || '03:00', [h, mi] = v.split(':').map(Number);
  return atClock(h < 12 ? addDays(dayMs, 1, S.tz) : dayMs, h, mi, S.tz);
}
/** When you wake up on this day (after the night before it). */
export function wakeOn(dayMs, S) {
  const v = night(addDays(dayMs, -1, S.tz), S).wake || S.usualWake || '12:00', [h, mi] = v.split(':').map(Number);
  return atClock(dayMs, h, mi, S.tz);
}
/** The night you're in or heading into: before today's wake-up it's last night. */
export function nightKeyNow(now, S) {
  const today = dayStart(now, S.tz) + 12 * HOUR;
  return now < wakeOn(today, S) ? dayKey(addDays(today, -1, S.tz), S.tz) : dayKey(today, S.tz);
}
export const knowsNight = (now, S) => !!S.nights[nightKeyNow(now, S)];

export function specLabel(spec, S) {
  if (/^wake/.test(spec || '')) return 'when you wake up' + (spec.length > 4 ? ' ' + spec.slice(4) + ' min' : '');
  if (/^sleep/.test(spec || '')) return 'when you go to sleep' + (spec.length > 5 ? ' ' + spec.slice(5) + ' min' : '');
  const m = /^prayer:(\w+)([+-]\d+)?$/.exec(spec || '');
  if (!m) return spec;
  const n = m[1][0].toUpperCase() + m[1].slice(1), off = +(m[2] || 0);
  return off ? `${n} ${off > 0 ? '+' : '−'} ${Math.abs(off)} min` : n;
}

// ---------- the reminder schedule ----------
// A task rings at anchor, anchor+gap, anchor+2*gap ... until done.
// A habit rings on its days from its start time, at the same gap, until done or its window ends.
export const gapMs = it => Math.max(1, Math.round(it.every || 7)) * MIN;
export const stopAt = it => (it.dueAt || it.startAt + DAY) + DAY;
export function habitDay(it, dayMs, S) {
  const k = dayKey(dayMs, S.tz), wd = weekday(dayMs, S.tz), lg = (it.log || {})[k] || {};
  const on = (Array.isArray(it.days) ? it.days : ALLD).includes(wd) && k >= dayKey(it.createdAt || 0, S.tz)
    && !(it.paused && k >= dayKey(it.pausedAt || 0, S.tz));
  const start = specTime(it.time || S.habitTime, dayMs, S);
  let end = it.until ? specTime(it.until, dayMs, S) : dayStart(dayMs, S.tz) + DAY - MIN;
  if (end <= start) end = dayStart(dayMs, S.tz) + DAY - MIN;
  return { k, on, done: !!lg.done, doneAt: lg.done || 0, anchor: lg.anchor || start, base: lg.base || 0, start, end };
}
/** Asleep at time t? Each night runs from your sleep time to your next wake-up. */
function sleepWindow(t, S) {
  for (const back of [-1, 0]) {
    const d = addDays(dayStart(t, S.tz) + 12 * HOUR, back, S.tz), a = sleepOn(d, S), b = wakeOn(addDays(d, 1, S.tz), S);
    if (t >= a && t < b) return [a, b];
  }
  return null;
}
/** "Don't disturb" time, like while you're teaching: S.dnd = {kind, since, until}. */
export const dndWindow = (t, S) => S.dnd && S.dnd.since <= t && t < (S.dnd.until || 0) ? [S.dnd.since, S.dnd.until] : null;
export function inQuiet(t, S) { return !!dndWindow(t, S) || (!!S.quiet && !!sleepWindow(t, S)); }
function quietEnd(t, S) { const d = dndWindow(t, S); if (d) return d[1]; const w = sleepWindow(t, S); return w ? w[1] : t + MIN; }
const gridAfter = (a, after, g) => a > after ? a : a + Math.ceil((after - a + 1) / g) * g;
function skipQuiet(t, a, g, S) {
  for (let i = 0; i < 50 && inQuiet(t, S); i++) t = gridAfter(a, quietEnd(t, S) - 1, g);
  return t;
}
/** The next reminder strictly after `after` (ms), or 0 for none. */
export function nextReminder(it, after, S) {
  if (it.deleted) return 0;
  const g = gapMs(it);
  if (it.kind === 'habit') {
    if (it.paused) return 0;
    const base = dayStart(after, S.tz) + 12 * HOUR;
    for (let i = 0; i < 9; i++) {
      const h = habitDay(it, addDays(base, i, S.tz), S);
      if (!h.on || h.done) continue;
      const t = skipQuiet(gridAfter(h.anchor, after, g), h.anchor, g, S);
      if (t <= h.end) return t;
    }
    return 0;
  }
  if (it.status !== 'active') return 0;
  const a = it.anchor || it.startAt, t = skipQuiet(gridAfter(a, after, g), a, g, S);
  return t <= stopAt(it) ? t : 0;
}
/** How many reminders rang from `a` to `until` every `g` ms, leaving out the ones skipped while you slept. */
function countRings(a, until, g, S) {
  if (until < a) return 0;
  let n = Math.floor((until - a) / g) + 1;
  let d = S.quiet ? addDays(dayStart(a, S.tz) + 12 * HOUR, -1, S.tz) : Infinity;
  for (let i = 0; i < 400 && d <= until + DAY; i++, d = addDays(d, 1, S.tz)) {
    const ws = Math.max(sleepOn(d, S), a), we = Math.min(wakeOn(addDays(d, 1, S.tz), S), until + 1);
    if (we > ws) n -= Math.max(0, Math.ceil((we - a) / g) - Math.ceil((ws - a) / g));
  }
  if (S.dnd && S.dnd.until > a && S.dnd.since <= until) {  // reminders skipped while teaching don't count either
    const ws = Math.max(S.dnd.since, a), we = Math.min(S.dnd.until, until + 1);
    if (we > ws) n -= Math.max(0, Math.ceil((we - a) / g) - Math.ceil((ws - a) / g));
  }
  return Math.max(0, n);
}
export function nagCount(it, now, S) {
  const g = gapMs(it);
  if (it.kind === 'habit') { const h = habitDay(it, now, S); return now < h.anchor ? h.base : h.base + countRings(h.anchor, Math.min(now, h.end), g, S); }
  const a = it.anchor || it.startAt;
  return now < a ? (it.nagBase || 0) : (it.nagBase || 0) + countRings(a, now, g, S);
}
export function live(it, now, S) {
  if (!it || it.deleted) return false;
  if (it.kind === 'habit') { const h = habitDay(it, now, S); return h.on && !h.done && now >= h.start && now <= h.end; }
  return it.status === 'active' && now >= it.startAt && now <= stopAt(it);
}
export const late = (it, now) => it.kind !== 'habit' && !!it.dueAt && now > it.dueAt;
export function level(it, now, S) {
  const n = nagCount(it, now, S);
  let b = n <= 1 ? 0 : n <= 3 ? 1 : n <= 5 ? 2 : 3;
  if (late(it, now)) b = Math.max(b, 2);
  if (S.level === 'gentle') b = Math.min(2, Math.max(0, b - 1));
  if (S.level === 'unbearable') b = Math.min(3, b + 1);
  return b;
}
export function defaultEvery(S, dueAt, now) {
  const b = { gentle: 15, stubborn: 7, unbearable: 4 }[S.level] || 7;
  return dueAt && dueAt - now <= HOUR ? Math.min(b, 5) : b;
}
export function streak(it, now, S) {
  if (it.kind !== 'habit') return 0;
  let d = dayStart(now, S.tz) + 12 * HOUR, s = 0;
  if (!habitDay(it, d, S).done) d = addDays(d, -1, S.tz);
  for (let i = 0; i < 400; i++) {
    const h = habitDay(it, d, S);
    if (h.k < dayKey(it.createdAt || 0, S.tz)) break;
    if (h.on) { if (h.done) s++; else break; }
    d = addDays(d, -1, S.tz);
  }
  return s;
}

// ---------- answers (every device and the server use these) ----------
export function markDone(it, now, S) {
  if (it.kind === 'habit') { const k = dayKey(now, S.tz), lg = it.log || {}; it.log = { ...lg, [k]: { ...(lg[k] || {}), done: now } }; }
  else { it.status = 'done'; it.doneAt = now; }
  it.upd = now;
  return it;
}
export function notYet(it, now, S) {
  const g = gapMs(it), n = nagCount(it, now, S);
  if (it.kind === 'habit') { const k = dayKey(now, S.tz), lg = it.log || {}; it.log = { ...lg, [k]: { ...(lg[k] || {}), anchor: now + g, base: n } }; }
  else { it.anchor = now + g; it.nagBase = n; }
  it.upd = now;
  return it;
}
/** Start every task that was waiting for `doneId`. Returns the ones it changed. */
export function wakeWaiting(items, doneId, now) {
  const out = [];
  for (const w of items) if (!w.deleted && w.status === 'waiting' && w.after === doneId) { w.status = 'active'; w.startAt = now; w.anchor = now; w.nagBase = 0; w.upd = now; out.push(w); }
  return out;
}
/** Tasks past their stop time become missed. Returns the ones it changed. */
export function sweep(items, now) {
  const out = [];
  for (const t of items) if (!t.deleted && t.kind !== 'habit' && t.status === 'active' && now > stopAt(t)) { t.status = 'missed'; t.endAt = now; t.upd = now; out.push(t); }
  return out;
}

// ---------- what Nagu says ----------
const LINES = {
  0: ['Hey {N}! Time for: {t}. You\'ve got this.', 'Psst, {N}. {t}. Gentle reminder from your favourite alarm clock.', 'Knock knock. It\'s me. About “{t}”.'],
  1: ['Still waiting on “{t}”. I\'m patient. For now.', 'Reminder number {c}: {t}. I\'m not going anywhere.', 'Did you forget “{t}”? Because I didn\'t.', '{N}, I can see you. {t}, please.'],
  2: ['{N}. Seriously. {t}. Now.', 'I\'ve asked {c} times. {t}. Don\'t make me ring louder.', 'Phone down. Get up. {t}. Go!', 'This is your annoying alarm clock speaking: {t}!'],
  3: ['REMINDER NUMBER {c}! {t}! I will NOT stop!', 'I have no other hobbies. I will ring until “{t}” is done.', 'Every minute you wait, a tiny alarm clock cries. {t}!', '{N}!!! {t}!!! The whole house can hear me!'],
  late: ['“{t}” was due {late} ago. I\'m not angry. I\'m just very, very loud.', 'LATE by {late}! {t}! Do it right now!', 'The deadline is gone. Me? Still here. {t}!'],
  who: ['{who} asked you to do this: {t}. {who} is waiting!', 'What will you tell {who}? Do “{t}” now!'],
  habit: ['Daily mission: {t}. Don\'t break your {streak}-day streak!', 'Habit time! {t}. Future you says thanks.'],
};
export function dur(ms) { const m = Math.max(1, Math.round(Math.abs(ms) / MIN)); if (m < 60) return m + ' min'; const h = Math.floor(m / 60), r = m % 60; return h + ' h' + (r ? ' ' + r + ' min' : ''); }
export function line(it, now, S) {
  const n = nagCount(it, now, S), lv = level(it, now, S), st = streak(it, now, S), isLate = late(it, now);
  let pool = isLate ? LINES.late.slice() : LINES[lv].slice();
  if (it.who && lv >= 1) pool = pool.concat(LINES.who);
  if (it.kind === 'habit' && lv <= 1 && st) pool = pool.concat(LINES.habit);
  const v = { t: it.title, N: S.name || 'friend', c: n, who: it.who || '', late: it.dueAt ? dur(now - it.dueAt) : '', streak: st };
  return pool[(n + String(it.title).length) % pool.length].replace(/\{(\w+)\}/g, (_, k) => String(v[k] ?? ''));
}

/** The small line under a reminder: count, time left or late, streak, who asked. */
export function meta(it, now, S) {
  let s = 'Reminder #' + nagCount(it, now, S);
  if (late(it, now)) s += ' · ' + dur(now - it.dueAt) + ' late';
  else if (it.kind !== 'habit' && it.dueAt) s += ' · ' + dur(it.dueAt - now) + ' left';
  if (it.kind === 'habit') { const st = streak(it, now, S); s += ' · ' + (st ? st + '-day streak at stake' : 'daily habit'); }
  if (it.who) s += ' · ' + it.who + ' asked';
  return s;
}
/** Every reminder due in the next `hours`, per item, for devices that set their own alarms (the Android app).
 *  Each ring is [time, level, what Nagu says, meta line]. */
export function plan(items, now, S, hours = 36, max = 40) {
  const until = now + hours * HOUR, out = [];
  for (const it of items) {
    if (!it || it.deleted || (it.kind !== 'habit' && it.status !== 'active')) continue;
    const rings = [];
    let t = now;
    for (let k = 0; k < max; k++) { const r = nextReminder(it, t, S); if (!r || r > until) break; rings.push([r, level(it, r, S), line(it, r, S), meta(it, r, S)]); t = r; }
    const on = live(it, now, S);
    if (!rings.length && !on) continue;
    out.push({ id: it.id, title: it.title, kind: it.kind || 'task', who: it.who || '', every: Math.max(1, Math.round(it.every || 7)), startAt: it.startAt || 0, dueAt: it.dueAt || 0, live: on, level: level(it, now, S), line: line(it, now, S), meta: meta(it, now, S), rings });
  }
  return out;
}

// ---------- reading what you type (the Nagu phrase guide) ----------
const NUMW = '(\\d+(?:\\.\\d+)?|an?|half an?|one|two|three|four|five|six|ten|fifteen|twenty|thirty|forty|forty-five|fifty|sixty)';
const UNW = '(minutes?|mins?|m|hours?|hrs?|hr|h)';
const WN = { one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, ten: 10, fifteen: 15, twenty: 20, thirty: 30, forty: 40, 'forty-five': 45, fifty: 50, sixty: 60 };
const num = w => /^[\d.]+$/.test(w) ? +w : /half/.test(w) ? .5 : /^an?$/.test(w) ? 1 : (WN[w] || 1);
const unitMs = u => u[0] === 'h' ? HOUR : MIN;
const PRAYER_RX = '(fajr|fajar|subh|dhuhr|duhr|zuhr|zohar|zohr|asr|asar|maghrib|magrib|maghreb|isha|esha|isha\'a)';
const PRAYER_NAME = w => /^(fajr|fajar|subh)$/.test(w) ? 'fajr' : /^(dhuhr|duhr|zuhr|zohar|zohr)$/.test(w) ? 'dhuhr' : /^(asr|asar)$/.test(w) ? 'asr' : /^(maghrib|magrib|maghreb)$/.test(w) ? 'maghrib' : 'isha';
const DAY_RX = '(sun(?:day)?|mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs|rsday)?|fri(?:day)?|sat(?:urday)?)';
const DAY_NUM = w => ['sun', 'mon', 'tue', 'wed', 'thu', 'fri', 'sat'].indexOf(w.slice(0, 3));
const WHO = { mom: 'Mom', mum: 'Mom', mother: 'Mom', mama: 'Mom', ammi: 'Ammi', amma: 'Amma', ami: 'Ammi', dad: 'Dad', father: 'Dad', abbu: 'Abbu', abu: 'Abbu', papa: 'Papa', baba: 'Baba', sister: 'Your sister', brother: 'Your brother', bhai: 'Bhai', boss: 'Your boss', manager: 'Your manager', teacher: 'Your teacher' };
const WHORX = '(mom|mum|mother|mama|ammi|amma|ami|dad|father|abbu|abu|papa|baba|sister|brother|bhai|boss|manager|teacher)';
const CATRX = [['chore', /\b(clean|wash|dish(es)?|laundry|room|cook|iron(ing)?|sweep|mop|tidy|groceries|grocery|chores?|bed|trash|garbage|kitchen|clothes|fold|vacuum)\b/],
  ['email', /\b(e-?mail|mail|reply|message|send|call|whats ?app|text|inbox|respond)\b/],
  ['research', /\b(research|search|google|look up|find out|topic|explore|compare|investigate)\b/],
  ['study', /\b(stud(y|ies)|practi[cs]e|maths?|revise|revision|learn|homework|exam|read(ing)?|course|lesson|quran|chapter|test|notes|assignment|coding|code|programming)\b/],
  ['work', /\b(work|job|cv|resume|apply|client|project|post|listing|marketplace|meeting|invoice|report|shop|order|customer)\b/]];
const STOP = new Set(['it', 'that', 'this', 'them', 'me', 'you', 'i', 'a', 'an', 'the', 'my', 'so', 'then', 'and', 'done', 'finished', 'complete', 'completed']);
const esc = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
export const stem = w => w.toLowerCase().replace(/[^a-z0-9 ]/g, '').replace(/(ies)$/, 'y').replace(/s$/, '');

/** Next moment a clock time (h, mi) comes, from `now` (am/pm guessed when not given). */
export function nextClock(h, mi, now, amb, tz, dayOffset = 0) {
  let best = Infinity;
  for (let add = 0; add <= 2; add++) for (const hh of (amb && h < 12 ? [h, h + 12] : [h])) {
    const t = atClock(addDays(now, add + dayOffset, tz), hh, mi, tz);
    if (t > now - MIN && t < best) best = t;
  }
  return best;
}
/** Next moment a spec (clock or prayer) comes, from `now`. */
export function nextSpec(spec, now, S, dayOffset = 0) {
  for (let add = dayOffset ? 0 : -1; add <= 2; add++) { const t = specTime(spec, addDays(now, add + dayOffset, S.tz), S); if (t > now - MIN) return t; }
  return specTime(spec, addDays(now, 1, S.tz), S);
}

/**
 * Read a typed task. `items` are your current reminders, for "coding after math".
 * Returns {kind, title, cat, who, days, start, due, every, after, afterQuery, afterMatches, found, notes}
 * where start/due are {spec} or {at}, resolved later by resolveTask().
 */
export function parse(text, now, S, items = []) {
  const r = { kind: 'task', title: '', cat: 'other', who: '', days: null, start: null, due: null, every: null, afterQuery: '', afterMatches: [], found: false, tomorrow: false, dayOnce: null, needsNight: false };
  const words = (S.words && S.words.length ? S.words : DEFAULT_WORDS).slice().sort((a, b) => b[0].length - a[0].length);
  let s = ' ' + String(text).toLowerCase().replace(/[’']/g, '\'').replace(/\s+/g, ' ') + ' ';
  const used = [];
  const take = (m) => { used.push(m[0]); s = s.replace(m[0], ' '.repeat(m[0].length)); };
  const clockTok = (h, mi, ap) => {
    h = +h; mi = +(mi || 0);
    if (h > 23 || mi > 59 || (ap && (h > 12 || h < 1))) return null;
    if (ap === 'p' && h < 12) h += 12; if (ap === 'a' && h === 12) h = 0;
    return { clock: [h, mi, !ap] };
  };
  // one time expression: a clock, a prayer or one of your words
  const tokOf = str => {
    str = str.trim();
    let m = /^(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?$/.exec(str);
    if (m) return clockTok(m[1], m[2], m[3] ? m[3][0] : '');
    m = new RegExp('^' + PRAYER_RX + '(?: prayer| namaz| salah| azan)?$').exec(str);
    if (m) return { prayer: PRAYER_NAME(m[1]) };
    for (const [w, spec] of words) if (str === w || str === 'the ' + w || str === 'my ' + w) return { spec };
    return null;
  };
  const specOf = (tok, after) => tok.prayer ? 'prayer:' + tok.prayer + (after ? '+' + (S.prayerGap ?? 10) : '') : tok.spec ? tok.spec : pad(tok.clock[0]) + ':' + pad(tok.clock[1]);
  let m;

  // how often
  if ((m = s.match(new RegExp('\\bevery\\s+' + NUMW + '\\s*' + UNW + '\\b')))) { r.every = Math.max(1, Math.round(num(m[1]) * unitMs(m[2]) / MIN)); take(m); r.found = true; }
  // days
  if ((m = s.match(/\b(every ?day|daily|each day|everyday)\b/))) { r.days = ALLD.slice(); take(m); r.found = true; }
  if ((m = s.match(/\b(on |every |each )?week ?days\b/))) { r.days = [1, 2, 3, 4, 5]; take(m); r.found = true; }
  if ((m = s.match(/\b(on |every |each )?week ?ends?\b/))) { r.days = [6, 0]; take(m); r.found = true; }
  const dayList = new RegExp('\\b(every|each|on)?\\s*(' + DAY_RX + 's?(?:\\s*(?:,|and|&|/)\\s*' + DAY_RX + 's?)*)\\b');
  if (!r.days && (m = s.match(dayList))) {
    const names = m[2].split(/\s*(?:,|and|&|\/)\s*/).map(x => DAY_NUM(x.trim())).filter(x => x >= 0);
    const plural = /(sun|mon|tues|wednes|thurs|fri|satur)days\b/.test(m[2]);
    if (names.length) { if (m[1] === 'every' || m[1] === 'each' || plural || names.length > 1) r.days = [...new Set(names)].sort(); else r.dayOnce = names[0]; take(m); r.found = true; }
  }
  // a window or a range: "between 7pm and 9pm", "from 4 to 6pm", "between asr and maghrib"
  const PART = '(\\d{1,2}(?:[:.]\\d{2})?\\s*(?:am|pm|a\\.m\\.|p\\.m\\.)?|' + PRAYER_RX + '(?: prayer| namaz)?|' + words.map(w => esc(w[0])).join('|') + ')';
  if ((m = s.match(new RegExp('\\b(between|from)\\s+' + PART + '\\s+(?:and|to|till|until|-)\\s+' + PART + '(?![\\w])')))) {
    const parts = m[0].replace(/^\s*(between|from)\s+/, '').split(/\s+(?:and|to|till|until|-)\s+/);
    const a = tokOf(parts[0]), b = tokOf(parts[1] || '');
    if (a && b) {
      if (a.clock && b.clock && a.clock[2] && !b.clock[2]) { const bh = b.clock[0]; if (bh >= 12 && a.clock[0] + 12 <= bh) a.clock = [a.clock[0] + 12, a.clock[1], false]; }
      r.start = { tok: a, spec: specOf(a, true) }; r.due = { tok: b, spec: specOf(b, false) }; take(m); r.found = true;
    }
  }
  // "remind me in 20 minutes" = first reminder then
  if ((m = s.match(new RegExp('\\bremind(?:ing)?\\s+me\\s+(?:again\\s+)?(?:in|after)\\s+' + NUMW + '\\s*' + UNW + '\\b')))) { r.start = { at: now + num(m[1]) * unitMs(m[2]) }; take(m); r.found = true; }
  // "within 30 minutes" = deadline
  if ((m = s.match(new RegExp('\\b(within|in|under|inside|next)\\s+(?:the\\s+)?(?:next\\s+)?' + NUMW + '\\s*' + UNW + '\\b')))) { r.due = { at: now + num(m[2]) * unitMs(m[3]) }; take(m); r.found = true; }
  // "after 2 hours" = first reminder then
  if ((m = s.match(new RegExp('\\bafter\\s+' + NUMW + '\\s*' + UNW + '\\b')))) { r.start = { at: now + num(m[1]) * unitMs(m[2]) }; take(m); r.found = true; }
  // prayers
  const prx = new RegExp('\\b(after|before|by|at|until|till|from|around)?\\s*' + PRAYER_RX + '(?: prayer| namaz| salah| azan)?\\b', 'g');
  while ((m = prx.exec(s))) {
    const name = PRAYER_NAME(m[2]), w = m[1] || 'at';
    if (/^(before|by|until|till)$/.test(w)) r.due = { tok: { prayer: name }, spec: 'prayer:' + name };
    else r.start = { tok: { prayer: name }, spec: 'prayer:' + name + (w === 'after' ? '+' + (S.prayerGap ?? 10) : '') };
    take(m); prx.lastIndex = 0; r.found = true;
  }
  // your words: after lunch, tonight, before bed, this morning ...
  const BARE = new Set(['tonight', 'morning', 'afternoon', 'evening', 'noon', 'midday', 'midnight']);
  for (const [w, spec] of words) {
    const wr = new RegExp('\\b(after|before|by|at|until|till|from|around|this|in the)' + (BARE.has(w) ? '?' : '') + '\\s*(?:my\\s+|the\\s+)?' + esc(w) + '\\b');
    if ((m = s.match(wr))) {
      if (/^(before|by|until|till)$/.test(m[1] || '')) r.due = { tok: { spec }, spec };
      else r.start = { tok: { spec }, spec };
      take(m); r.found = true;
    }
  }
  // clock times
  const crx = /\b(after|at|from|by|before|until|till|around)\s+(\d{1,2})(?:[:.](\d{2}))?(?!\s*(?:min|hour|hr|h\b|m\b|day|week))\s*(am|pm|a\.m\.|p\.m\.)?(?![\d\w])/;
  while ((m = s.match(crx))) {
    const tok = clockTok(m[2], m[3], m[4] ? m[4][0] : '');
    if (tok) { if (/^(by|before|until|till)$/.test(m[1])) r.due = { tok, spec: specOf(tok) }; else r.start = { tok, spec: specOf(tok) }; r.found = true; }
    take(m);
  }
  if ((m = s.match(/\btomorrow\b/))) { r.tomorrow = true; take(m); r.found = true; }
  r.needsNight = r.tomorrow || [r.start, r.due].some(x => x && /^(wake|sleep)/.test(x.spec || ''));
  if (!r.due && (m = s.match(/\b(today|by end of (the )?day)\b/))) { r.due = { tok: { clock: [23, 0, false] }, spec: '23:00' }; take(m); r.found = true; }
  // one task after another: "coding after math (is done)"
  if ((m = s.match(/\b(after|once|when)\s+(?:i\s+(?:finish|complete|am done with|do)\s+)?(?:my\s+|the\s+)?([a-z][a-z0-9 ]{1,40}?)(?:\s+(?:task|habit|reminder))?(?:\s+(?:is|are|gets?)?\s*(?:done|finished|complete|completed|over))?\s*(?=$|[,.!?]|\s{2,}|\s+(?:every|at|by|before|within|in|on|and|then|please|remind)\b)/))) {
    const q = m[2].trim().split(' ').filter(w => !STOP.has(w)).join(' ');
    if (q && !/^\d/.test(q)) {
      r.afterQuery = q; take(m); r.found = true;
      const qs = q.split(' ').map(stem).filter(Boolean);
      r.afterMatches = items.filter(it => !it.deleted && (it.kind === 'habit' || it.status === 'active' || it.status === 'waiting')
        && qs.every(w => stem(it.title).split(' ').some(t => t.startsWith(w) || w.startsWith(t) && t.length >= 3))).map(it => it.id);
    }
  }
  if (r.days) r.kind = 'habit';
  if ((m = s.match(new RegExp('\\b' + WHORX + '\\s+(told|asked|wants|said|needs|wanted)\\b')))) r.who = WHO[m[1]] || '';
  for (const [k, rx] of CATRX) if (rx.test(' ' + String(text).toLowerCase() + ' ')) { r.cat = k; break; }

  // the title: your words without the time parts and filler
  let t = ' ' + String(text).replace(/\s+/g, ' ') + ' ';
  for (const u of used) { const i = t.toLowerCase().replace(/[’']/g, '\'').indexOf(u.trim()); if (i >= 0) t = t.slice(0, i) + ' ' + t.slice(i + u.trim().length); }
  [/\b(so\s+)?(you\s+)?(will\s+|can\s+|should\s+)?(please\s+)?(and\s+)?(keep\s+)?(reminding|remind)\s+me(\s+(again|about it|about|of|every time|to))?\b/gi,
   /\buntil (i('m| am)? (done|finish(ed)?|complete(d)?)( it)?|it'?s done)\b/gi,
   new RegExp('\\b(my\\s+)?' + WHORX + '\\s+(told|asked|wants|said|needs)(\\s+me)?(\\s+to)?\\b', 'gi'),
   /^\s*(please\s+)?(i\s+)?(have to|need to|must|should|want to|gotta|got to)\b/gi,
   /^\s*(don'?t let me forget( to)?|make sure i|remember to)\b/gi, /\b(and\s+)?i have to do it\b/gi, /\bplease\b/gi, /\bstart(ing)?\b\s*$/gi].forEach(x => { t = t.replace(x, ' '); });
  t = t.replace(/\s+([,.!?])/g, '$1').replace(/\s{2,}/g, ' ').replace(/^[\s,.;:!-]+|[\s,.;:!-]+$/g, '').replace(/^(to|that|and|about|of)\s+/i, '').replace(/\s+(and|to|so|then|on|at|is|for)$/i, '').trim();
  if (t.length < 2) t = String(text).trim() || 'Task';
  r.title = (t.charAt(0).toUpperCase() + t.slice(1)).slice(0, 80);
  return r;
}

/** Turn a parse result into times. For a habit: {time, until} specs. For a task: {startAt, dueAt}. */
export function resolveTask(r, now, S) {
  const nk = nightKeyNow(now, S), nightDay = fromLocal(+nk.slice(0, 4), +nk.slice(5, 7), +nk.slice(8, 10), 12, 0, S.tz);
  const tomorrowStart = dayStart(addDays(nightDay, 1, S.tz), S.tz);
  const at = (x, base) => {
    if (!x) return 0;
    if (x.at) return x.at;
    if (r.tomorrow) {
      if (x.tok && x.tok.clock) { const [h, mi, amb] = x.tok.clock; return nextClock(h, mi, Math.max(tomorrowStart, wakeOn(tomorrowStart + 12 * HOUR, S)), amb, S.tz); }
      return specTime(x.spec, tomorrowStart + 12 * HOUR, S);
    }
    if (x.tok && x.tok.clock) { const [h, mi, amb] = x.tok.clock; return nextClock(h, mi, base, amb, S.tz); }
    return nextSpec(x.spec, base, S);
  };
  if (r.kind === 'habit') return { time: r.start ? (r.start.spec || S.habitTime) : S.habitTime, until: r.due && r.due.spec ? r.due.spec : '' };
  let base = now;
  if (r.dayOnce != null) { let d = now; for (let i = 0; i < 8; i++) { const x = addDays(now, i, S.tz); if (weekday(x, S.tz) === r.dayOnce && (i > 0 || !r.start)) { d = x; break; } } base = i0(d, now, S); }
  let startAt = r.start ? at(r.start, base) : (r.dayOnce != null ? wakeOn(base + 12 * HOUR, S) + 30 * MIN : (r.tomorrow ? wakeOn(tomorrowStart + 12 * HOUR, S) + 30 * MIN : now));
  let dueAt = r.due ? at(r.due, Math.max(base, startAt)) : 0;
  if (dueAt && dueAt <= startAt) dueAt += DAY;
  return { startAt, dueAt };
}
const i0 = (d, now, S) => d === now ? now : dayStart(d, S.tz);
