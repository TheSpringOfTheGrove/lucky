<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getPendingAmountReviewNoticesApi } from '@/api/lottery'
import { useUserStore } from '@/store/modules/user'
import {
  amountReviewNoticeTypes,
  recentSeenAmountReviewIds,
  unseenAmountReviewNotices,
  type AmountReviewNotice,
  type AmountReviewNoticeType
} from '@/utils/amountReviewNotices'
import {
  playAmountReviewAlert,
  unlockAmountReviewAlertAudio,
  vibrateForAmountReview
} from '@/utils/amountReviewAlert'

defineOptions({ name: 'AmountReviewNotifier' })

const POLL_INTERVAL = 5_000
const userStore = useUserStore()
const canManageAmountReviews = computed(
  () =>
    userStore.getPermissions.has('*:*:*') ||
    userStore.getPermissions.has('lottery:amount:manage')
)
const storageKey = computed(
  () => `lucky5.amount-review-notices.seen.${userStore.getUser.id || 'unknown'}`
)

const seenIds = new Set<string>()
const blockedAlertTypes = new Set<AmountReviewNoticeType>()
const soundBlocked = ref(false)
let initialized = false
let checking = false
let timer: ReturnType<typeof setInterval> | undefined

const restoreSeenIds = () => {
  let stored: string | null
  try {
    stored = localStorage.getItem(storageKey.value)
  } catch {
    return false
  }
  if (stored === null) return false
  try {
    const ids = JSON.parse(stored)
    if (!Array.isArray(ids)) return false
    ids.forEach((id) => seenIds.add(String(id)))
    return true
  } catch {
    return false
  }
}

const persistSeenIds = () => {
  const ids = recentSeenAmountReviewIds(seenIds)
  seenIds.clear()
  ids.forEach((id) => seenIds.add(id))
  try {
    localStorage.setItem(storageKey.value, JSON.stringify(ids))
  } catch {
    // 隐私模式禁用存储时仍保留当前页面内的去重集合。
  }
}

const alertForType = async (type: AmountReviewNoticeType) => {
  vibrateForAmountReview(type)
  try {
    await playAmountReviewAlert(type)
    blockedAlertTypes.delete(type)
    soundBlocked.value = blockedAlertTypes.size > 0
  } catch {
    // 手机浏览器可能在首次操作前禁止自动播放，保留提醒并在下一次点击页面时补播。
    blockedAlertTypes.add(type)
    soundBlocked.value = true
  }
}

const flushBlockedAlerts = async () => {
  const unlocked = await unlockAmountReviewAlertAudio()
  if (!unlocked || !blockedAlertTypes.size) return
  const types = [...blockedAlertTypes]
  blockedAlertTypes.clear()
  for (const type of types) await alertForType(type)
  soundBlocked.value = blockedAlertTypes.size > 0
}

const checkPendingReviews = async () => {
  if (!canManageAmountReviews.value || checking) return
  checking = true
  try {
    const notices = ((await getPendingAmountReviewNoticesApi()) as AmountReviewNotice[]).map(
      (notice) => ({ ...notice, id: String(notice.id) })
    )
    if (!initialized) {
      restoreSeenIds()
      initialized = true
    }

    const newNotices = unseenAmountReviewNotices(notices, seenIds)
    if (!newNotices.length) return
    newNotices.forEach((notice) => seenIds.add(notice.id))
    persistSeenIds()
    for (const type of amountReviewNoticeTypes(newNotices)) await alertForType(type)
  } catch {
    // 静默等待下一轮，后台提醒轮询失败不能影响当前页面。
  } finally {
    checking = false
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', flushBlockedAlerts)
  void checkPendingReviews()
  timer = setInterval(() => void checkPendingReviews(), POLL_INTERVAL)
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  document.removeEventListener('pointerdown', flushBlockedAlerts)
  navigator.vibrate?.(0)
})
</script>

<template>
  <button
    v-if="soundBlocked"
    class="amount-review-sound-enable"
    type="button"
    @pointerdown.stop="flushBlockedAlerts"
  >
    点击开启审核提示音
  </button>
</template>

<style scoped>
.amount-review-sound-enable {
  position: fixed;
  right: 18px;
  bottom: 18px;
  z-index: 5000;
  padding: 9px 14px;
  color: #fff;
  cursor: pointer;
  background: #e6a23c;
  border: 0;
  border-radius: 4px;
  box-shadow: 0 4px 12px rgb(0 0 0 / 20%);
}
</style>
