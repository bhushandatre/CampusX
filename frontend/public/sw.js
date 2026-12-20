// CampusX service worker: shows Web Push messages as phone/desktop notifications and opens the right
// screen when one is tapped. The server encrypts each message for this browser (RFC 8291).
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()))

self.addEventListener('push', (event) => {
  let data = { title: 'CampusX', body: 'You have a new alert', url: '/alerts' }
  try {
    data = { ...data, ...event.data.json() }
  } catch (e) {
    /* not JSON: keep the default text */
  }
  event.waitUntil(self.registration.showNotification(data.title, {
    body: data.body,
    icon: '/icon.svg',
    badge: '/icon.svg',
    data: { url: data.url },
    tag: data.url,          // a newer alert about the same post replaces the older one
  }))
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const url = (event.notification.data && event.notification.data.url) || '/'
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    for (const w of windows) {
      if ('focus' in w) {
        await w.navigate(url).catch(() => {})
        return w.focus()
      }
    }
    return self.clients.openWindow(url)
  })())
})
