self.addEventListener('push', (event) => {
  if (!event.data) return
  event.waitUntil(showDrawNotification(event.data))
})

async function showDrawNotification(data) {
  const { period, result, url } = data.json()
  const target = new URL(url, self.location.origin)
  if (
    target.origin !== self.location.origin ||
    !/^\/[gp]\/[^/]+$/.test(target.pathname) ||
    !/^\d{8,20}$/.test(period) ||
    !/^\d{5}$/.test(result)
  ) return

  const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
  const roomVisible = windows.some((client) => {
    const room = new URL(client.url)
    return client.visibilityState === 'visible' &&
      room.pathname === target.pathname &&
      room.searchParams.get('tenantId') === target.searchParams.get('tenantId')
  })
  await self.registration.showNotification('开奖提醒', {
    body: `第 ${period} 期已开奖，号码 ${result.split('').join(' ')}`,
    icon: '/favicon.ico',
    tag: `lucky5-draw-${period}`,
    silent: roomVisible ? true : undefined,
    data: { url: target.href }
  })
}

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  if (!event.notification.data?.url) return
  event.waitUntil(openRoom(event.notification.data.url))
})

async function openRoom(url) {
  const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
  const room = windows.find((client) => client.url === url)
  if (room) await room.focus()
  else await self.clients.openWindow(url)
}
