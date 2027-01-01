import { onMounted, onBeforeUnmount, watch, type Ref } from 'vue'
import {
  getRoomDrawPushKeyApi,
  updateRoomDrawPushApi,
  type RoomCredential
} from '@/api/lottery/room'

export const useRoomDrawPush = (
  roomReady: Readonly<Ref<boolean>>,
  credential: Readonly<Ref<RoomCredential>>,
  enabled: Readonly<Ref<boolean>>
) => {
  let registration: ServiceWorkerRegistration | undefined
  let manager: PushManager | undefined
  let publicKey = ''
  let loadSequence = 0
  let preferenceSequence = 0
  let pendingUpdate = Promise.resolve()
  let manifest: HTMLLinkElement | undefined

  const needsHomeScreen = () => {
    const isAppleMobile =
      /iPhone|iPad|iPod/i.test(navigator.userAgent) ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
    return (
      isAppleMobile &&
      !(navigator as Navigator & { standalone?: boolean }).standalone &&
      !window.matchMedia('(display-mode: standalone)').matches
    )
  }

  const pushOptions = () => ({ userVisibleOnly: true, applicationServerKey: publicKey })

  const syncSubscription = (
    sequence: number,
    room: RoomCredential,
    requested?: PushSubscription
  ) => {
    // Serialize writes so a quick uncheck following subscribe always removes the room subscription.
    pendingUpdate = pendingUpdate
      .then(async () => {
        if (sequence !== preferenceSequence || !manager) return
        const pushManager = manager
        const turnOn = enabled.value
        let subscription = requested ?? (await pushManager.getSubscription())
        if (sequence !== preferenceSequence) return

        if (!turnOn) {
          if (subscription) await updateRoomDrawPushApi('unsubscribe', room, subscription)
          return
        }

        if (!subscription) {
          const permission =
            typeof pushManager.permissionState === 'function'
              ? await pushManager.permissionState(pushOptions())
              : window.Notification?.permission
          if (sequence !== preferenceSequence || permission !== 'granted') return
          // On page load only restore a browser permission the player has already granted.
          subscription = await pushManager.subscribe(pushOptions())
          if (sequence !== preferenceSequence) return
        }
        // Keep the activation time of an existing room subscription.
        const subscribed = await updateRoomDrawPushApi('status', room, subscription)
        if (!subscribed && sequence === preferenceSequence) {
          await updateRoomDrawPushApi('subscribe', room, subscription)
        }
      })
      .catch(() => undefined)
  }

  onMounted(() => {
    manifest = document.createElement('link')
    manifest.rel = 'manifest'
    manifest.href = '/room.webmanifest'
    document.head.append(manifest)
  })

  onBeforeUnmount(() => {
    loadSequence++
    preferenceSequence++
    manifest?.remove()
  })

  watch([roomReady, credential], async ([ready, room]) => {
    const sequence = ++loadSequence
    preferenceSequence++
    manager = undefined
    if (!ready || !window.isSecureContext || !('serviceWorker' in navigator)) return
    try {
      publicKey ||= await getRoomDrawPushKeyApi()
      if (!publicKey) return
      if (!registration) {
        const script = '/room-push-sw.js'
        const existing = await navigator.serviceWorker.getRegistration()
        if (existing?.active?.scriptURL === new URL(script, window.location.origin).href) {
          registration = existing
        } else {
          const installed = await navigator.serviceWorker.register(script)
          registration = installed.active ? installed : await navigator.serviceWorker.ready
        }
      }
      const pushManager = registration.pushManager
      if (
        typeof pushManager?.subscribe !== 'function' ||
        typeof pushManager.getSubscription !== 'function'
      )
        return
      if (sequence !== loadSequence) return
      manager = pushManager
      syncSubscription(preferenceSequence, room)
    } catch {
      // A push setup failure does not affect the foreground draw sound.
    }
  })

  const updatePushPreference = (turnOn: boolean) => {
    const sequence = ++preferenceSequence
    const room = credential.value
    if (!manager) {
      if (
        turnOn &&
        window.isSecureContext &&
        'PushManager' in window &&
        window.Notification?.permission === 'default' &&
        typeof window.Notification.requestPermission === 'function' &&
        !needsHomeScreen()
      ) {
        // Keep authorization in the checkbox gesture even when startup is still loading.
        void Notification.requestPermission().then(
          () => syncSubscription(sequence, room),
          () => undefined
        )
      }
      return
    }
    if (!turnOn) {
      syncSubscription(sequence, room)
      return
    }
    // Subscribe in the checkbox gesture so the browser can present its permission prompt.
    void manager.subscribe(pushOptions()).then(
      (subscription) => syncSubscription(sequence, room, subscription),
      () => undefined
    )
  }

  return { updatePushPreference }
}
