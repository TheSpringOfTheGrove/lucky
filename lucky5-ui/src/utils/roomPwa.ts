const ROOM_PWA_START_URL_KEY = 'lucky5-room-pwa-start-url'
const ROOM_PWA_MANIFEST_ID = 'lucky5-room-pwa-manifest'
const ROOM_PWA_THEME_ID = 'lucky5-room-pwa-theme'
const ROOM_PWA_LAUNCH_PATH = '/pwa-launch'
const PUBLIC_ROOM_PATH_PATTERN = /^\/(?:room(?:\/[^/?#]+)?|[gpr]\/[^/?#]+)$/

const readStorage = (key: string) => {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

const writeStorage = (key: string, value: string) => {
  try {
    localStorage.setItem(key, value)
  } catch {
    // Storage restrictions must never prevent the public room from loading.
  }
}

const currentRoomStartUrl = () => `${window.location.pathname}${window.location.search}`

const isPublicRoomPath = (path: string) => PUBLIC_ROOM_PATH_PATTERN.test(path)

const ensureRoomManifest = () => {
  if (!document.getElementById(ROOM_PWA_MANIFEST_ID)) {
    const manifest = document.createElement('link')
    manifest.id = ROOM_PWA_MANIFEST_ID
    manifest.rel = 'manifest'
    manifest.href = '/room.webmanifest'
    document.head.appendChild(manifest)
  }
  if (!document.getElementById(ROOM_PWA_THEME_ID)) {
    const theme = document.createElement('meta')
    theme.id = ROOM_PWA_THEME_ID
    theme.name = 'theme-color'
    theme.content = '#f5f5f7'
    document.head.appendChild(theme)
  }
}

const rememberCurrentRoom = () => {
  if (isPublicRoomPath(window.location.pathname)) {
    writeStorage(ROOM_PWA_START_URL_KEY, currentRoomStartUrl())
  }
}

const savedRoomStartUrl = () => {
  const saved = readStorage(ROOM_PWA_START_URL_KEY)
  if (!saved) return '/'
  try {
    const target = new URL(saved, window.location.origin)
    if (target.origin !== window.location.origin || !isPublicRoomPath(target.pathname)) return '/'
    return `${target.pathname}${target.search}`
  } catch {
    return '/'
  }
}

export const redirectRoomPwaLaunch = () => {
  if (window.location.pathname !== ROOM_PWA_LAUNCH_PATH) return false
  window.location.replace(savedRoomStartUrl())
  return true
}

export const setupRoomPwa = () => {
  rememberCurrentRoom()
  ensureRoomManifest()

  if ('serviceWorker' in navigator && window.isSecureContext) {
    void navigator.serviceWorker.register('/room-sw.js', { scope: '/' }).catch(() => {
      // PWA enhancement must never prevent the public room from loading.
    })
  }
}
