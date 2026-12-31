/*
 * PlayerManager-Free service worker.
 *
 * Network-first for everything: the panel is a live view of a running server,
 * so a cached response must never win while the server is reachable. The
 * cache is only a fallback for when the panel server is briefly unreachable
 * (restarts, updates), and old caches are pruned on activate.
 */
'use strict';

const CACHE_NAME = 'pm-free-shell-v1';
const SHELL_ASSETS = [
  '/overview',
  '/assets/css/app.css',
  '/assets/js/main.js',
  '/assets/favicon.svg',
  '/assets/fonts/inter-latin-wght-normal.woff2',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
      caches.open(CACHE_NAME)
          .then((cache) => cache.addAll(SHELL_ASSETS).catch(() => undefined))
          .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
      caches.keys()
          .then((keys) => Promise.all(
              keys.filter((key) => key !== CACHE_NAME).map((key) => caches.delete(key))))
          .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') {
    return;
  }
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) {
    return;
  }
  // API calls, SSE streams and the skin endpoint are always live.
  if (url.pathname.startsWith('/api/')) {
    return;
  }
  event.respondWith(
      fetch(request)
          .then((response) => {
            const copy = response.clone();
            caches.open(CACHE_NAME).then((cache) => cache.put(request, copy)).catch(() => undefined);
            return response;
          })
          .catch(() => caches.match(request).then((cached) => cached || caches.match('/overview')))
  );
});