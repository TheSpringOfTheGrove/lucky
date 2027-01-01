import { onMounted, onBeforeUnmount, ref, watch, type Ref } from 'vue'
import { getRoomDrawPushKeyApi, updateRoomDrawPushApi, type RoomCredential } from '@/api/lottery/room'

export const useRoomDrawPush = (
  roomReady: Readonly<Ref<boolean>>,
  credential: Readonly<Ref<RoomCredential>>
) => {
  const subscribed = ref(false)
  const busy = ref(true)
  const available = ref(false)
  const notice = ref('')
  let registration: ServiceWorkerRegistration | undefined
  let publicKey = ''
  let loadSequence = 0
  let manifest: HTMLLinkElement | undefined

  const supportingBrowser = () =>
    window.isSecureContext &&
    'serviceWorker' in navigator &&
    'PushManager' in window &&
    'Notification' in window

  onMounted(() => {
    manifest = document.createElement('link')
    manifest.rel = 'manifest'
    manifest.href = '/room.webmanifest'
    document.head.append(manifest)
  })

  onBeforeUnmount(() => {
    loadSequence++
    manifest?.remove()
  })

  watch([roomReady, credential], async ([ready, room]) => {
    const sequence = ++loadSequence
    subscribed.value = false
    available.value = false
    busy.value = ready
    notice.value = ''
    if (!ready) return
    try {
      if (!supportingBrowser()) {
        notice.value = window.isSecureContext
          ? 'iPhone 请将房间添加到主屏幕，再打开并开启通知'
          : '后台通知需要通过 HTTPS 打开房间'
        return
      }
      publicKey ||= await getRoomDrawPushKeyApi()
      if (!publicKey) {
        notice.value = '后台开奖通知尚未启用'
        return
      }
      if (!registration) {
        await navigator.serviceWorker.register('/room-push-sw.js')
        registration = await navigator.serviceWorker.ready
      }
      const subscription = await registration.pushManager.getSubscription()
      const enabled = subscription ? await updateRoomDrawPushApi('status', room, subscription) : false
      if (sequence !== loadSequence) return
      subscribed.value = enabled
      available.value = true
    } catch {
      if (sequence === loadSequence) notice.value = '加载后台开奖通知失败，请刷新后重试'
    } finally {
      if (sequence === loadSequence) busy.value = false
    }
  })

  const setSubscribed = async (enabled: boolean) => {
    if (!registration || busy.value || !available.value) return
    const sequence = loadSequence
    const room = credential.value
    busy.value = true
    notice.value = ''
    try {
      if (enabled) {
        // Subscribe in the user's click so iOS and Android can ask for notification permission.
        const subscription = await registration.pushManager.subscribe({
          userVisibleOnly: true,
          applicationServerKey: publicKey
        })
        await updateRoomDrawPushApi('subscribe', room, subscription)
      } else {
        const subscription = await registration.pushManager.getSubscription()
        if (subscription) await updateRoomDrawPushApi('unsubscribe', room, subscription)
      }
      if (sequence === loadSequence) subscribed.value = enabled
    } catch {
      if (sequence !== loadSequence) return
      notice.value =
        Notification.permission === 'denied'
          ? '请在手机设置中允许通知，再回到房间开启'
          : '更新后台开奖通知失败，请重试'
    } finally {
      if (sequence === loadSequence) busy.value = false
    }
  }

  return { subscribed, busy, available, notice, setSubscribed }
}
