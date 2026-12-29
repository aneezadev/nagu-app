// Nagu web app: your reminders on any phone or laptop, synced with your account.
import * as L from './logic.js';
import { face } from './face.js';

const $ = s => document.querySelector(s), $$ = s => [...document.querySelectorAll(s)];
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const setHTML = (el, h) => { if (el && el._h !== h) { el.innerHTML = h; el._h = h; } };
const setTxt = (el, t) => { if (el && el.textContent !== String(t)) el.textContent = t; };
const MOOD = ['calm', 'nudge', 'angry', 'furious'], TITLE = document.title, MIN = L.MIN, DAY = L.DAY;
const CATS = ['chore', 'study', 'email', 'research', 'work', 'other'];
const CATN = { chore: 'Chore', study: 'Study', email: 'Message', research: 'Research', work: 'Work', other: 'Other' };
const newId = () => 'w' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7);

// ---------- state, kept on this device and synced with your account ----------
const st = { token: '', user: null, items: new Map(), rawS: {}, S: L.settingsOf({}), last: 0, outbox: new Set(), sDirty: false, online: true };
try {
  const o = JSON.parse(localStorage.getItem('nagu.web') || '{}');
  Object.assign(st, { token: o.token || '', user: o.user || null, rawS: o.rawS || {}, last: o.last || 0, outbox: new Set(o.outbox || []), sDirty: !!o.sDirty });
  for (const it of o.items || []) st.items.set(it.id, it);
  st.S = L.settingsOf(st.rawS);
} catch (e) { /* fresh start */ }
const persist = () => { try { localStorage.setItem('nagu.web', JSON.stringify({ token: st.token, user: st.user, rawS: st.rawS, last: st.last, outbox: [...st.outbox], sDirty: st.sDirty, items: [...st.items.values()] })); } catch (e) { } };
const S = () => st.S;
// Inside the Nagu Android app, the phone sets real alarms from the server's plan; the page tells it when things change.
const NATIVE = window.NaguNative || null;
const nativeCall = (fn, ...a) => { try { return NATIVE && NATIVE[fn] ? NATIVE[fn](...a) : undefined; } catch (e) { return undefined; } };
const all = kind => [...st.items.values()].filter(i => !i.deleted && (!kind || i.kind === kind));
const tz = () => S().tz;
const fmtT = ms => new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit', timeZone: tz() });
const dayWord = ms => { const k = L.dayKey(ms, tz()), n = Date.now(); return k === L.dayKey(n, tz()) ? 'today' : k === L.dayKey(n + DAY, tz()) ? 'tomorrow' : new Date(ms).toLocaleDateString([], { weekday: 'long', timeZone: tz() }); };
const specText = spec => /^\d{1,2}:\d{2}$/.test(spec || '') ? fmtT(L.specTime(spec, Date.now(), S())) : L.specLabel(spec, S());

function idbSet(k, v) {
  try {
    const r = indexedDB.open('nagu', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('kv');
    r.onsuccess = () => r.result.transaction('kv', 'readwrite').objectStore('kv').put(v, k);
  } catch (e) { }
}

// ---------- talking to the server ----------
async function api(path, opts = {}) {
  const r = await fetch('/api' + path, { method: opts.method || 'GET', headers: { 'content-type': 'application/json', ...(st.token ? { authorization: 'Bearer ' + st.token } : {}) }, body: opts.body ? JSON.stringify(opts.body) : undefined });
  const d = await r.json().catch(() => ({}));
  if (r.status === 401 && !/^\/(login|register)/.test(path)) { logoutLocal(); throw new Error('Please log in again.'); }
  if (!r.ok) throw new Error(d.error || 'Something went wrong (' + r.status + ').');
  return d;
}
let syncing = false, again = false;
async function sync() {
  if (!st.token) return;
  if (syncing) { again = true; return; }
  syncing = true;
  try {
    let changed = false;
    if (st.outbox.size) { const items = [...st.outbox].map(id => st.items.get(id)).filter(Boolean); const sent = new Set(st.outbox); await api('/items', { method: 'POST', body: { items } }); for (const id of sent) st.outbox.delete(id); changed = true; }
    if (st.sDirty) { await api('/settings', { method: 'PUT', body: st.rawS }); st.sDirty = false; changed = true; }
    const d = await api('/sync?since=' + (st.last || 0));
    if (d.items.length || (d.settings && (d.settings.upd || 0) > (st.rawS.upd || 0))) changed = true;
    if (changed) nativeCall('changed');
    for (const it of d.items) { const cur = st.items.get(it.id); if (!cur || (it.upd || 0) >= (cur.upd || 0) || !st.outbox.has(it.id)) st.items.set(it.id, it); }
    if (d.settings && (d.settings.upd || 0) > (st.rawS.upd || 0)) { st.rawS = d.settings; st.S = L.settingsOf(st.rawS); }
    st.last = d.now; st.online = true;
  } catch (e) { st.online = false; }
  syncing = false; persist(); render();
  if (again) { again = false; sync(); }
}
function save(it) { it.upd = Date.now(); st.items.set(it.id, it); st.outbox.add(it.id); persist(); render(); sync(); }
function saveS(patch) { st.rawS = { ...st.rawS, ...patch, upd: Date.now() }; st.S = L.settingsOf(st.rawS); st.sDirty = true; persist(); render(); sync(); }

// ---------- sound, voice, buzz ----------
let AC = null;
function unlock() { try { AC = AC || new (window.AudioContext || window.webkitAudioContext)(); if (AC.state === 'suspended') AC.resume().then(soundPill, () => { }); } catch (e) { } soundPill(); }
const soundPill = () => { $('#soundPill').hidden = !(S().sound && (!AC || AC.state !== 'running')); };
function tone(f, t, len, vol, type) { const o = AC.createOscillator(), g = AC.createGain(); o.type = type; o.frequency.value = f; g.gain.setValueAtTime(.0001, t); g.gain.exponentialRampToValueAtTime(vol, t + .02); g.gain.exponentialRampToValueAtTime(.0001, t + len); o.connect(g).connect(AC.destination); o.start(t); o.stop(t + len + .02); }
function ring(lv = 0) { if (!S().sound || !AC || AC.state !== 'running') return; const n = [3, 5, 8, 12][lv] || 3, t0 = AC.currentTime + .02, vol = [.12, .16, .2, .24][lv] || .15; for (let i = 0; i < n; i++) tone(i % 2 ? 660 : (lv > 2 ? 1100 : 880), t0 + i * .17, .14, vol, lv > 1 ? 'square' : 'triangle'); }
function chime() { if (!S().sound || !AC || AC.state !== 'running') return; [523, 659, 784, 1047].forEach((f, i) => tone(f, AC.currentTime + .03 + i * .11, .3, .18, 'triangle')); }
function speak(text) { if (!S().voice || !text) return; try { speechSynthesis.cancel(); const u = new SpeechSynthesisUtterance(String(text)); u.rate = 1.05; speechSynthesis.speak(u); } catch (e) { } }

// ---------- the nag ----------
const N = { id: null, flash: null, lastCheck: Date.now() };
function urg(a, b, now) { const la = L.late(a, now) ? 0 : 1, lb = L.late(b, now) ? 0 : 1; if (la !== lb) return la - lb; const da = a.dueAt || Infinity, db = b.dueAt || Infinity; if (da !== db) return da < db ? -1 : 1; return 0; }
function tick() {
  const now = Date.now(), s = S();
  if (st.token) {
    const missed = L.sweep(all('task'), now); for (const t of missed) save({ ...t });
    const dueNow = it => { const t = L.nextReminder(it, N.lastCheck, s); return t && t <= now; };
    if (N.id) { const d = st.items.get(N.id); if (!d || !L.live(d, now, s)) closeNag(); else if (dueNow(d) && !NATIVE) alarm(d); }
    else if (!NATIVE) { const due = all().filter(it => L.live(it, now, s) && dueNow(it)).sort((a, b) => urg(a, b, now))[0]; if (due) alarm(due); }
  }
  N.lastCheck = now;
  render();
}
function alarm(d) {
  const now = Date.now(), s = S(), lv = L.level(d, now, s), line = L.line(d, now, s);
  showNag(d, now, line, lv); ring(lv); speak(line);
  try { navigator.vibrate && navigator.vibrate(lv > 1 ? [400, 150, 400, 150, 400] : [300, 120, 300]); } catch (e) { }
  if (N.flash) clearInterval(N.flash); let on = false;
  N.flash = setInterval(() => { on = !on; document.title = on ? '⏰ ' + String(d.title).toUpperCase() : TITLE; }, 900);
}
function showNag(d, now, line, lv) {
  N.id = d.id; const el = $('#nag'); el.className = 'overlay l' + lv; el.hidden = false;
  $('#nFace').innerHTML = face(MOOD[lv]); $('#nLine').textContent = line; $('#nTitle').textContent = d.title;
  const n = L.nagCount(d, now, S()), bits = ['Reminder #' + Math.max(1, n)];
  if (L.late(d, now)) bits.push(L.dur(now - d.dueAt) + ' late'); else if (d.dueAt) bits.push(L.dur(d.dueAt - now) + ' left');
  if (d.kind === 'habit') { const k = L.streak(d, now, S()); bits.push(k ? k + '-day streak at stake' : 'habit'); }
  if (d.who) bits.push(d.who + ' asked');
  $('#nMeta').textContent = bits.join(' · ');
  setTxt($('#nOnIt'), `Not yet. Remind me in ${d.every || 7} min`);
  $('#nBtns').hidden = false; $('#nConfirm').hidden = true; $('#nNope').hidden = true;
}
function closeNag() { N.id = null; $('#nag').hidden = true; if (N.flash) { clearInterval(N.flash); N.flash = null; } document.title = TITLE; }
function complete(id) {
  const cur = st.items.get(id); if (!cur) return;
  const now = Date.now(), it = L.markDone({ ...cur }, now, S());
  if (N.id === id) closeNag();
  save(it);
  for (const w of L.wakeWaiting(all('task').map(x => ({ ...x })), id, now)) save(w);
  party(it);
  toast(`“${cur.title}” done.`, 'proud', { label: 'Undo', fn: () => save({ ...cur }) });
}
function later(id) { const cur = st.items.get(id); if (!cur) return; save(L.notYet({ ...cur }, Date.now(), S())); closeNag(); toast(`OK. Exactly ${cur.every || 7} min from now, I'm back.`, 'nudge'); }
const PARTY = ['Look at you! Done!', 'Wow. I didn\'t even have to scream.', 'Finally! My bells can rest.', 'Champion behaviour. Seriously.'];
function party(d) {
  let line = PARTY[Math.floor(Math.random() * PARTY.length)]; if (d.who) line = `${d.who} will be happy. ${line}`;
  chime(); speak(line);
  const el = $('#party'); el.hidden = false; $('#pFace').innerHTML = face('proud'); $('#pLine').textContent = line; $('#pPts').textContent = 'Done';
  const cols = ['#F6C95E', '#F7B5C2', '#A8DDBF', '#B9D4F5', '#D5C6F2', '#FF9F8A'];
  $('#confetti').innerHTML = Array.from({ length: 40 }, (_, i) => `<i style="left:${(Math.random() * 100).toFixed(1)}%;background:${cols[i % 6]};animation-delay:${(Math.random() * .6).toFixed(2)}s;animation-duration:${(1.6 + Math.random() * 1.4).toFixed(2)}s"></i>`).join('');
  clearTimeout(party.t); party.t = setTimeout(() => { el.hidden = true; }, 2600);
}
function toast(msg, mood = 'calm', act) {
  const t = $('#toast'); $('#tFace').innerHTML = face(mood, 'still'); $('#tMsg').textContent = msg;
  const b = $('#tAct'); b.hidden = !act; if (act) { b.textContent = act.label; b.onclick = () => { act.fn(); t.hidden = true; }; }
  t.hidden = false; clearTimeout(toast.t); toast.t = setTimeout(() => { t.hidden = true; }, act ? 6500 : 4500);
}
function ask(msg, yes = 'Yes') { return new Promise(res => { const a = $('#ask'); $('#askMsg').textContent = msg; $('#askYes').textContent = yes; a.hidden = false; const done = v => { a.hidden = true; res(v); }; $('#askYes').onclick = () => done(true); $('#askNo').onclick = () => done(false); }); }

// ---------- add and edit ----------
const E = { id: null }; let P = null, Z = {}, touched = {}, afterId = null, viaVoice = false;
const kind = () => ($$('input[name=kind]').find(r => r.checked) || {}).value || 'today';
const daysSel = () => { const a = $$('#days input:checked').map(i => +i.value); return a.length ? a.sort() : L.ALLD.slice(); };
const evVal = () => Math.min(240, Math.max(1, Math.round(+$('#every').value || 7)));
function setKind(k) { $$('input[name=kind]').forEach(r => { r.checked = r.value === k; }); $('#sheet').dataset.kind = k; setTxt($('#startLab'), k === 'daily' ? 'Start nagging at' : 'At'); setTxt($('#dueLab'), k === 'daily' ? 'Stop nagging at (optional)' : 'Deadline (optional)'); startVis(); }
function startVis() { $('#startWrap').hidden = kind() === 'today' && $('#startSel').value !== 'at'; }
const timeVal = spec => /^\d{1,2}:\d{2}$/.test(spec || '') ? spec.padStart(5, '0') : '';
function openSheet(o = {}) {
  E.id = o.editId || null; touched = {}; viaVoice = false; afterId = null; P = null; Z = {};
  $('#sheet').hidden = false; $('#toast').hidden = true; $('#editActs').hidden = !E.id; $('#afterBox').hidden = true; $('#nightBox').hidden = true;
  setTxt($('#sheetTitle'), E.id ? 'Edit' : 'Tell Nagu what to do'); setTxt($('#shSubmit'), E.id ? 'Save changes' : 'Add it. Nag me!');
  $$('input[name=kind]').forEach(r => { r.disabled = !!E.id; });
  const now = Date.now();
  if (E.id) {
    const d = st.items.get(E.id); if (!d) { closeSheet(); return; }
    $('#q').value = d.title; setKind(d.kind === 'habit' ? 'daily' : 'today');
    $('#every').value = d.every || 7; $('#cat').value = CATS.includes(d.cat) ? d.cat : 'other';
    if (d.kind === 'habit') { Z = { time: d.time, until: d.until || '' }; $('#startTime').value = timeVal(d.time); $('#dueTime').value = timeVal(d.until); $$('#days input').forEach(i => { i.checked = (d.days || L.ALLD).includes(+i.value); }); }
    else { if (d.startAt > now) { $('#startSel').value = 'at'; $('#startTime').value = L.pad(L.local(d.startAt, tz()).h) + ':' + L.pad(L.local(d.startAt, tz()).mi); } else { $('#startSel').value = 'now'; $('#startTime').value = ''; } $('#dueTime').value = d.dueAt ? L.pad(L.local(d.dueAt, tz()).h) + ':' + L.pad(L.local(d.dueAt, tz()).mi) : ''; }
    $('#eGive').hidden = d.kind !== 'task'; $('#ePause').hidden = d.kind !== 'habit'; setTxt($('#ePause'), d.paused ? 'Resume habit' : 'Pause habit');
    startVis(); preview();
  } else {
    $('#q').value = o.text || ''; setKind(o.kind || 'today'); $('#every').value = L.defaultEvery(S(), 0, now); $('#cat').value = 'other';
    $$('#days input').forEach(i => { i.checked = true; }); $('#startSel').value = 'now'; $('#startTime').value = ''; $('#dueTime').value = '';
    if (o.kind) touched.kind = true; onQ();
  }
  setTimeout(() => { try { $('#q').focus(); } catch (e) { } }, 60);
}
function closeSheet() { $('#sheet').hidden = true; if (rec) try { rec.stop(); } catch (e) { } }
function onQ() {
  if (E.id) { preview(); return; }
  const text = $('#q').value, now = Date.now(), s = S();
  P = L.parse(text, now, s, all());
  if (!touched.kind && text.trim()) setKind(P.kind === 'habit' ? 'daily' : 'today');
  if (P.days && !touched.days) $$('#days input').forEach(i => { i.checked = P.days.includes(+i.value); });
  Z = L.resolveTask({ ...P, kind: kind() === 'daily' ? 'habit' : 'task', days: P.days || (kind() === 'daily' ? L.ALLD : null) }, now, s);
  if (!touched.start) {
    if (kind() === 'daily') $('#startTime').value = timeVal(Z.time);
    else if (Z.startAt > now + MIN) { $('#startSel').value = 'at'; $('#startTime').value = L.pad(L.local(Z.startAt, s.tz).h) + ':' + L.pad(L.local(Z.startAt, s.tz).mi); }
    else { $('#startSel').value = 'now'; $('#startTime').value = ''; }
  }
  if (!touched.due) $('#dueTime').value = kind() === 'daily' ? timeVal(Z.until) : (Z.dueAt ? L.pad(L.local(Z.dueAt, s.tz).h) + ':' + L.pad(L.local(Z.dueAt, s.tz).mi) : '');
  if (!touched.every) $('#every').value = P.every || L.defaultEvery(s, Z.dueAt, now);
  if (!touched.cat) $('#cat').value = P.cat;
  // your sleep
  const needN = P.needsNight && s.askSleep && !L.knowsNight(now, s);
  $('#nightBox').hidden = !needN;
  if (needN && !$('#nSleep').value) { $('#nSleep').value = s.usualSleep; $('#nWake').value = s.usualWake; }
  // one task after another
  const ab = $('#afterBox');
  if (P.afterQuery && kind() === 'today') {
    const ms = P.afterMatches.map(id => st.items.get(id)).filter(Boolean);
    if (ms.length === 1) { afterId = ms[0].id; ab.innerHTML = `<b>Waits for: ${esc(ms[0].title)}</b><span>Reminders start the moment you tick it off, on every device.</span>`; }
    else if (ms.length > 1) { if (!ms.some(m => m.id === afterId)) afterId = null; ab.innerHTML = `<b>Which “${esc(P.afterQuery)}” do you mean?</b>` + ms.map(m => `<label class="tog" style="justify-content:flex-start;gap:8px"><input type="radio" name="afterPick" value="${esc(m.id)}" ${m.id === afterId ? 'checked' : ''}>${esc(m.title)}</label>`).join(''); }
    else { afterId = null; ab.innerHTML = `<b>There's no “${esc(P.afterQuery)}” reminder.</b><span>Set when this should start and its deadline below.</span>`; if (!touched.start) { $('#startSel').value = 'at'; } }
    ab.hidden = false;
  } else { afterId = null; ab.hidden = true; }
  startVis(); preview();
}
function startFrom(now) {
  const d = E.id && st.items.get(E.id);
  if (d && !touched.start) return d.startAt;
  if (!d && !touched.start && Z.startAt > now) return Z.startAt;
  if ($('#startSel').value === 'at' && $('#startTime').value) { const [h, m] = $('#startTime').value.split(':').map(Number); return L.nextClock(h, m, now, false, tz()); }
  return d && d.startAt <= now ? d.startAt : now;
}
function dueFrom(st0, now) {
  const d = E.id && st.items.get(E.id); let du;
  if (d && !touched.due) du = d.dueAt || 0;
  else if (!d && !touched.due) du = Z.dueAt || 0;
  else { const v = $('#dueTime').value; if (!v) return 0; const [h, m] = v.split(':').map(Number); du = L.nextClock(h, m, Math.max(now, st0), false, tz()); }
  if (du && du <= st0) du += DAY; return du;
}
const habitStart = () => touched.start || !Z.time ? ($('#startTime').value || S().habitTime) : Z.time;
const habitUntil = () => touched.due || Z.until === undefined ? ($('#dueTime').value || '') : Z.until;
function preview() {
  const ev = evVal(), now = Date.now(); let s;
  if (kind() === 'daily') {
    const ds = daysSel(), u = habitUntil();
    s = `${ds.length === 7 ? 'Every day' : ds.map(x => L.DAYN[x]).join(', ')}, from ${specText(habitStart())}${u ? ' until ' + specText(u) : ''}, nagging every ${ev} min until you tick it off.`;
  } else if (afterId) {
    s = `Waits for “${st.items.get(afterId)?.title}”, then nags every ${ev} min.`;
  } else {
    const st0 = startFrom(now), du = dueFrom(st0, now);
    s = (st0 > now + MIN ? `Starts ${dayWord(st0)} at ${fmtT(st0)}` : `First reminder in ${ev} min`) + `, then every ${ev} min` + (du ? `. Deadline ${dayWord(du)} at ${fmtT(du)}.` : '. No deadline.');
  }
  if (!E.id && P && P.who) s += ` ${P.who} asked, noted.`;
  setTxt($('#preview'), s);
}
function submit(e) {
  e.preventDefault();
  const text = $('#q').value.trim(); if (!text) { $('#q').focus(); return; }
  const now = Date.now(), every = evVal(), cat = $('#cat').value;
  if (E.id) {
    const d = { ...st.items.get(E.id) }; if (!d.id) { closeSheet(); return; }
    Object.assign(d, { title: text.slice(0, 80), cat, every });
    if (d.kind === 'habit') Object.assign(d, { time: habitStart(), until: habitUntil(), days: daysSel() });
    else { const st0 = startFrom(now); d.startAt = st0; d.dueAt = dueFrom(st0, now); if (touched.start) { d.anchor = st0 > now + 30000 ? st0 : now + every * MIN; d.nagBase = 0; } }
    save(d); closeSheet(); toast('Updated. I am still watching.', 'calm'); return;
  }
  P = L.parse(text, now, S(), all());
  if (P.afterQuery && kind() === 'today' && !afterId && P.afterMatches.length > 1) { toast('Pick which task this waits for.', 'nudge'); return; }
  if (P.afterQuery && kind() === 'today' && !P.afterMatches.length && !touched.start && !touched.due) { toast(`There's no “${P.afterQuery}” reminder. Set a start time or deadline first.`, 'nudge'); $('#startTime').focus(); return; }
  const base = { id: newId(), title: P.title || text.slice(0, 80), cat, who: P.who, every, createdAt: now };
  let it;
  if (kind() === 'daily') it = { ...base, kind: 'habit', time: habitStart(), until: habitUntil(), days: daysSel(), log: {} };
  else if (afterId) it = { ...base, kind: 'task', status: 'waiting', after: afterId, startAt: now, dueAt: dueFrom(now, now), nagBase: 0 };
  else { const st0 = startFrom(now); it = { ...base, kind: 'task', status: 'active', startAt: st0, dueAt: dueFrom(st0, now), anchor: st0 > now + 30000 ? st0 : now + every * MIN, nagBase: 0 }; }
  save(it); closeSheet();
  toast(it.kind === 'habit' ? `Got it! ${(it.days.length === 7 ? 'Every day' : it.days.map(x => L.DAYN[x]).join(', '))} from ${specText(it.time)} I'll nag you about “${it.title}”.`
    : it.status === 'waiting' ? `Got it! “${it.title}” starts when “${st.items.get(afterId)?.title}” is done.`
    : `Got it! “${it.title}”. First reminder ${it.anchor > now + 30000 && it.anchor === it.startAt ? 'at ' + fmtT(it.anchor) : 'in ' + every + ' min'}${it.dueAt ? ', deadline ' + fmtT(it.dueAt) : ''}.`, 'calm');
}

// ---------- drawing ----------
let view = 'now'; const R = { ws: null };
const tag = d => `<span class="cat c-${CATS.includes(d.cat) ? d.cat : 'other'}">${esc(CATN[d.cat] || 'Other')}</span>${d.who ? `<span class="cat who">${esc(d.who)} asked</span>` : ''}`;
function card(d, now) {
  const s = S(), lv = L.level(d, now, s), n = L.nagCount(d, now, s), lt = L.late(d, now), nx = L.nextReminder(d, now, s), meta = [];
  if (d.kind === 'task') { if (lt) meta.push(`<b class="red">${L.dur(now - d.dueAt)} late</b>`); else if (d.dueAt) meta.push(`<b>${L.dur(d.dueAt - now)} left</b>`); } else meta.push('<b>Habit</b>');
  meta.push(n > 0 ? `reminded ${n}×` : 'not reminded yet'); meta.push(nx ? `next in ${L.dur(nx - now)}` : 'last reminder');
  let bar = ''; if (d.kind === 'task' && d.dueAt) { const p = Math.min(100, Math.max(0, (now - d.startAt) / Math.max(1, d.dueAt - d.startAt) * 100)); bar = `<div class="tbar${lt ? ' late' : ''}"><i style="width:${lt ? 100 : p.toFixed(0)}%"></i></div>`; }
  return `<article class="item lv${lv}"><div class="iface">${face(MOOD[lv])}</div><div><div class="tags">${tag(d)}</div><h3>${esc(d.title)}</h3><p class="meta">${meta.join(' · ')}</p>${bar}</div><div class="iacts"><button class="go" data-act="done" data-id="${esc(d.id)}">Done</button><button data-act="edit" data-id="${esc(d.id)}">Edit</button></div></article>`;
}
const srow = (d, line, mood = 'calm') => `<div class="srow"><div class="sface">${face(mood, 'still')}</div><div><div class="tags">${tag(d)}</div><b>${esc(d.title)}</b><p class="meta">${line}</p></div><button data-act="edit" data-id="${esc(d.id)}">Edit</button></div>`;
function renderNow(now) {
  const s = S(), tasks = all('task'), habits = all('habit'), tk = L.dayKey(now, s.tz);
  const nag = all().filter(d => L.live(d, now, s)).sort((a, b) => urg(a, b, now));
  const wait = tasks.filter(t => t.status === 'waiting');
  const soon = [...tasks.filter(t => t.status === 'active' && t.startAt > now).map(t => ({ d: t, at: t.startAt })),
    ...habits.map(h => ({ d: h, h: L.habitDay(h, now, s) })).filter(x => x.h.on && !x.h.done && now < x.h.start).map(x => ({ d: x.d, at: x.h.start }))].sort((a, b) => a.at - b.at);
  const doneT = tasks.filter(t => t.status === 'done' && L.dayKey(t.doneAt, s.tz) === tk), doneH = habits.filter(h => L.habitDay(h, now, s).done), nDone = doneT.length + doneH.length;
  setHTML($('#listNow'), nag.length ? nag.map(d => card(d, now)).join('') : '<p class="empty">Nothing is nagging you right now. Enjoy it while it lasts.</p>');
  $('#waitHead').hidden = !wait.length;
  setHTML($('#listWait'), wait.map(d => srow(d, 'Starts when “' + esc(st.items.get(d.after)?.title || 'the other task') + '” is done')).join(''));
  setHTML($('#listSoon'), soon.length ? soon.map(({ d, at }) => srow(d, `${d.kind === 'habit' ? 'Habit, starts' : 'Starts'} ${dayWord(at)} at ${fmtT(at)}${d.dueAt ? ' · deadline ' + fmtT(d.dueAt) : ''}`)).join('') : '<p class="empty">Nothing scheduled for later.</p>');
  setHTML($('#listDone'), nDone ? [...doneT.map(t => ({ t: t.title, at: t.doneAt })), ...doneH.map(h => ({ t: h.title, at: L.habitDay(h, now, s).doneAt }))].sort((a, b) => b.at - a.at).map(x => `<div class="srow"><div class="sface">${face('proud', 'still')}</div><div><b>${esc(x.t)}</b><p class="meta">done at ${fmtT(x.at)}</p></div></div>`).join('') : '<p class="empty">Nothing finished yet today.</p>');
  setTxt($('#doneCount'), nDone); setTxt($('#stDone'), nDone); setTxt($('#stLeft'), nag.length + soon.length + wait.length);
  const w = weekData(L.addDays(L.dayStart(now, s.tz), -((L.weekday(now, s.tz) + 6) % 7), s.tz), now); setTxt($('#stWeek'), w.score == null ? '—' : w.score + '%');
  let mood = 'sleepy', say;
  if (nag[0]) { const d = nag[0], n = L.nagCount(d, now, s); mood = MOOD[L.level(d, now, s)]; say = `${s.name ? s.name + '! ' : ''}“${d.title}”: ${L.late(d, now) ? L.dur(now - d.dueAt) + ' late!' : d.dueAt ? L.dur(d.dueAt - now) + ' left.' : 'waiting for you.'} ${n > 0 ? `I've reminded you ${n} ${n === 1 ? 'time' : 'times'}.` : 'I start nagging now.'}`; }
  else if (soon[0]) { mood = 'calm'; say = `All quiet… until ${fmtT(soon[0].at)}. Then “${soon[0].d.title}” begins.`; }
  else if (nDone) { mood = 'proud'; say = `You finished ${nDone} ${nDone > 1 ? 'things' : 'thing'} today. I'm almost proud. Got more?`; }
  else say = 'Nothing to nag about. Suspicious. Tell me what you need to do!';
  if ($('#heroFace')._m !== mood) { $('#heroFace').innerHTML = face(mood); $('#heroFace')._m = mood; }
  setTxt($('#heroSay'), say);
  pushNotice();
}
function renderDaily(now) {
  const s = S(), hs = all('habit'), ws = L.addDays(L.dayStart(now, s.tz) + 12 * L.HOUR, -((L.weekday(now, s.tz) + 6) % 7), s.tz), tk = L.dayKey(now, s.tz);
  setHTML($('#habitList'), hs.length ? hs.map(h => {
    const hd = L.habitDay(h, now, s), k = L.streak(h, now, s); let status, mood = 'calm', btn = '';
    if (h.paused) { status = 'Paused'; mood = 'sleepy'; } else if (!hd.on) { status = 'Day off today'; mood = 'sleepy'; }
    else if (hd.done) { status = 'Done today at ' + fmtT(hd.doneAt); mood = 'proud'; }
    else if (now < hd.start) status = 'Starts nagging at ' + fmtT(hd.start);
    else if (now > hd.end) { status = 'Window closed today'; mood = 'angry'; }
    else { mood = MOOD[L.level(h, now, s)]; status = `Nagging now · reminded ${L.nagCount(h, now, s)}×`; }
    if (hd.on && !h.paused && !hd.done) btn = `<button class="go" data-act="done" data-id="${esc(h.id)}">Done today</button>`;
    const dots = Array.from({ length: 7 }, (_, i) => { const day = L.addDays(ws, i, s.tz), x = L.habitDay(h, day, s), cl = !x.on ? 'off' : x.done ? 'ok' : x.k < tk ? 'miss' : x.k === tk ? 'today' : 'up'; return `<span class="dot ${cl}">${L.DAYN[L.weekday(day, s.tz)][0]}</span>`; }).join('');
    const dn = (h.days || L.ALLD).length === 7 ? 'Every day' : (h.days || []).map(x => L.DAYN[x]).join(', ');
    return `<article class="card hcard"><div class="hface">${face(mood)}</div><div><div class="tags">${tag(h)}</div><h3>${esc(h.title)}</h3><p class="meta">${esc(dn)} · ${esc(specText(h.time))}${h.until ? ' to ' + esc(specText(h.until)) : ''} · every ${h.every || 7} min</p><p class="hstat">${esc(status)}</p><div class="dots">${dots}</div></div><div class="hstreak"><b>${k}</b><span>day streak</span></div><div class="iacts">${btn}<button data-act="edit" data-id="${esc(h.id)}">Edit</button></div></article>`;
  }).join('') : `<div class="card hcard"><div class="hface">${face('sleepy')}</div><div><h3>No habits yet</h3><p>Try “Coding on Mon, Wed, Fri between 7pm and 9pm” or “Quran daily after Fajr”.</p></div><div class="iacts"><button class="go" data-act="add" data-kind="daily">Add a habit</button></div></div>`);
}
const GR = [[90, 'A+', 'proud', 'Who are you, and what did you do with the person who forgets everything? Amazing week.'], [80, 'A', 'proud', 'Excellent. I barely had to shout.'], [65, 'B', 'calm', 'Good week! A few things needed my loud voice.'], [50, 'C', 'nudge', 'Half done, half “later”. I\'ll be louder next week.'], [35, 'D', 'angry', 'My bells are tired. Next week we fix this together.'], [0, 'F', 'furious', 'I rang. You ignored. Next week I\'m bringing a bigger bell.']];
function weekData(ws, now) {
  const s = S(), we = L.addDays(ws, 7, s.tz), tk = L.dayKey(now, s.tz);
  const days = Array.from({ length: 7 }, (_, i) => { const d = L.addDays(ws + 12 * L.HOUR, i, s.tz); return { k: L.dayKey(d, s.tz), ms: d, lab: L.DAYN[L.weekday(d, s.tz)], done: 0, miss: 0 }; });
  const idx = ms => days.findIndex(x => x.k === L.dayKey(ms, s.tz));
  const w = { done: 0, miss: 0, nags: 0, items: [], habits: [] };
  for (const t of all('task')) {
    const a = t.status === 'done' ? t.doneAt : (t.status === 'missed' || t.status === 'dropped') ? (t.endAt || t.startAt) : 0;
    if (!a || a < ws || a >= we) continue; const i = idx(a); if (i < 0) continue;
    if (t.status === 'done') { w.done++; days[i].done++; } else { w.miss++; days[i].miss++; }
    w.items.push({ title: t.title, nags: L.nagCount(t, t.doneAt || t.endAt || now, s) });
  }
  for (const h of all('habit')) {
    const row = { title: h.title, dots: [], done: 0, active: 0, streak: L.streak(h, now, s) };
    days.forEach((d, i) => { const x = L.habitDay(h, d.ms, s); let c = 'off'; if (x.on) { if (x.done) { c = 'ok'; row.done++; row.active++; w.done++; days[i].done++; } else if (x.k < tk) { c = 'miss'; row.active++; w.miss++; days[i].miss++; } else c = x.k === tk ? 'today' : 'up'; } row.dots.push(c); });
    w.habits.push(row);
  }
  const den = w.done + w.miss; w.score = den ? Math.round(w.done / den * 100) : null; w.days = days;
  const r = w.score == null ? null : GR.find(x => w.score >= x[0]); w.grade = r ? { g: r[1], mood: r[2], v: r[3] } : { g: '?', mood: 'sleepy', v: 'No tasks this week. Suspicious. Give me something to nag about!' };
  w.best = days.reduce((a, b) => b.done > a.done ? b : a, days[0]); w.tough = w.items.sort((a, b) => b.nags - a.nags)[0];
  return w;
}
function renderReport(now) {
  const s = S(), cur = L.addDays(L.dayStart(now, s.tz), -((L.weekday(now, s.tz) + 6) % 7), s.tz); if (!R.ws) R.ws = cur;
  const w = weekData(R.ws, now), f = ms => new Date(ms).toLocaleDateString([], { month: 'short', day: 'numeric', timeZone: s.tz });
  setTxt($('#wTitle'), R.ws === cur ? 'This week' : 'Week of ' + f(R.ws)); setTxt($('#wRange'), f(R.ws) + ' – ' + f(L.addDays(R.ws, 6, s.tz))); $('#wNext').disabled = R.ws >= cur;
  if ($('#wFace')._m !== w.grade.mood) { $('#wFace').innerHTML = face(w.grade.mood); $('#wFace')._m = w.grade.mood; }
  setTxt($('#wGrade'), w.grade.g); setTxt($('#wVerdict'), w.grade.v); setTxt($('#wTalk'), w.grade.v);
  setHTML($('#wFigs'), [[w.score == null ? '—' : w.score + '%', 'Productivity score'], [w.done, 'Done'], [w.miss, 'Missed'], [w.habits.reduce((n, h) => Math.max(n, h.streak), 0), 'Best streak']].map(([v, l]) => `<div class="fig"><b>${esc(v)}</b><span>${l}</span></div>`).join(''));
  const mx = Math.max(1, ...w.days.map(d => d.done + d.miss));
  setHTML($('#wBars'), w.days.map(d => `<div class="bcol"><div class="btrack">${d.done + d.miss ? `<div class="bstack" style="height:${((d.done + d.miss) / mx * 100).toFixed(0)}%">${d.miss ? `<i class="bm" style="flex:${d.miss}"></i>` : ''}${d.done ? `<i class="bd" style="flex:${d.done}"></i>` : ''}</div>` : ''}</div><b>${d.lab}</b><span>${d.done} done${d.miss ? `<br><em>${d.miss} missed</em>` : ''}</span></div>`).join(''));
  setHTML($('#wHabits'), w.habits.length ? w.habits.map(h => `<div class="hrow"><div><b>${esc(h.title)}</b><div class="dots">${h.dots.map((c, i) => `<span class="dot ${c}">${w.days[i].lab[0]}</span>`).join('')}</div></div><span class="fd" style="font-size:22px">${h.done}/${h.active}</span></div>`).join('') : '<p class="muted">No habits yet.</p>');
  const hl = []; if (w.tough && w.tough.nags) hl.push(`<li><b>Most stubborn task:</b> “${esc(w.tough.title)}” needed ${w.tough.nags} reminders.</li>`); if (w.best && w.best.done) hl.push(`<li><b>Best day:</b> ${w.best.lab}, with ${w.best.done} done.</li>`);
  setHTML($('#wHigh'), hl.join('') || '<li>Nothing yet this week.</li>');
}
function renderSettings() {
  const s = S(), put = (id, v, p = 'value') => { const el = $(id); if (el && document.activeElement !== el && el[p] !== v) el[p] = v; };
  setTxt($('#acct'), st.user ? 'Logged in as ' + st.user.name : ''); put('#sName', s.name);
  $$('input[name=lvl]').forEach(r => { r.checked = r.value === s.level; });
  put('#sSound', !!s.sound, 'checked'); put('#sVoice', !!s.voice, 'checked'); put('#sQuiet', !!s.quiet, 'checked'); put('#sAsk', !!s.askSleep, 'checked');
  put('#sSleep', s.usualSleep); put('#sWake', s.usualWake); put('#sGap', String(s.prayerGap)); put('#sHanafi', !!s.hanafi, 'checked');
  const nk = L.nightKeyNow(Date.now(), s), n = s.nights[nk];
  setTxt($('#tonight'), n ? `Tonight: sleep ${n.sleep}, wake ${n.wake}.` : `Tonight: not set yet, so I'm using your usual ${s.usualSleep} to ${s.usualWake}.`);
  const opt = [...$('#sCity').options].find(o => o.value.startsWith(s.city + '|')); if (opt && document.activeElement !== $('#sCity')) $('#sCity').value = opt.value;
  const today = Date.now();
  setTxt($('#todayPrayers'), 'Today in ' + s.city + ': ' + ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(p => p[0].toUpperCase() + p.slice(1) + ' ' + fmtT(L.specTime('prayer:' + p, today, s))).join(' · '));
  if (!$('#adjs')._done) { $('#adjs').innerHTML = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(p => `<label>${p[0].toUpperCase() + p.slice(1)} (min)<input type="number" data-adj="${p}" min="-30" max="30"></label>`).join(''); $('#adjs')._done = true; }
  $$('[data-adj]').forEach(i => put('[data-adj=' + i.dataset.adj + ']', String(s.adj[i.dataset.adj] || 0)));
  if (!$('#words').contains(document.activeElement)) {
    const ws = s.words && s.words.length ? s.words : L.DEFAULT_WORDS;
    setHTML($('#words'), ws.map(([w, sp], i) => `<div class="wrow"><input value="${esc(w)}" data-w="${i}" aria-label="Words"><input value="${esc(sp)}" data-sp="${i}" aria-label="Time"><button data-delw="${i}" aria-label="Remove">×</button></div>`).join(''));
  }
  pushState(); renderPhone();
}
function renderPhone() {
  const card = $('#phoneCard'); if (!card) return; card.hidden = !NATIVE; if (!NATIVE) return;
  let s = {}; try { s = JSON.parse(nativeCall('status') || '{}'); } catch (e) { s = {}; }
  const rows = [['notif', 'Notifications'], ['exact', 'Alarms at the exact minute'], ['full', 'Full-screen alarms'], ['battery', 'Keep running in the background'], ['overlay', 'Show over other apps (for the bubble)']];
  setHTML($('#phonePerms'), rows.map(([k, label]) => `<div class="prow"><span class="${s[k] ? 'ok' : 'no'}">${s[k] ? '✓' : '!'}</span><span>${label}</span>${s[k] ? '' : `<button type="button" data-fix="${k}">Allow</button>`}</div>`).join(''));
  const b = $('#sBubble'); if (b && document.activeElement !== b) b.checked = !!s.bubble;
  setTxt($('#appVer'), s.version ? 'Nagu for Android, version ' + s.version : '');
}
function render() {
  const now = Date.now();
  try {
    if (view === 'now') renderNow(now); else if (view === 'daily') renderDaily(now); else if (view === 'report') renderReport(now); else renderSettings();
    setTxt($('#syncPill'), !st.token ? 'Not logged in' : st.online ? (st.outbox.size ? 'Saving…' : 'Synced') : 'Offline, will sync later');
    soundPill();
  } catch (e) { console.error(e); }
}
function route() { const h = location.hash.slice(1); view = ['now', 'daily', 'report', 'settings'].includes(h) ? h : 'now'; $$('.view').forEach(v => { v.hidden = v.id !== 'v-' + view; }); $$('nav.tabs a').forEach(a => a.dataset.v === view ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current')); render(); }

// ---------- reminders when the app is closed (Web Push) ----------
let reg = null;
const isIOS = /iphone|ipad|ipod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
const standalone = () => window.matchMedia('(display-mode: standalone)').matches || navigator.standalone;
async function pushSub() { try { return reg && reg.pushManager ? await reg.pushManager.getSubscription() : null; } catch (e) { return null; } }
let pushOn = false;
async function pushCheck() { pushOn = !!(await pushSub()) && typeof Notification !== 'undefined' && Notification.permission === 'granted'; render(); }
function pushText() {
  if (isIOS && !standalone()) return ['iPhone: tap the Share button, then “Add to Home Screen”. Open Nagu from your home screen and turn on reminders there.', false];
  if (!('serviceWorker' in navigator) || !('PushManager' in window)) return ['This browser can\'t get reminders while Nagu is closed. Keep this page open, or use Chrome.', false];
  if (typeof Notification !== 'undefined' && Notification.permission === 'denied') return ['Notifications are blocked for Nagu. Allow them in your browser or phone settings.', false];
  if (pushOn) return ['Reminders are on for this device, even when Nagu is closed.', false];
  return ['Turn on reminders so I can nag you even when Nagu is closed.', true];
}
function pushNotice() { const [t, can] = pushText(); $('#pushNotice').hidden = pushOn || !!NATIVE; setTxt($('#pushText'), t); $('#pushBtn').hidden = !can; }
function pushState() {
  if (NATIVE) { setTxt($('#pushState'), 'On this phone, reminders ring as full-screen alarms from the Nagu app, even when it is closed.'); $('#pushBtn2').hidden = $('#testPush').hidden = true; return; }
  const [t, can] = pushText(); setTxt($('#pushState'), t); $('#pushBtn2').hidden = !can; $('#testPush').hidden = !pushOn;
}
function enablePush() {
  if (typeof Notification === 'undefined') return;
  Notification.requestPermission().then(async p => {
    if (p !== 'granted') { toast('Notifications weren\'t allowed, so I can only nag while Nagu is open.', 'nudge'); render(); return; }
    try {
      reg = reg || await navigator.serviceWorker.ready;
      const { key } = await api('/vapid');
      const raw = Uint8Array.from(atob(key.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((key.length + 3) % 4)), c => c.charCodeAt(0));
      const sub = (await reg.pushManager.getSubscription()) || await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: raw });
      await api('/subscribe', { method: 'POST', body: { subscription: sub.toJSON() } });
      toast('Reminders are on. I\'ll find you even when Nagu is closed.', 'proud');
    } catch (e) { toast('Could not turn on reminders: ' + e.message, 'angry'); }
    pushCheck();
  });
}

// ---------- logging in ----------
function showLogin() { $('#login').hidden = !!st.token; if (!st.token) { $('#loginFace').innerHTML = face('calm'); setTimeout(() => $('#lu').focus(), 50); } }
async function doLogin(create) {
  const username = $('#lu').value.trim(), password = $('#lp').value; setTxt($('#lerr'), '');
  if (!username || !password) { setTxt($('#lerr'), 'Type a username and a password.'); return; }
  $('#lgo').disabled = $('#lnew').disabled = true;
  try {
    const tzName = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Dubai';
    const d = await api(create ? '/register' : '/login', { method: 'POST', body: { username, password, settings: { name: username, tz: tzName } } });
    st.token = d.token; st.user = d.user; st.items.clear(); st.last = 0; st.outbox.clear(); st.rawS = {}; st.S = L.settingsOf({}); st.sDirty = false;
    idbSet('token', st.token); persist(); nativeCall('setToken', st.token); $('#lp').value = ''; showLogin(); unlock(); await sync(); pushCheck(); offerOld();
    toast(create ? `Welcome, ${d.user.name}! Add your first task.` : `Welcome back, ${d.user.name}.`, 'proud');
  } catch (e) { setTxt($('#lerr'), e.message); }
  $('#lgo').disabled = $('#lnew').disabled = false;
}
function logoutLocal() { st.token = ''; st.user = null; st.items.clear(); st.outbox.clear(); st.last = 0; idbSet('token', ''); persist(); nativeCall('setToken', ''); showLogin(); render(); }
/** Tasks saved in the old, offline version of the Android app: offer once to move them into the account. */
async function offerOld() {
  if (!NATIVE || !st.token) return;
  let old = []; try { old = JSON.parse(nativeCall('oldTasks') || '[]'); } catch (e) { old = []; }
  const now = Date.now(), keep = old.filter(o => o && o.title && (o.kind === 'habit' || (o.status === 'active' && (!o.dueAt || o.dueAt > now - L.DAY))));
  if (!keep.length) { if (old.length) nativeCall('oldTasksDone'); return; }
  const yes = await ask(`You had ${keep.length} reminder${keep.length > 1 ? 's' : ''} in the old phone app. Move ${keep.length > 1 ? 'them' : 'it'} into your account?`, 'Move them');
  if (yes) for (const o of keep) {
    const every = Math.max(1, Math.min(240, Math.round(o.every || 7))), base = { id: newId(), title: String(o.title).slice(0, 80), cat: CATS.includes(o.cat) ? o.cat : 'other', who: o.who || '', every, createdAt: o.createdAt || now };
    if (o.kind === 'habit') { const days = L.ALLD.filter(d => ((o.daysMask ?? 127) >> d) & 1); save({ ...base, kind: 'habit', time: /^\d\d:\d\d$/.test(o.time || '') ? o.time : S().habitTime, until: '', days: days.length ? days : L.ALLD.slice(), log: {}, paused: !!o.paused }); }
    else save({ ...base, kind: 'task', status: 'active', startAt: o.startAt || now, dueAt: o.dueAt || 0, anchor: o.nextAt > now ? o.nextAt : now + every * MIN, nagBase: 0 });
  }
  nativeCall('oldTasksDone');
  if (yes) toast(`Moved ${keep.length} reminder${keep.length > 1 ? 's' : ''}. They're on all your devices now.`, 'proud');
}

// ---------- voice typing ----------
const SR = window.SpeechRecognition || window.webkitSpeechRecognition; let rec = null, recBase = '';
const HAS_MIC = !!SR || !!(NATIVE && NATIVE.voice);
function startDict() {
  if (NATIVE && NATIVE.voice) { recBase = $('#q').value.trim(); nativeCall('voice'); return; }
  if (!SR) return;
  if (rec) { try { rec.stop(); } catch (e) { } return; }
  rec = new SR(); rec.lang = navigator.language || 'en-US'; rec.interimResults = true; recBase = $('#q').value.trim(); viaVoice = true;
  rec.onresult = ev => { let t = ''; for (const r of ev.results) t += r[0].transcript; $('#q').value = (recBase ? recBase + ' ' : '') + t; onQ(); };
  rec.onend = rec.onerror = () => { rec = null; $('#mic').classList.remove('on'); };
  $('#mic').classList.add('on'); try { rec.start(); } catch (e) { rec = null; }
}

// ---------- wiring ----------
addEventListener('pointerdown', unlock, true); addEventListener('keydown', unlock, true);
document.addEventListener('click', e => { const b = e.target.closest('[data-act]'); if (!b) return; const id = b.dataset.id, a = b.dataset.act; if (a === 'done') complete(id); else if (a === 'edit') openSheet({ editId: id }); else if (a === 'ex') openSheet({ text: b.dataset.text }); else if (a === 'add') openSheet({ kind: b.dataset.kind }); });
$('#loginForm').addEventListener('submit', e => { e.preventDefault(); doLogin(false); }); $('#lnew').onclick = () => doLogin(true);
$('#openAdd').onclick = () => openSheet(); $('#fab').onclick = () => openSheet();
$('#sayIt').onclick = $('#fabMic').onclick = () => { openSheet(); startDict(); }; $('#mic').onclick = startDict;
$('#soundPill').onclick = () => { unlock(); ring(0); };
$('#addForm').addEventListener('submit', submit); $('#shClose').onclick = $('#shCancel').onclick = closeSheet;
$('#sheet').addEventListener('click', e => { if (e.target.id === 'sheet') closeSheet(); });
$('#q').addEventListener('input', onQ); $('#q').addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); $('#addForm').requestSubmit(); } });
$('#startSel').addEventListener('change', () => { touched.start = true; startVis(); preview(); });
$('#startTime').addEventListener('input', () => { touched.start = true; if (kind() === 'today') $('#startSel').value = 'at'; preview(); });
$('#dueTime').addEventListener('input', () => { touched.due = true; preview(); });
$('#every').addEventListener('input', () => { touched.every = true; preview(); });
$('#cat').addEventListener('change', () => { touched.cat = true; });
$('#days').addEventListener('change', () => { touched.days = true; preview(); });
$$('input[name=kind]').forEach(r => r.addEventListener('change', () => { touched.kind = true; setKind(r.value); onQ(); }));
$('#afterBox').addEventListener('change', e => { if (e.target.name === 'afterPick') { afterId = e.target.value; preview(); } });
$('#nSave').onclick = () => { const sl = $('#nSleep').value, wk = $('#nWake').value; if (!sl || !wk) return; saveS({ nights: { ...S().nights, [L.nightKeyNow(Date.now(), S())]: { sleep: sl, wake: wk } } }); touched.start = touched.due = false; onQ(); toast(`Got it: sleep ${sl}, wake ${wk}. I'll stay quiet till then.`, 'calm'); };
$('#eDel').onclick = async () => { const id = E.id; if (id && await ask('Delete this for good? It will also leave your weekly report.', 'Delete')) { closeSheet(); save({ ...st.items.get(id), deleted: true }); toast('Deleted.', 'calm'); } };
$('#eGive').onclick = async () => { const d = st.items.get(E.id); if (d && await ask('Give up on “' + d.title + '”? It counts as missed.', 'Give up')) { closeSheet(); save({ ...d, status: 'dropped', endAt: Date.now() }); toast('Okay. I\'m disappointed, but okay.', 'angry'); } };
$('#ePause').onclick = () => { const d = st.items.get(E.id); if (!d) return; closeSheet(); save({ ...d, paused: !d.paused, pausedAt: d.paused ? 0 : Date.now() }); };
$('#nDone').onclick = () => { $('#nBtns').hidden = true; $('#nConfirm').hidden = false; $('#nYes').focus(); };
$('#nYes').onclick = () => complete(N.id); $('#nNo').onclick = () => { $('#nConfirm').hidden = true; $('#nBtns').hidden = false; };
$('#nOnIt').onclick = () => later(N.id);
$('#nag').addEventListener('click', e => { if (e.target.id === 'nag') { const c = $('.nagcard'); c.classList.remove('shake'); void c.offsetWidth; c.classList.add('shake'); $('#nNope').hidden = false; } });
$('#party').onclick = () => { $('#party').hidden = true; };
document.addEventListener('keydown', e => { if (e.key === 'Escape') { if (!$('#nag').hidden) { e.preventDefault(); $('#nNope').hidden = false; } else if (!$('#ask').hidden) $('#askNo').click(); else if (!$('#sheet').hidden) closeSheet(); } });
$('#wPrev').onclick = () => { R.ws = L.addDays(R.ws, -7, tz()); render(); }; $('#wNext').onclick = () => { R.ws = L.addDays(R.ws, 7, tz()); render(); };
$('#wCopy').onclick = () => { const w = weekData(R.ws, Date.now()); navigator.clipboard.writeText(`Nagu weekly report (${$('#wRange').textContent})\nGrade: ${w.grade.g}  Score: ${w.score == null ? '—' : w.score + '%'}\nDone: ${w.done}  Missed: ${w.miss}\n${w.habits.map(h => `${h.title}: ${h.done}/${h.active} days`).join('\n')}`).then(() => toast('Report copied.', 'proud'), () => { }); };
$('#sName').addEventListener('change', e => saveS({ name: e.target.value.trim().slice(0, 30) }));
$$('input[name=lvl]').forEach(r => r.addEventListener('change', () => saveS({ level: r.value })));
[['#sSound', 'sound'], ['#sVoice', 'voice'], ['#sQuiet', 'quiet'], ['#sAsk', 'askSleep'], ['#sHanafi', 'hanafi']].forEach(([id, k]) => $(id).addEventListener('change', e => saveS({ [k]: e.target.checked })));
$('#sSleep').addEventListener('change', e => { if (e.target.value) saveS({ usualSleep: e.target.value }); });
$('#sWake').addEventListener('change', e => { if (e.target.value) saveS({ usualWake: e.target.value }); });
$('#sGap').addEventListener('change', e => saveS({ prayerGap: Math.max(0, Math.min(60, Math.round(+e.target.value || 0))) }));
$('#sCity').addEventListener('change', e => { const [city, lat, lng, z] = e.target.value.split('|'); saveS({ city, lat: +lat, lng: +lng, tz: z }); });
$('#adjs').addEventListener('change', e => { const p = e.target.dataset.adj; if (p) saveS({ adj: { ...S().adj, [p]: Math.max(-30, Math.min(30, Math.round(+e.target.value || 0))) } }); });
const wordsNow = () => { const ws = S().words && S().words.length ? S().words : L.DEFAULT_WORDS; return ws.map(w => w.slice()); };
$('#words').addEventListener('change', e => { const ws = wordsNow(), i = +(e.target.dataset.w ?? e.target.dataset.sp); if (Number.isNaN(i)) return; if (e.target.dataset.w != null) ws[i][0] = e.target.value.trim().toLowerCase(); else ws[i][1] = e.target.value.trim(); saveS({ words: ws.filter(w => w[0] && w[1]) }); });
$('#words').addEventListener('click', e => { const i = e.target.dataset.delw; if (i == null) return; const ws = wordsNow(); ws.splice(+i, 1); $('#words')._h = null; saveS({ words: ws }); });
$('#addWord').onclick = () => { const ws = wordsNow(); ws.push(['after gym', '20:00']); $('#words')._h = null; saveS({ words: ws }); };
$('#resetWords').onclick = () => { $('#words')._h = null; saveS({ words: null }); };
$('#setTonight').onclick = () => { openSheet({ text: 'tomorrow' }); $('#nightBox').hidden = false; $('#nSleep').value = S().usualSleep; $('#nWake').value = S().usualWake; };
$('#logout').onclick = async () => { const sub = await pushSub(); try { await api('/logout', { method: 'POST', body: { endpoint: sub && sub.endpoint } }); } catch (e) { } try { if (sub) await sub.unsubscribe(); } catch (e) { } logoutLocal(); };
$('#pushBtn').onclick = $('#pushBtn2').onclick = enablePush;
$('#testPush').onclick = async () => { try { const r = await api('/test-push', { method: 'POST', body: {} }); toast(r.sent ? 'Test reminder sent. It should arrive in a few seconds.' : 'No device got it. Turn reminders off and on again.', r.sent ? 'proud' : 'nudge'); } catch (e) { toast(e.message, 'angry'); } };
addEventListener('hashchange', route);
document.addEventListener('visibilitychange', () => { if (!document.hidden) { sync(); tick(); } });
addEventListener('online', sync);

// ---------- start ----------
$('#brandFace').innerHTML = face('calm', 'still'); $('#nFace2').innerHTML = face('nudge', 'still');
$$('.lvface').forEach(el => { el.innerHTML = face(el.dataset.m, 'still'); });
$$('.needs-mic').forEach(el => { el.hidden = !HAS_MIC; }); $$('.no-mic').forEach(el => { el.hidden = HAS_MIC; });
// Called by the Android app: spoken text, the widget's add button, the back button, and the phone settings card.
window.naguVoice = text => { if ($('#sheet').hidden) openSheet(); viaVoice = true; $('#q').value = (recBase ? recBase + ' ' : '') + String(text || ''); onQ(); };
window.naguAdd = text => { if ($('#login').hidden) openSheet({ text: String(text || '') }); };
window.naguBack = () => { if (!$('#nag').hidden) return true; if (!$('#ask').hidden) { $('#askNo').click(); return true; } if (!$('#sheet').hidden) { closeSheet(); return true; } if (view !== 'now') { location.hash = '#now'; return true; } return false; };
window.naguPhone = () => renderPhone();
document.addEventListener('click', e => { const f = e.target.closest('[data-fix]'); if (f) nativeCall('fix', f.dataset.fix); });
$('#sBubble').onchange = e => { nativeCall('setBubble', e.target.checked); setTimeout(renderPhone, 600); };
if (NATIVE && st.token) { nativeCall('setToken', st.token); setTimeout(offerOld, 1500); }
showLogin(); route();
if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('/sw.js').then(r => { reg = r; pushCheck(); }).catch(() => { });
  navigator.serviceWorker.addEventListener('message', e => { const m = e.data || {}; if (m.type === 'sync' || m.type === 'push') sync(); if (m.type === 'open' && m.id) { sync().then(() => { const d = st.items.get(m.id); if (d && L.live(d, Date.now(), S())) alarm(d); }); } });
}
const qp = new URLSearchParams(location.search).get('nag');
sync().then(() => { if (qp) { const d = st.items.get(qp); if (d && L.live(d, Date.now(), S())) alarm(d); history.replaceState(null, '', '/' + location.hash); } });
setInterval(tick, 5000); setInterval(sync, 30000);
