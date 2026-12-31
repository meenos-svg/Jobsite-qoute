// Keeps the clock-in page on the phone so it opens with no signal. The newest copy is used whenever there's signal.
const CACHE = 'jobsite-clock-2';
const FIREBASE = 'https://www.gstatic.com/firebasejs/10.14.1/';
const PAGE = ['./', 'clock.css', 'clock.js', 'places.js', 'photos.js', 'install.js', 'manifest.webmanifest', 'icon-180.png', 'icon-192.png',
  '../js/config.js', '../js/edit.js', '../js/calc.js', '../js/hours.js'].map((f) => new URL(f, self.registration.scope).href);
// These never change: the version is in the address
const LIBRARY = ['firebase-app.js', 'firebase-auth.js', 'firebase-firestore.js', 'firebase-storage.js'].map((f) => FIREBASE + f);

self.addEventListener('install', (e) => {
  self.skipWaiting();
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll([...PAGE, ...LIBRARY])));
});

self.addEventListener('activate', (e) => e.waitUntil((async () => {
  for (const k of await caches.keys()) if (k.startsWith('jobsite-clock-') && k !== CACHE) await caches.delete(k);
  await self.clients.claim();
})()));

async function newest(request, url) {
  const cache = await caches.open(CACHE);
  const kept = await cache.match(url);
  try {
    // One bar of signal shouldn't hold up clocking in
    const res = await fetch(request, kept ? { signal: AbortSignal.timeout(4000) } : {});
    if (res.ok) await cache.put(url, res.clone());
    return res.ok || !kept ? res : kept;
  } catch (err) {
    if (kept) return kept;
    throw err;
  }
}

self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET') return;
  const url = e.request.mode === 'navigate' ? PAGE[0] : e.request.url;
  if (LIBRARY.includes(url)) e.respondWith(caches.match(url).then((r) => r || fetch(e.request)));
  else if (PAGE.includes(url)) e.respondWith(newest(e.request, url));
});
