const CACHE_VERSION = 'lucky5-room-network-only-v1'

self.addEventListener('install', () => self.skipWaiting())

self.addEventListener('activate', (event) => {
  event.waitUntil(
    Promise.all([
      self.clients.claim(),
      caches.keys().then((keys) =>
        Promise.all(keys.filter((key) => key.startsWith('lucky5-room-') && key !== CACHE_VERSION).map((key) => caches.delete(key)))
      )
    ])
  )
})

// Keep deployments immediate: the room service worker never serves stale application files.
self.addEventListener('fetch', (event) => {
  if (event.request.method !== 'GET') return
  const url = new URL(event.request.url)
  if (url.origin !== self.location.origin) return
  event.respondWith(fetch(event.request))
})
