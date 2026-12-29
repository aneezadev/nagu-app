// Nagu service worker: shows reminders pushed by the server, even when the app is closed.
self.addEventListener('install', () => self.skipWaiting());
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
    requireInteraction: (d.level || 0) >= 1, vibrate: [400, 150, 400, 150, 400], data: d, timestamp: Date.now(),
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
    if (c) { c.postMessage({ type: 'open', id: d.id }); return c.focus(); }
    return self.clients.openWindow('/' + (d.id ? '?nag=' + encodeURIComponent(d.id) : ''));
  }));
});
