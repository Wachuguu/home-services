// Keeps the app's own files so that it opens without a connection.
// It never touches /api: old jobs or prices must not look like new ones.
// scripts/build-web.sh fills in the version and the list of files.
// A new version waits until every open window is closed, so nobody is interrupted mid-booking.
const VERSION = '__VERSION__';
const FILES = [/*__FILES__*/];
const CACHE = 'app-' + VERSION;

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(FILES)));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(caches.keys().then((names) =>
    Promise.all(names.filter((n) => n.startsWith('app-') && n !== CACHE).map((n) => caches.delete(n)))));
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/api')) return;
  const wanted = event.request.mode === 'navigate' ? './' : event.request;
  event.respondWith(caches.open(CACHE).then(async (cache) =>
    (await cache.match(wanted, { ignoreSearch: true })) || fetch(event.request)));
});
