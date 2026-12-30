// Nagu service worker: shows reminders pushed by the server, even when the app is closed.
// Keep a copy of the app itself, so it still opens without internet (the newest copy wins when online).
const CACHE = 'nagu-shell-v3';
const SHELL = ['/', '/style.css', '/app.js', '/logic.js', '/chat.js', '/face.js', '/manifest.webmanifest', '/icon-192.png', '/apple-touch-icon.png'];
self.addEventListener('install', e => { self.skipWaiting(); e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).catch(() => { })); });
self.addEventListener('fetch', e => {
  const r = e.request, u = new URL(r.url);
  if (r.method !== 'GET' || u.origin !== self.location.origin || u.pathname.startsWith('/api/')) return;
  e.respondWith(fetch(r).then(res => { if (res.ok) { const copy = res.clone(); caches.open(CACHE).then(c => c.put(r, copy)); } return res; })
    .catch(() => caches.match(r, { ignoreSearch: true }).then(m => m || caches.match('/'))));
});
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));

const token = () => new Promise(res => {
  const r = indexedDB.open('nagu', 1);
  r.onupgradeneeded = () => r.result.createObjectStore('kv');
  r.onsuccess = () => { const g = r.result.transaction('kv').objectStore('kv').get('token'); g.onsuccess = () => res(g.result || ''); g.onerror = () => res(''); };
  r.onerror = () => res('');
});
const tell = msg => self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(cs => cs.forEach(c => c.postMessage(msg)));

self.addEventListener('push', e => {
  let d = {};
  try { d = e.data.json(); } catch (err) { d = { title: 'Nagu', body: e.data ? e.data.text() : '' }; }
  const opts = {
    body: d.body || '', tag: d.tag || 'nagu', renotify: true, icon: '/icon-192.png', badge: '/icon-192.png',
    requireInteraction: !d.chat && (d.level || 0) >= 1, vibrate: d.chat ? [200, 100, 200] : [400, 150, 400, 150, 400], data: d, timestamp: Date.now(),
  };
  if (d.id) opts.actions = [{ action: 'done', title: 'I did it!' }, { action: 'later', title: 'Not yet (' + (d.every || 7) + ' min)' }];
  e.waitUntil(self.registration.showNotification(d.title || 'Nagu', opts).then(() => tell({ type: 'push', data: d })));
});

self.addEventListener('notificationclick', e => {
  e.notification.close();
  const d = e.notification.data || {};
  if ((e.action === 'done' || e.action === 'later') && d.id) {
    e.waitUntil(token().then(t => fetch('/api/act', { method: 'POST', headers: { authorization: 'Bearer ' + t, 'content-type': 'application/json' }, body: JSON.stringify({ id: d.id, act: e.action }) })).then(() => tell({ type: 'sync' })).catch(() => {}));
    return;
  }
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(cs => {
    const c = cs[0];
    if (c) { c.postMessage(d.chat ? { type: 'chat' } : { type: 'open', id: d.id }); return c.focus(); }
    return self.clients.openWindow(d.chat ? '/#chat' : '/' + (d.id ? '?nag=' + encodeURIComponent(d.id) : ''));
  }));
});
