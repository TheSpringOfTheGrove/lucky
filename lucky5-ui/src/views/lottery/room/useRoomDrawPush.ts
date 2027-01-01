import { onMounted, onBeforeUnmount, ref, watch, type Ref } from 'vue'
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
  const notice = ref('')
  let registration: ServiceWorkerRegistration | undefined
  let manager: PushManager | undefined
  let publicKey = ''
  let unavailableReason = ''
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

  const unsupportedNotice = () =>
    needsHomeScreen()
      ? 'iPhone 或 iPad 请将房间添加到主屏幕，再打开并开启通知'
      : '当前浏览器不支持后台开奖通知，请换用支持网页推送的浏览器'

  const pushOptions = () => ({ userVisibleOnly: true, applicationServerKey: publicKey })

  const updateNotice = (sequence: number, message: string) => {
    if (sequence === preferenceSequence) notice.value = message
  }

  const updateFailed = (sequence: number, turnOn: boolean) => {
    if (turnOn && needsHomeScreen()) updateNotice(sequence, unsupportedNotice())
    else if (turnOn && window.Notification?.permission === 'denied') {
      updateNotice(sequence, '请在浏览器和手机设置中允许通知，再开启开奖提示音')
    } else {
      updateNotice(
        sequence,
        turnOn ? '开启后台通知失败，请重新勾选重试' : '关闭后台通知失败，请刷新后重试'
      )
    }
  }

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
          if (sequence !== preferenceSequence) return
          if (permission !== 'granted') {
            if (permission === 'denied') updateFailed(sequence, true)
            else updateNotice(sequence, '重新勾选开奖提示音并允许通知，即可开启后台提醒')
            return
          }
          // On page load only restore a browser permission the player has already granted.
          subscription = await pushManager.subscribe(pushOptions())
          if (sequence !== preferenceSequence) return
        }
        // Keep the activation time of an existing room subscription.
        const subscribed = await updateRoomDrawPushApi('status', room, subscription)
        if (!subscribed && sequence === preferenceSequence) {
          await updateRoomDrawPushApi('subscribe', room, subscription)
        }
        updateNotice(sequence, '')
      })
      .catch(() => updateFailed(sequence, enabled.value))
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
    notice.value = ''
    unavailableReason = ''
    manager = undefined
    if (!ready) return

    const unavailable = (message: string) => {
      if (sequence !== loadSequence) return
      unavailableReason = message
      if (enabled.value) notice.value = message
    }
    try {
      if (!window.isSecureContext) {
        unavailable('后台通知需要通过 HTTPS 打开房间')
        return
      }
      if (!('serviceWorker' in navigator)) {
        unavailable(unsupportedNotice())
        return
      }
      publicKey ||= await getRoomDrawPushKeyApi()
      if (!publicKey) {
        unavailable('后台开奖通知尚未启用')
        return
      }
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
      ) {
        unavailable(unsupportedNotice())
        return
      }
      if (sequence !== loadSequence) return
      manager = pushManager
      syncSubscription(preferenceSequence, room)
    } catch {
      unavailable(needsHomeScreen() ? unsupportedNotice() : '加载后台开奖通知失败，请刷新后重试')
    }
  })

  const updatePushPreference = (turnOn: boolean) => {
    const sequence = ++preferenceSequence
    const room = credential.value
    notice.value = ''
    if (!manager) {
      if (turnOn && unavailableReason) notice.value = unavailableReason
      else if (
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
          () => updateFailed(sequence, true)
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
      () => updateFailed(sequence, true)
    )
  }

  return { notice, updatePushPreference }
}
