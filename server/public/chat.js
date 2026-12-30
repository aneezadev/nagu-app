// Nagu's chat, used by the server and the web app: understanding what you write, Nagu's replies
// (a stubborn little kid), his own messages (good morning, hourly check-ins) and the "Your days" report.
import * as L from './logic.js';
const { MIN, HOUR, DAY } = L;

/** What you can be doing. Colours match the Sticker Journal tapes. */
export const ACTS = { teach: 'Teaching', study: 'Studying', work: 'Facebook & job hunt', eat: 'Eating', break: 'Break', scroll: 'Scrolling', other: 'Something else' };
export const ACT_COLOR = { teach: '#B9D4F5', study: '#A8DDBF', work: '#F6C95E', eat: '#F9B98A', break: '#D5C6F2', scroll: '#F7B5C2', other: '#E6DED0' };
export const askChips = S => [`Teaching ${S.student || 'Qudsia'}`, 'Studying', 'Facebook & job hunt', 'Eating', 'Taking a break', 'Scrolling'];

const WORDS = {
  study: /\b(study|studying|studied|revis\w*|homework|notes|maths?|physics|chemistry|biology|english|urdu|islamiat|islamiyat|computer|science|reading|practi[cs]e|practi[cs]ing|exam|test|chapter|lecture|course|learning|learn|coding|code|programming)\b/,
  work: /\b(facebook|fb|marketplace|listings?|post|posting|posted|customers?|jobs?|cv|resume|apply|applying|applied|application|interview|linkedin|indeed|bayt|emails?|shop|selling|sell|sold|clients?|working)\b/,
  eat: /\b(breakfast|lunch|dinner|eat|eating|ate|food|snacks?|cravings?|cook|cooking|tea|chai|coffee|hungry|meal)\b/,
  break: /\b(break|rest|resting|nap|napping|bath|shower|namaz|pray|praying|prayer|salah|chores|cleaning|washing|laundry|walk|walking|family|shopping|getting ready)\b/,
  scroll: /\b(scroll|scrolling|instagram|insta|tiktok|youtube|yt|netflix|reels|nothing|bored|chill|chilling|phone|watching|movie|drama|series|gaming|games?|snapchat|snap|twitter|wasting)\b/,
};
const STOP = new Set(['the', 'and', 'for', 'with', 'from', 'into', 'some', 'my', 'your', 'have', 'this', 'that', 'daily', 'every', 'today', 'practice', 'manage', 'find', 'make', 'take', 'call', 'about']);
const escRe = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const norm = text => ' ' + String(text || '').toLowerCase().replace(/[’`]/g, "'").replace(/[^a-z0-9' ]+/g, ' ').replace(/\s+/g, ' ').trim() + ' ';
const hhmm = (ms, tz) => { const p = L.local(ms, tz); return L.pad(p.h) + ':' + L.pad(p.mi); };
const seedOf = s => { let h = 7; for (const c of String(s)) h = (h * 31 + c.charCodeAt(0)) >>> 0; return h; };
const pick = (arr, seed) => arr[seedOf(seed) % arr.length];
export const clock12 = (ms, tz) => { const p = L.local(ms, tz), h = p.h % 12 || 12; return h + ':' + L.pad(p.mi) + (p.h < 12 ? ' am' : ' pm'); };

/** Your day runs from waking up to sleeping, so 1 am still belongs to yesterday. */
export const yourDay = (t, S) => { const d = L.dayStart(t, S.tz) + 12 * HOUR; return t < L.wakeOn(d, S) ? L.addDays(d, -1, S.tz) : d; };
/** Things still to do today: habits whose time has come (or, with `all`, any left today) and live tasks. */
export function leftToday(items, S, now, all = false) {
  const out = [], day = yourDay(now, S);
  for (const it of items) {
    if (!it || it.deleted) continue;
    if (it.kind === 'habit') { const h = L.habitDay(it, day, S); if (h.on && !h.done && !it.paused && (all === 'any' || (all ? now <= h.end : now >= h.start && now <= h.end))) out.push(it); }
    else if (it.status === 'active' && it.startAt <= now) out.push(it);
  }
  return out;
}
const listText = its => { const n = its.map(i => i.title); return n.length <= 1 ? n.join('') : n.slice(0, -1).join(', ') + ' and ' + n[n.length - 1]; };

/** Items on your list that a "done" message points at, like "had breakfast" or "studied maths". */
function matchItems(t, items, S, now) {
  const words = new Set(t.trim().split(' ').map(L.stem));
  const scored = [];
  for (const it of leftToday(items, S, now, 'any')) {
    const keys = it.title.toLowerCase().split(/[^a-z0-9]+/).filter(w => w.length >= 3 && !STOP.has(w)).map(L.stem);
    const n = keys.filter(k => words.has(k) || (k === 'math' && words.has('maths')) || (k === 'maths' && words.has('math'))).length;
    if (n) scored.push([n, it]);
  }
  scored.sort((a, b) => b[0] - a[0]);
  return scored.filter(x => x[0] === (scored[0] || [0])[0]).slice(0, 2).map(x => x[1]);
}

/** What a message means. */
export function read(text, S, items = [], now = Date.now()) {
  const t = norm(text), student = String(S.student || 'Qudsia').toLowerCase();
  const done = /\b(done|did|finished|finish|completed|complete|had|ate|studied|taken|took|made|sent|applied|posted|cleaned|ticked)\b/.test(t);
  if (/\b(good ?morning|gm|i'?m (up|awake)|im (up|awake)|woke up|just woke|awake now)\b/.test(t) || t.trim() === 'morning') return { intent: 'morning' };
  if (/\b(good ?night|gn|going to (sleep|bed)|off to (sleep|bed)|sleeping now|sleep now|bed ?time)\b/.test(t)) return { intent: 'night' };
  if (/\b(reached|i'?m home|im home|back home|home now|at home|got home|i'?m back|im back|back now|done teaching|finished teaching|class (is )?over|tuition (is )?over|teaching (is )?(done|over))\b/.test(t)) return { intent: 'home' };
  if (!done && new RegExp('\\b(teach|teaching|tuition|tutor|tutoring|lesson|' + escRe(student) + ')\\b').test(t)) return { intent: 'teach', cat: 'teach' };
  if (/\b(what'?s left|what is left|what'?s next|what should i do|what do i (have|need) to do|my tasks|to ?do|todo|remaining)\b/.test(t)) return { intent: 'left' };
  let cat = null;
  for (const k of ['study', 'work', 'eat', 'break', 'scroll']) if (WORDS[k].test(t)) { cat = k; break; }
  if (!cat) for (const it of items) if (it.subject && !it.deleted && t.includes(' ' + it.title.toLowerCase() + ' ')) { cat = 'study'; break; }
  const hits = done ? matchItems(t, items, S, now) : [];
  if (hits.length) return { intent: 'done', cat: cat || 'other', ids: hits.map(h => h.id), titles: hits.map(h => h.title) };
  if (cat) return { intent: 'activity', cat };
  if (/\b(thanks|thank you|thx|shukriya|jazakallah\w*)\b/.test(t)) return { intent: 'thanks' };
  if (/^ (ok|okay|okk+|deal|fine|sure|alright|yes|yeah|yep|k|done deal|okay okay|ok ok)( [a-z!]+)? $/.test(t) || /\b(deal|okay okay)\b/.test(t)) return { intent: 'ok' };
  if (/\b(hi+|hello|hey+|salam|assalam\w*|aoa|nagu|how are you)\b/.test(t)) return { intent: 'hi' };
  return { intent: 'unknown', cat: 'other' };
}

/** Nagu's answer, in the voice of a stubborn little kid. ctx: {S, now, items, teachMs} */
export function reply(r, ctx) {
  const { S, now, items } = ctx, n = S.name ? ' ' + S.name : '', seed = now + r.intent, tz = S.tz;
  const left = leftToday(items, S, now), all = leftToday(items, S, now, true), ask = askChips(S);
  const leftLine = left.length ? ` Still waiting for you: ${listText(left.slice(0, 4))}.` : ' And your list is all done!';
  switch (r.intent) {
    case 'morning': {
      const subj = all.filter(i => i.subject);
      const late = L.local(now, tz).h >= 13;
      return { text: `${late ? `Finally!! It's ${clock12(now, tz)}, sleepyhead.` : `Yaaay, you're up! Good morning${n}!`} I wrote down ${clock12(now, tz)} as your wake-up time.${subj.length ? ` Today is ${subj.map(i => i.title).join(' + ')} day!` : ''} Breakfast first, then we get stuff done. Deal?`, quick: ['Deal!', 'Having breakfast'] };
    }
    case 'night': return { text: pick([`Good night${n}! I'll stop bugging you... until tomorrow. Sleep tight!`, `Nighty night! Tomorrow I'm waking you at ${clock12(L.specTime(S.morning || '11:40', now + DAY, S), tz)}. No escaping!`], seed), quick: [] };
    case 'teach': return { text: pick([`Okay okay, I'll be super quiet while you teach ${S.student || 'Qudsia'}. Text me when you reach home!`, `Shhh, teaching time. I won't make a sound. Text me the second you're home, promise?`], seed), quick: ["I'm home"] };
    case 'home': return ctx.teachMs ? { text: `You're home! I missed you. You were gone ${L.dur(ctx.teachMs)}. So, what are you doing now?`, quick: ask } : { text: `Welcome back! What are you doing now?`, quick: ask };
    case 'done': return { text: pick([`Yesss! ${listText(r.titles.map(t => ({ title: `"${t}"` })))} done. Gold star for you!`, `Wooo! ${listText(r.titles.map(t => ({ title: `"${t}"` })))} done! See? You CAN do it.`], seed) + (left.length > r.ids.length ? ' Next one!' : ''), quick: [] };
    case 'activity': return {
      study: { text: pick(['Ooh, studying! Keep going, I\'m watching you.', 'Studying? Yay! No phone until you finish, okay?'], seed), quick: [] },
      work: { text: pick(['Facebook for WORK, not for scrolling, right? Go find that job!', 'Job hunting! Send one more application for me, pleeease?'], seed), quick: [] },
      eat: { text: pick(['Yum! Eat properly, then back to work, okay?', 'Eating is allowed. Eating for two hours is NOT. I\'m counting!'], seed), quick: [] },
      break: { text: pick(['A short break. Not a forever break. I\'m timing you!', 'Okay, rest a little. But I\'ll be back in an hour!'], seed), quick: [] },
      scroll: { text: pick(['Nooo! Scrolling again?! Put the phone down!', 'SCROLLING?! I\'m telling on you!'], seed) + (left.length ? leftLine : ' Go study or send a job application, pleeease?'), quick: ['Okay, okay', 'Studying now'] },
    }[r.cat] || { text: 'Hmm okay.' + leftLine, quick: [] };
    case 'left': return { text: all.length ? `Still to do today: ${listText(all)}. Pick one and GO!` : 'Everything is done! Who are you?! I\'m so proud.', quick: [] };
    case 'ok': return { text: pick(['Good! I\'ll check on you in a bit.', 'Pinky promise? Okay. I\'m watching!'], seed), quick: [] };
    case 'hi': return { text: pick([`Hiii${n}! What are you doing right now?`, 'Hello hello! Tell me what you\'re doing. I\'m nosy.'], seed), quick: ask };
    case 'thanks': return { text: pick(['Hehe, you\'re welcome. Now go do your stuff!', 'You\'re welcome! I\'m still watching though.'], seed), quick: [] };
    default: return { text: 'Hmm? I\'m only little, I didn\'t get that. Are you studying, teaching, on Facebook, eating or scrolling?', quick: ask };
  }
}

/** Changes a message makes, applied to a copy of the raw settings. Returns {raw, changed, teachMs}. */
export function effects(r, rawS, now) {
  const S = L.settingsOf(rawS), tz = S.tz, raw = { ...rawS, nights: { ...(rawS.nights || {}) } };
  let changed = false, teachMs = 0;
  if (r.intent === 'morning') {
    const k = L.dayKey(L.addDays(L.dayStart(now, tz) + 12 * HOUR, -1, tz), tz);
    raw.nights[k] = { ...(raw.nights[k] || {}), wake: hhmm(now, tz) }; changed = true;
  }
  if (r.intent === 'night') { const k = L.nightKeyNow(now, S); raw.nights[k] = { ...(raw.nights[k] || {}), sleep: hhmm(now, tz) }; changed = true; }
  if (r.intent === 'teach') { raw.dnd = { kind: 'teach', since: now, until: now + 6 * HOUR }; changed = true; }
  if (r.intent === 'home' || r.intent === 'morning') {
    const d = L.dndWindow(now, S);
    if (d) { teachMs = now - d[0]; raw.dnd = { ...S.dnd, until: now }; changed = true; }
  }
  if (changed) {  // forget nights older than three weeks
    const old = L.dayKey(now - 21 * DAY, tz);
    for (const k of Object.keys(raw.nights)) if (k < old) delete raw.nights[k];
  }
  return { raw, changed, teachMs };
}

// ---------- Nagu's own messages ----------
const MORNING = [
  (c, n) => `Gooood morning${n}! Rise and shine! Say "good morning" back so I know you're up.`,
  (c) => `Helloooo? It's ${c}. Wake uuup! Say good morning!`,
  () => 'I\'m not going away. Good morning, sleepyhead!',
  () => 'Knock knock! Still sleeping? Say "good morning", pleeease!',
  (c) => `It's ${c} already! Up up up!`,
  () => 'Last one, I promise. If you\'re awake, just say good morning!',
];
const CHECKIN = [
  (c) => `It's ${c}! What are you doing right now?`,
  (c) => `Knock knock! ${c} check-in. What are you up to?`,
  () => 'Report time! Studying? Teaching? Scrolling?? Tell me!',
  (c, n) => `Psst${n}! What are you doing? Not scrolling, I hope.`,
  () => 'Hourly spy check! What are you doing?',
];

/** Nagu's own messages due after `from`, for the next `hours`. st = what Nagu remembers about today. */
export function botPlan(S, items, st, from, hours = 24) {
  const out = [], until = from + hours * HOUR, tz = S.tz, n = S.name ? ' ' + S.name : '';
  st = st || {};
  const today = L.dayStart(from, tz) + 12 * HOUR, rep = Math.max(1, S.gmRepeat || 10) * MIN;
  const days = [-1, 0, 1].map(i => L.addDays(today, i, tz));
  const quiet = t => !!L.dndWindow(t, S);
  if (S.morning) for (const d of days.slice(1)) {
    if (st.gmDay === L.dayKey(d, tz)) continue;  // already said good morning that day
    const t0 = L.specTime(S.morning, d, S);
    MORNING.forEach((f, i) => { const t = t0 + i * rep; if (t > from && t <= until && !quiet(t)) out.push({ id: 'gm:' + t, t, kind: 'morning', text: f(clock12(t, tz), n), quick: ['Good morning!'] }); });
  }
  if (S.checkins) {
    const gap = Math.max(15, S.checkGap || 60) * MIN;
    for (const d of days) {
      const k = L.dayKey(d, tz), t0 = S.morning ? L.specTime(S.morning, d, S) : 0;
      const start = st.gmDay === k ? st.gmAt : Math.max(L.wakeOn(d, S), t0 ? t0 + MORNING.length * rep : 0), bed = L.sleepOn(d, S);
      let t = Math.max(start, st.lastMe || 0, st.lastAsk || 0) + gap;
      for (let i = 0; i < 30 && t < bed && t <= until; i++, t += gap) {
        const w = L.dndWindow(t, S);
        if (w) {  // teaching: stay quiet, and ask once if the quiet time runs out
          if (w[1] > from && w[1] <= until && w[1] < bed) out.push({ id: 'teach:' + w[1], t: w[1], kind: 'teachcheck', text: `Are you home yet? You've been gone ${L.dur(w[1] - w[0])}. Text me when you're back!`, quick: ["I'm home", 'Still teaching'] });
          t = w[1];
          continue;
        }
        if (t > from) {
          const left = leftToday(items, S, t);
          out.push({ id: 'ask:' + t, t, kind: 'checkin', text: pick(CHECKIN, t)(clock12(t, tz), n) + (left.length ? ` Still waiting: ${listText(left.slice(0, 3))}.` : ''), quick: askChips(S) });
        }
      }
    }
    if (st.lastAsk && (st.lastMe || 0) < st.lastAsk && st.nudged !== st.lastAsk) {
      const t = st.lastAsk + 15 * MIN;
      if (t > from && t <= until && !quiet(t)) out.push({ id: 'nudge:' + t, t, kind: 'nudge', text: pick(['Helloooo? You didn\'t answer me! What are you doing?', 'Ignoring me?! That means scrolling. Tell me what you\'re doing!'], t), quick: askChips(S) });
    }
  }
  const seen = new Set();
  return out.filter(m => !seen.has(m.id) && seen.add(m.id)).sort((a, b) => a.t - b.t);
}

/** What Nagu remembers after sending one of his messages. */
export function afterBot(st, m) {
  st = { ...(st || {}) };
  if (m.kind === 'checkin') st.lastAsk = m.t;
  if (m.kind === 'nudge') st.nudged = st.lastAsk;
  st.botUpTo = Math.max(st.botUpTo || 0, m.t);
  return st;
}

/** What Nagu remembers after you write. */
export function afterMe(st, r, now, S) {
  st = { ...(st || {}), lastMe: now };
  if (r.intent === 'morning') { st.gmDay = L.dayKey(now, S.tz); st.gmAt = now; }
  return st;
}

// ---------- "Your days": what you did each hour ----------
/** msgs: chat messages {t, who, kind, cat}. Each answer counts until the next one, or an hour (teaching: until home). */
export function dayReport(msgs, S, dayMs, now = Date.now()) {
  const tz = S.tz, k = L.dayKey(dayMs, tz), d = L.dayStart(dayMs, tz) + 12 * HOUR;
  const mine = msgs.filter(m => m.who === 'me').sort((a, b) => a.t - b.t);
  const gm = mine.find(m => m.kind === 'morning' && L.dayKey(m.t, tz) === k);
  const start = gm ? gm.t : L.wakeOn(d, S);
  const nextGm = mine.find(m => m.kind === 'morning' && m.t > start + HOUR && L.dayKey(m.t, tz) !== k);  // the next day began early
  const end = Math.min(L.sleepOn(d, S), now, nextGm ? nextGm.t : Infinity);
  const spans = [];
  for (let i = 0; i < mine.length; i++) {
    const m = mine[i];
    if (!m.cat || m.t > end || m.t < start - 6 * HOUR) continue;
    const next = mine.slice(i + 1).find(x => x.cat || ['home', 'night', 'morning'].includes(x.kind));
    const stop = Math.min(next ? next.t : Infinity, m.t + (m.cat === 'teach' ? 6 * HOUR : HOUR), end);
    spans.push([m.t, stop, m.cat]);
  }
  const slots = [], hours = {};
  for (let t = start; t + 15 * MIN <= end && slots.length < 24; t += HOUR) {
    const mins = {};
    for (const [a, b, c] of spans) { const o = Math.min(b, t + HOUR) - Math.max(a, t); if (o > 0) mins[c] = (mins[c] || 0) + o; }
    const best = Object.entries(mins).sort((x, y) => y[1] - x[1])[0];
    const cat = best && best[1] >= 15 * MIN ? best[0] : 'none';
    slots.push({ t, cat });
    hours[cat] = (hours[cat] || 0) + 1;
  }
  const asked = msgs.filter(m => m.who === 'nagu' && (m.kind === 'checkin' || m.kind === 'nudge') && L.dayKey(m.t, tz) === k);
  const answered = asked.filter(a => a.kind === 'checkin' && mine.some(m => m.t > a.t && m.t <= a.t + 30 * MIN)).length;
  return { k, wake: gm ? gm.t : 0, start, end, slots, hours, asked: asked.filter(a => a.kind === 'checkin').length, answered };
}
