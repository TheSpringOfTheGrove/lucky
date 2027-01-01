<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import dayjs from 'dayjs'
import {
  cancelRoomOrderApi,
  getRoomBetRepliesApi,
  getRoomDrawStateApi,
  getRoomMessageHistoryApi,
  getRoomSessionApi,
  sendRoomMessageApi,
  type RoomAmountRecord,
  type RoomCredential,
  type RoomDraw,
  type RoomOrder,
  type RoomSession
} from '@/api/lottery/room'
import ScratchCard from './components/ScratchCard.vue'
import QuickPickDialog from './components/QuickPickDialog.vue'
import {
  cancelFailureText,
  payoutReceiptParts,
  resolveDragonTiger,
  roomAmountRecordPresentation,
  roomReplyTemplates,
  transferPendingReply
} from './replyTemplates'
import { lotteryPlayerAvatarSrc } from '../utils/playerAvatar'
import { receiptAction as parseReceiptAction, receiptText } from '../utils/receipt'
import CancelSuccessReceipt from '../messages/CancelSuccessReceipt.vue'
import logo from '@/assets/imgs/logo.png'
import robotAvatar from '@/assets/lottery/robot-avatar.png'
import scratchButton from '@/assets/lottery/scratch-button.jpg'
import { useRoomChatViewport } from './useRoomChatViewport'
import { setupRoomPwa } from '@/utils/roomPwa'

type ChatKind = 'member' | 'other' | 'robot'
type ChatType = 'text' | 'order' | 'amount' | 'draw' | 'payout'
type IssueSequenceRole =
  | 'CLOSED'
  | 'OPEN'
  | 'PERIOD_SUMMARY'
  | 'SETTLEMENT'
  | 'PAYOUT_SUMMARY'
  | 'DRAW'
  | 'DAILY_CLOSING_GREETING'

const SCRATCH_COUNTDOWN_COMPENSATION_SECONDS = 5
const SCRATCH_PERIOD_SECONDS = 300

interface ChatItem {
  id: string
  kind: ChatKind
  type: ChatType
  content: string
  createdAt: string
  displayTimeAt: string
  serverMessageId?: number
  serverMessagePart?: number
  sourceCreatedAt?: string
  senderName?: string
  avatar?: number
  order?: RoomOrder
  drawImage?: string
  cancelOrderId?: string
  cancelPeriod?: string
  receiptAction?: 'cancelable' | 'canceled'
  amountRecord?: RoomAmountRecord
  draw?: RoomDraw
  showTime?: boolean
  issuePeriod?: string
  issueSequenceRole?: IssueSequenceRole
}

const compareIssuePeriods = (left: string, right: string) =>
  left.localeCompare(right, undefined, { numeric: true })

const compareChatChronology = (left: ChatItem, right: ChatItem) => {
  const leftTime = dayjs(left.sourceCreatedAt || left.createdAt)
  const rightTime = dayjs(right.sourceCreatedAt || right.createdAt)
  const timeDifference =
    (leftTime.isValid() ? leftTime.valueOf() : 0) - (rightTime.isValid() ? rightTime.valueOf() : 0)
  if (timeDifference) return timeDifference
  if (left.serverMessageId !== undefined && right.serverMessageId !== undefined) {
    const messageDifference = left.serverMessageId - right.serverMessageId
    if (messageDifference) return messageDifference
    const partDifference = (left.serverMessagePart || 0) - (right.serverMessagePart || 0)
    if (partDifference) return partDifference
  }
  return left.id.localeCompare(right.id)
}

const orderIssueSequenceMessages = (source: ChatItem[]) => {
  const ordered = [...source].sort(compareChatChronology)
  // Keep each completed draw together around the next period boundary:
  // settlement -> payout summary -> draw text -> draw image -> next OPEN.
  // The relationship comes from adjacent periods, not millisecond timestamp adjustments.
  const periodSequence = [
    ...new Set(
      ordered.map((item) => item.issuePeriod).filter((period): period is string => Boolean(period))
    )
  ].sort(compareIssuePeriods)
  const openByPeriod = new Map(
    ordered
      .filter((item) => item.issueSequenceRole === 'OPEN' && item.issuePeriod)
      .map((item) => [item.issuePeriod as string, item])
  )
  const settlementByPeriod = new Map<string, ChatItem[]>()
  const drawByPeriod = new Map<string, ChatItem[]>()
  for (const item of ordered) {
    if (item.issuePeriod && item.issueSequenceRole === 'DRAW') {
      const periodMessages = drawByPeriod.get(item.issuePeriod) || []
      periodMessages.push(item)
      drawByPeriod.set(item.issuePeriod, periodMessages)
      continue
    }
    if (
      !item.issuePeriod ||
      !['SETTLEMENT', 'PAYOUT_SUMMARY'].includes(item.issueSequenceRole || '')
    ) {
      continue
    }
    const periodMessages = settlementByPeriod.get(item.issuePeriod) || []
    periodMessages.push(item)
    settlementByPeriod.set(item.issuePeriod, periodMessages)
  }

  const baseIndex = new Map(ordered.map((item, index) => [item.id, index]))
  const movedIds = new Set<string>()
  const beforeOpen = new Map<string, ChatItem[]>()
  for (const period of new Set([...drawByPeriod.keys(), ...settlementByPeriod.keys()])) {
    const periodIndex = periodSequence.indexOf(period)
    const nextPeriod = periodIndex >= 0 ? periodSequence[periodIndex + 1] : undefined
    const nextOpen = nextPeriod ? openByPeriod.get(nextPeriod) : undefined
    if (!nextOpen) continue

    const settlementMessages = settlementByPeriod.get(period) || []
    const drawMessages = drawByPeriod.get(period) || []
    const periodCompletionMessages = [...settlementMessages, ...drawMessages]
    const insertions = beforeOpen.get(nextOpen.id) || []
    insertions.push(...periodCompletionMessages)
    beforeOpen.set(nextOpen.id, insertions)
    periodCompletionMessages.forEach((item) => movedIds.add(item.id))
  }

  const issueRoleRank: Partial<Record<IssueSequenceRole, number>> = {
    SETTLEMENT: 0,
    PAYOUT_SUMMARY: 1,
    DRAW: 2
  }
  for (const insertions of beforeOpen.values()) {
    insertions.sort((left, right) => {
      const periodDifference = compareIssuePeriods(left.issuePeriod || '', right.issuePeriod || '')
      if (periodDifference) return periodDifference
      const roleDifference =
        (issueRoleRank[left.issueSequenceRole || 'SETTLEMENT'] || 0) -
        (issueRoleRank[right.issueSequenceRole || 'SETTLEMENT'] || 0)
      return roleDifference || (baseIndex.get(left.id) || 0) - (baseIndex.get(right.id) || 0)
    })
  }

  return ordered.flatMap((item) => {
    if (movedIds.has(item.id)) return []
    return [...(beforeOpen.get(item.id) || []), item]
  })
}

const route = useRoute()
const session = ref<RoomSession | null>(null)
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const composer = ref('')
const chatRef = ref<HTMLElement>()
const chatContentRef = ref<HTMLElement>()
const composerRef = ref<HTMLTextAreaElement>()
const composerFormRef = ref<HTMLFormElement>()
const composerPanelRef = ref<HTMLElement>()
const bottomPanel = ref<'keyboard' | 'commands' | ''>('')
const quickPickerVisible = ref(false)
const localMessages = ref<ChatItem[]>([])
const historicalMessages = ref<RoomSession['messages']>([])
const loadingOlderMessages = ref(false)
const hasOlderMessages = ref(true)
const recentCommands = computed(() => {
  const seen = new Set<string>()
  return [...(session.value?.messages || [])]
    .reverse()
    .filter((message) => message.own !== false && message.commandType !== 'SETTLEMENT')
    .map((message) => message.content.trim())
    .filter((content) => content && !seen.has(content) && (seen.add(content), true))
    .slice(0, 10)
})
// 乐观消息被服务端记录替换后，仍保留用户第一次点击发送时看到的时间。
// 服务端创建时间可能与浏览器时间相差一秒，不能因此让玩家气泡的时间跳变。
const playerSentAtOverrides = ref<Record<number, string>>({})
const betReplyFastPollUntilMs = ref(0)
const trackedBetMessageIds = ref<number[]>([])
const sessionStartedAt = ref(new Date().toISOString())
const autoFollowMessages = ref(true)
const {
  composerHeight,
  viewportHeight,
  viewportStyle,
  scrollToBottom,
  handleScroll: updateChatScroll,
  captureScrollAnchor: captureChatScrollAnchor,
  restoreScrollAnchor: restoreChatScrollAnchor
} = useRoomChatViewport(
  chatRef,
  chatContentRef,
  composerFormRef,
  autoFollowMessages,
  () => clearUnreadMessages()
)
const unreadMessageKeys = ref<string[]>([])
const scratchVisible = ref(false)
const scratchRemaining = ref(0)
const clockNowMs = ref(Date.now())
const authoritativeClockOffsetMs = ref(0)
const bettingCutoffAtMs = ref<number | null>(null)
const autoScratch = ref(localStorage.getItem('lucky5-auto-scratch') !== 'false')
const scratchLauncherTop = ref<number | null>(null)
const scratchLauncherDragging = ref(false)
let scratchLauncherDragActive = false
let scratchLauncherStartY = 0
let scratchLauncherStartTop = 0
let suppressScratchLauncherClick = false
const scratchLauncherStyle = computed(() =>
  scratchLauncherTop.value === null ? {} : { top: `${scratchLauncherTop.value}px` }
)
const uniqueId = () =>
  globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(16).slice(2)}`

const credential = computed<RoomCredential>(() => {
  const queryOpenId = typeof route.query.openId === 'string' ? route.query.openId : ''
  const shortOpenId = typeof route.params.openId === 'string' ? route.params.openId : ''
  const legacyFingerprint = typeof route.query.fp === 'string' ? route.query.fp : ''
  const queryRoomMode =
    route.query.roomMode === 'GROUP' || route.query.roomMode === 'PRIVATE'
      ? route.query.roomMode
      : undefined
  const roomMode = route.path.startsWith('/g/')
    ? 'GROUP'
    : route.path.startsWith('/p/')
      ? 'PRIVATE'
      : queryRoomMode
  return {
    tenantId: Number(route.query.tenantId || 1),
    uid: typeof route.query.uid === 'string' ? route.query.uid : undefined,
    openId: queryOpenId || shortOpenId || legacyFingerprint,
    fp: legacyFingerprint || undefined,
    roomMode
  }
})

const playerSentAtStorageKey = computed(
  () =>
    `lucky5-room-sent-at:${credential.value.tenantId}:${credential.value.openId}:${credential.value.roomMode || 'DEFAULT'}`
)
const restorePlayerSentAtOverrides = () => {
  try {
    const parsed = JSON.parse(sessionStorage.getItem(playerSentAtStorageKey.value) || '{}')
    playerSentAtOverrides.value = Object.fromEntries(
      Object.entries(parsed).filter(
        ([messageId, sentAt]) => Number.isFinite(Number(messageId)) && typeof sentAt === 'string'
      )
    ) as Record<number, string>
  } catch {
    playerSentAtOverrides.value = {}
  }
}
const rememberPlayerSentAt = (messageId: number, sentAt: string) => {
  const entries = Object.entries({ ...playerSentAtOverrides.value, [messageId]: sentAt }).slice(
    -120
  )
  playerSentAtOverrides.value = Object.fromEntries(entries)
  try {
    sessionStorage.setItem(
      playerSentAtStorageKey.value,
      JSON.stringify(playerSentAtOverrides.value)
    )
  } catch {
    // 不能写入会话存储时，当前页面仍保留首次发送时间。
  }
}

const orderById = computed(() =>
  Object.fromEntries((session.value?.orders || []).map((order) => [order.id, order]))
)
const resolvePendingDrawPeriod = (currentSession: RoomSession | null) => {
  if (!currentSession) return ''
  const latestDrawPeriod = currentSession.draws[0]?.period || ''
  const pendingPeriods = new Set(
    (currentSession.issueTransitions || [])
      .filter(
        (transition) =>
          transition.status === 'CLOSED' &&
          (!latestDrawPeriod || transition.period > latestDrawPeriod) &&
          (currentSession.issue.status !== 'OPEN' ||
            transition.period < currentSession.issue.currentPeriod)
      )
      .map((transition) => transition.period)
  )
  return [...pendingPeriods].sort((left, right) => left.localeCompare(right))[0] || ''
}
const scratchPendingPeriod = computed(
  () => session.value?.issue.pendingPeriod || resolvePendingDrawPeriod(session.value)
)
const pendingCandidateNumbers = computed(
  () => (session.value?.issue.pendingResult || '').match(/\d/g)?.slice(0, 5) || []
)
const hasPendingCandidate = computed(() => pendingCandidateNumbers.value.length === 5)
const pendingOfficialDrawTime = computed(() =>
  dayjs(session.value?.issue.pendingDrawTime || session.value?.issue.drawTime)
)
const officialDrawBoundaryPassed = computed(
  () =>
    pendingOfficialDrawTime.value.isValid() &&
    clockNowMs.value >= pendingOfficialDrawTime.value.valueOf()
)
const scratchDisplayDrawTime = computed(() =>
  pendingOfficialDrawTime.value.add(SCRATCH_COUNTDOWN_COMPENSATION_SECONDS, 'second')
)
// Keep the zero visible for one normal clock tick before moving every scratch-card field
// to the next period. The API can cache a candidate early, but the dialog must not expose
// its period or numbers before the compensated display cycle has completed.
const scratchDisplayCycleComplete = computed(
  () =>
    scratchDisplayDrawTime.value.isValid() &&
    clockNowMs.value >= scratchDisplayDrawTime.value.add(1, 'second').valueOf()
)
const waitingForCandidateAtBoundary = computed(
  () =>
    Boolean(scratchPendingPeriod.value) &&
    officialDrawBoundaryPassed.value &&
    !hasPendingCandidate.value
)
const pendingCandidateDraw = computed<RoomDraw | null>(() => {
  const period = scratchPendingPeriod.value
  if (!period || !officialDrawBoundaryPassed.value) return null
  if (session.value?.draws.some((draw) => draw.period === period)) return null
  if (!hasPendingCandidate.value) return null
  const result = pendingCandidateNumbers.value.join('')
  return {
    period,
    result,
    numbers: pendingCandidateNumbers.value,
    valid: true,
    bigSmall: '',
    oddEven: '',
    dragonTiger: '',
    status: session.value?.issue.pendingStatus || 'DRAW_PENDING',
    drawTime: pendingOfficialDrawTime.value.toISOString(),
    settledAt: ''
  }
})
const displayedDraws = computed(() => {
  const draws = session.value?.draws || []
  const candidate = pendingCandidateDraw.value
  if (!candidate) return draws
  return [candidate, ...draws.filter((draw) => draw.period !== candidate.period)]
})
const latestDraw = computed(() => displayedDraws.value[0] || null)
const scratchPreviousResultPeriod = computed(() => {
  const pendingPeriod = scratchPendingPeriod.value
  if (!pendingPeriod) return latestDraw.value?.period || session.value?.issue.currentPeriod || ''

  const previousDraw = session.value?.draws.find((draw) => draw.period < pendingPeriod)
  if (previousDraw) return previousDraw.period

  const latestPeriod = latestDraw.value?.period || ''
  return latestPeriod && latestPeriod < pendingPeriod ? latestPeriod : ''
})
const scratchResultPeriod = computed(() => {
  if (scratchPendingPeriod.value && scratchDisplayCycleComplete.value) {
    return scratchPendingPeriod.value
  }
  return scratchPreviousResultPeriod.value
})
const scratchResultDraw = computed<RoomDraw | null>(() => {
  const settledDraw = session.value?.draws.find((draw) => draw.period === scratchResultPeriod.value)
  if (settledDraw) return settledDraw
  if (hasPendingCandidate.value && scratchPendingPeriod.value === scratchResultPeriod.value) {
    const result = pendingCandidateNumbers.value.join('')
    return {
      period: scratchPendingPeriod.value,
      result,
      numbers: pendingCandidateNumbers.value,
      valid: true,
      bigSmall: '',
      oddEven: '',
      dragonTiger: '',
      status: session.value?.issue.pendingStatus || 'DRAW_PENDING',
      drawTime: pendingOfficialDrawTime.value.toISOString(),
      settledAt: ''
    }
  }
  return null
})
const scratchWaitingPeriod = computed(() => {
  const issue = session.value?.issue
  if (!issue) return ''
  if (scratchPendingPeriod.value && !scratchDisplayCycleComplete.value) {
    return scratchPendingPeriod.value
  }
  if (scratchPendingPeriod.value) {
    if (issue.currentPeriod && issue.currentPeriod > scratchPendingPeriod.value) {
      return issue.currentPeriod
    }
    if (issue.nextPeriod && issue.nextPeriod > scratchPendingPeriod.value) {
      return issue.nextPeriod
    }
    return String(Number(scratchPendingPeriod.value) + 1)
  }
  return issue.currentPeriod || issue.nextPeriod || scratchPendingPeriod.value
})
const scratchNextDrawAtMs = computed(() => {
  const issue = session.value?.issue
  if (!issue) return null
  if (pendingOfficialDrawTime.value.isValid()) {
    if (!scratchDisplayCycleComplete.value) return scratchDisplayDrawTime.value.valueOf()

    const currentDrawTime = dayjs(issue.drawTime)
    if (
      issue.currentPeriod &&
      issue.currentPeriod > scratchPendingPeriod.value &&
      currentDrawTime.isValid()
    ) {
      return currentDrawTime.add(SCRATCH_COUNTDOWN_COMPENSATION_SECONDS, 'second').valueOf()
    }
    return pendingOfficialDrawTime.value
      .add(SCRATCH_PERIOD_SECONDS + SCRATCH_COUNTDOWN_COMPENSATION_SECONDS, 'second')
      .valueOf()
  }
  const currentDrawTime = dayjs(issue.drawTime)
  return currentDrawTime.isValid()
    ? currentDrawTime.add(SCRATCH_COUNTDOWN_COMPENSATION_SECONDS, 'second').valueOf()
    : null
})
const scratchDrawRemaining = computed(() => {
  if (!scratchNextDrawAtMs.value) return 0
  return Math.max(0, Math.ceil((scratchNextDrawAtMs.value - clockNowMs.value) / 1000))
})
const visibleRoomMessages = computed(() => {
  const byId = new Map<number, RoomSession['messages'][number]>()
  for (const message of historicalMessages.value) byId.set(message.id, message)
  for (const message of session.value?.messages || []) byId.set(message.id, message)
  return [...byId.values()]
    .filter((message) => !(message.commandType === 'CANCEL' && message.content === '点击退码'))
    .sort((left, right) => left.id - right.id)
})
const chatMessages = computed<ChatItem[]>(() => {
  if (!session.value) return localMessages.value

  const sourceDates = [
    ...visibleRoomMessages.value.map((item) => item.createdAt),
    ...session.value.amountRecords.map((item) => item.createdAt)
  ].filter(Boolean)
  const firstDate = sourceDates.sort()[0] || sessionStartedAt.value
  const messages: ChatItem[] = [
    {
      id: 'room-welcome',
      kind: 'robot',
      type: 'text',
      content: roomReplyTemplates.welcome(
        session.value.room.name,
        session.value.member.name,
        session.value.member.balance,
        session.value.suggestedPeriod
      ),
      createdAt: dayjs(firstDate).subtract(2, 'second').toISOString(),
      displayTimeAt: dayjs(firstDate).subtract(2, 'second').toISOString()
    }
  ]

  if (session.value.room.announcement) {
    messages.push({
      id: 'room-announcement',
      kind: 'robot',
      type: 'text',
      content: session.value.room.announcement,
      createdAt: dayjs(firstDate).subtract(1, 'second').toISOString(),
      displayTimeAt: dayjs(firstDate).subtract(1, 'second').toISOString()
    })
  }

  for (const transition of session.value.issueTransitions || []) {
    messages.push({
      id: `issue-transition-${transition.id}`,
      kind: 'robot',
      type: 'text',
      content: roomReplyTemplates.issueTransition(transition.status),
      createdAt: transition.createdAt,
      displayTimeAt: transition.createdAt,
      issuePeriod: transition.period,
      issueSequenceRole: transition.status
    })
  }

  const displayedDrawPeriods = new Set<string>()
  for (const message of visibleRoomMessages.value) {
    if (message.commandType === 'DRAW_REQUEST' && message.drawImage) {
      const matchingDraw = session.value.draws.find((draw) => draw.period === message.period)
      messages.push({
        id: `member-message-${message.id}`,
        kind: message.own === false ? 'other' : 'member',
        type: 'text',
        content: message.content,
        createdAt: message.createdAt,
        displayTimeAt: message.sentAt || message.createdAt,
        senderName: message.member,
        avatar: message.memberAvatar ?? session.value.member.avatar
      })
      messages.push({
        id: `robot-draw-text-${message.id}`,
        kind: 'robot',
        type: 'text',
        content: matchingDraw
          ? roomReplyTemplates.draw(matchingDraw.period, matchingDraw.numbers)
          : message.reply,
        createdAt: dayjs(message.createdAt).add(1, 'millisecond').toISOString(),
        displayTimeAt: message.createdAt
      })
      messages.push({
        id: `robot-draw-image-${message.id}`,
        kind: 'robot',
        type: 'draw',
        content: '',
        createdAt: dayjs(message.createdAt).add(2, 'millisecond').toISOString(),
        displayTimeAt: message.createdAt,
        drawImage: message.drawImage,
        draw: matchingDraw || {
          period: message.period,
          result: '',
          numbers: [],
          bigSmall: '',
          oddEven: '',
          dragonTiger: '',
          status: '已开奖',
          drawTime: message.createdAt,
          settledAt: message.createdAt
        }
      })
      continue
    }
    if (message.commandType === 'FOLLOW_STOPPED') {
      messages.push({
        id: `robot-message-${message.id}`,
        kind: 'robot',
        type: 'text',
        content: message.reply,
        createdAt: message.createdAt,
        displayTimeAt: message.createdAt
      })
      continue
    }
    const persistedDraw = persistedDrawFromMessage(message)
    if (persistedDraw) {
      // Only a saved image may add the announcement/image pair. A lightweight number snapshot cannot invent one.
      if (!message.drawImage || displayedDrawPeriods.has(message.period)) continue
      displayedDrawPeriods.add(message.period)
      messages.push({
        id: `draw-text-${message.id}`,
        kind: 'robot',
        type: 'text',
        content: roomReplyTemplates.draw(persistedDraw.period, persistedDraw.numbers),
        createdAt: message.createdAt,
        displayTimeAt: message.createdAt,
        issuePeriod: message.period,
        issueSequenceRole: 'DRAW'
      })
      messages.push({
        id: `draw-image-${message.id}`,
        kind: 'robot',
        type: 'draw',
        content: '',
        createdAt: dayjs(message.createdAt).add(1, 'millisecond').toISOString(),
        displayTimeAt: message.createdAt,
        draw: persistedDraw,
        drawImage: message.drawImage,
        issuePeriod: message.period,
        issueSequenceRole: 'DRAW'
      })
      continue
    }
    if (message.commandType === 'DRAW_RESULT') continue
    const order = message.commandType === 'BET' && message.orderId
      ? orderById.value[message.orderId]
      : undefined
    const showSharedRobotReply =
      session.value.room.mode === 'GROUP' && message.own === false && Boolean(message.reply)
    const hiddenTransferCommand =
      ['DEPOSIT_REQUEST', 'WITHDRAW_REQUEST'].includes(message.commandType) &&
      (message.adminTransfer ||
        message.messageType === 'AUTO_PROXY' ||
        (message.commandType === 'DEPOSIT_REQUEST' && message.own === false))
    const showDailyClosingGreeting = message.commandType === 'DAILY_CLOSING_GREETING' && Boolean(message.reply)
    if (
      message.content?.trim() &&
      !hiddenTransferCommand &&
      !['SETTLEMENT', 'PERIOD_SUMMARY', 'PAYOUT_SUMMARY', 'CANCEL_SUCCESS'].includes(message.commandType)
    ) {
      messages.push({
        id: `member-message-${message.id}`,
        kind: message.own === false ? 'other' : 'member',
        type: 'text',
        content: message.content,
        createdAt: message.createdAt,
        sourceCreatedAt: message.createdAt,
        serverMessageId: message.id,
        serverMessagePart: 0,
        displayTimeAt:
          playerSentAtOverrides.value[message.id] || message.sentAt || message.createdAt,
        senderName: message.member,
        avatar: message.memberAvatar ?? session.value.member.avatar
      })
    }
    const pendingTransferReply = transferPendingReply(message)
    if (pendingTransferReply) {
      messages.push({
        id: `robot-pending-message-${message.id}`,
        kind: 'robot',
        type: 'text',
        content: pendingTransferReply,
        createdAt: dayjs(message.createdAt).add(1, 'millisecond').toISOString(),
        sourceCreatedAt: message.createdAt,
        serverMessageId: message.id,
        serverMessagePart: 1,
        displayTimeAt: message.createdAt
      })
    }
    const waitingForFinalResult = message.commandType === 'BET' && !message.reply
    const silentCancelCommand = message.commandType === 'CANCEL' && !message.reply
    const receiptAction =
      ['BET', 'CANCEL_SUCCESS'].includes(message.commandType)
        ? parseReceiptAction(message.reply || '')
        : undefined
    if (
      (message.own !== false || showSharedRobotReply || showDailyClosingGreeting) &&
      message.commandType !== 'CHAT' &&
      !silentCancelCommand &&
      !waitingForFinalResult
    ) {
      const robotReplyDelay =
        message.commandType === 'PAYOUT_SUMMARY'
          ? 3
          : ['SETTLEMENT', 'CANCEL_SUCCESS'].includes(message.commandType)
            ? 2
            : pendingTransferReply
              ? 2
              : 1
      const isPayout = message.commandType === 'SETTLEMENT' || message.commandType === 'PAYOUT_SUMMARY'
      messages.push({
        id: `robot-message-${message.id}`,
        kind: 'robot',
        type: isPayout ? 'payout' : order ? 'order' : 'text',
        content: order
          ? formatRobotReply(message.reply || '下注成功')
          : formatRobotReply(
              message.reply ||
                message.error ||
                (message.status === '处理中' ? '正在处理' : message.status)
            ),
        createdAt: dayjs(message.createdAt).add(robotReplyDelay, 'millisecond').toISOString(),
        sourceCreatedAt: message.createdAt,
        serverMessageId: message.id,
        serverMessagePart: pendingTransferReply ? 2 : 1,
        // 机器人回复可能在外盘确认或审核后被更新；气泡时间以最后一次回复修改为准，
        // 但排序仍保持原始消息时间，避免更新后的旧回复打乱聊天时序。
        displayTimeAt: message.replyUpdatedAt || message.createdAt,
        order,
        cancelOrderId:
          receiptAction === 'cancelable' && message.orderId ? message.orderId : undefined,
        cancelPeriod: message.period,
        receiptAction,
        issuePeriod: [
          'DAILY_CLOSING_GREETING',
          'PERIOD_SUMMARY',
          'SETTLEMENT',
          'PAYOUT_SUMMARY'
        ].includes(message.commandType)
          ? message.period
          : undefined,
        issueSequenceRole: [
          'DAILY_CLOSING_GREETING',
          'PERIOD_SUMMARY',
          'SETTLEMENT',
          'PAYOUT_SUMMARY'
        ].includes(message.commandType)
          ? (message.commandType as IssueSequenceRole)
          : undefined
      })
    }
  }

  for (const amountRecord of session.value.amountRecords) {
    // Also suppress cached legacy automatic funding records while the new server session arrives.
    if (
      amountRecord.recordSource === 'AUTO_PROXY' ||
      /自动托虚拟积分不足|自动托上下分自动审核/.test(amountRecord.remark || '')
    ) continue
    const presentation = roomAmountRecordPresentation(amountRecord)
    if (presentation.hidden) continue
    const relatedMessage = session.value.messages.find(
      (message) =>
        Boolean(presentation.relatedCommandType) &&
        message.own !== false &&
        message.commandType === presentation.relatedCommandType &&
        (presentation.relatedCommandType === 'FLOW_REBATE' ||
          Number(message.content.replace(/[^\d.]/g, '')) === Number(amountRecord.amount)) &&
        Math.abs(dayjs(message.createdAt).diff(dayjs(amountRecord.createdAt), 'second')) <= 10
    )
    if (presentation.memberCommand && !relatedMessage) {
      messages.push({
        id: `member-amount-${amountRecord.id}`,
        kind: 'member',
        type: 'text',
        content: presentation.memberCommand,
        createdAt: amountRecord.createdAt,
        displayTimeAt: amountRecord.createdAt
      })
    }
    if (!relatedMessage) {
      messages.push({
        id: `robot-amount-${amountRecord.id}`,
        kind: 'robot',
        type: presentation.plainRobotReply ? 'text' : 'amount',
        content: presentation.robotReply,
        createdAt:
          amountRecord.auditedAt ||
          dayjs(amountRecord.createdAt).add(1, 'millisecond').toISOString(),
        displayTimeAt:
          amountRecord.auditedAt ||
          dayjs(amountRecord.createdAt).add(1, 'millisecond').toISOString(),
        amountRecord
      })
    }
  }

  const serverMessageIds = new Set(visibleRoomMessages.value.map((message) => message.id))
  messages.push(
    ...localMessages.value.filter(
      (message) => !message.serverMessageId || !serverMessageIds.has(message.serverMessageId)
    )
  )
  const orderedMessages = orderIssueSequenceMessages(messages)
  return orderedMessages.map((item, index) => {
    const previous = orderedMessages[index - 1]
    return {
      ...item,
      showTime:
        !previous || dayjs(item.createdAt).diff(dayjs(previous.createdAt), 'minute', true) >= 5
    }
  })
})

const keyboardRows = [
  ['查', '上', '下', '二', '三', '四', '定', '现', '←'],
  ['奖', '大', '千', '1', '2', '3', '除', '双重', '兄弟'],
  ['走', '小', '百', '4', '5', '6', '取', '三重', '两'],
  ['倒', '单', '十', '7', '8', '9', '。', '四重', '清除'],
  ['全', '双', '个', '0', '.', 'X', '各', '合', '换行']
]

let refreshTimer: number | undefined
let betReplyTimer: number | undefined
let betReplyRequestSequence = 0
let cancelReceiptTimer: number | undefined
let cancelReceiptSequence = 0
let drawRefreshTimer: number | undefined
let countdownTimer: number | undefined
let sessionRequestSequence = 0
let requestedDrawMessagePeriod = ''
let drawStateRequestSequence = 0
let lastDrawStateAppliedAt = 0
let chatMessageBaselineReady = false
const knownChatMessageVersions = new Set<string>()

const money = (value: number) => Number(value || 0).toFixed(2)
const applyAuthoritativeIssueClock = (issue: RoomSession['issue'], responseReceivedAt: number) => {
  const serverTime = dayjs(issue.serverTime)
  if (serverTime.isValid()) {
    authoritativeClockOffsetMs.value = serverTime.valueOf() - responseReceivedAt
  }
  clockNowMs.value = responseReceivedAt + authoritativeClockOffsetMs.value

  const cutoffTime = dayjs(issue.bettingCutoffTime)
  if (issue.status === 'OPEN' && cutoffTime.isValid()) {
    bettingCutoffAtMs.value = cutoffTime.valueOf()
    scratchRemaining.value = Math.max(
      0,
      Math.ceil((bettingCutoffAtMs.value - clockNowMs.value) / 1000)
    )
    return
  }
  bettingCutoffAtMs.value = null
  scratchRemaining.value =
    issue.status === 'OPEN' ? Math.max(0, Number(issue.remainingSeconds || 0)) : 0
}
const persistedDrawFromMessage = (message: RoomSession['messages'][number]): RoomDraw | undefined => {
  if (message.commandType !== 'DRAW_RESULT') return undefined
  const result = message.content.replace(/\D/g, '')
  if (!/^\d{5}$/.test(result)) return undefined
  const matchingDraw = session.value?.draws.find((draw) => draw.period === message.period)
  const numbers = [...result]
  return {
    period: message.period,
    result,
    numbers,
    valid: true,
    bigSmall: matchingDraw?.bigSmall || '',
    oddEven: matchingDraw?.oddEven || '',
    dragonTiger: matchingDraw?.dragonTiger || resolveDragonTiger(numbers),
    status: '已开奖',
    drawTime: matchingDraw?.drawTime || message.createdAt,
    settledAt: matchingDraw?.settledAt || message.createdAt
  }
}
const chatMessageVersion = (message: ChatItem) =>
  [message.id, message.content, message.order?.status || '', message.order?.win || ''].join(
    '\u0000'
  )
const isUnreadEligibleMessage = (message: ChatItem) =>
  !['room-welcome', 'room-announcement'].includes(message.id) &&
  !message.id.startsWith('pending-') &&
  message.kind !== 'member'
const markKnownChatMessages = () => {
  for (const message of chatMessages.value) {
    if (isUnreadEligibleMessage(message)) knownChatMessageVersions.add(chatMessageVersion(message))
  }
}
const clearUnreadMessages = () => {
  unreadMessageKeys.value = []
}
const collectUnreadMessages = (wasFollowing: boolean) => {
  if (!chatMessageBaselineReady) {
    markKnownChatMessages()
    chatMessageBaselineReady = true
    return
  }
  const nextUnreadKeys: string[] = []
  for (const message of chatMessages.value) {
    if (!isUnreadEligibleMessage(message)) continue
    const version = chatMessageVersion(message)
    if (knownChatMessageVersions.has(version)) continue
    knownChatMessageVersions.add(version)
    if (!wasFollowing) nextUnreadKeys.push(version)
  }
  if (wasFollowing) {
    clearUnreadMessages()
  } else if (nextUnreadKeys.length) {
    unreadMessageKeys.value = [...unreadMessageKeys.value, ...nextUnreadKeys]
  }
}
const resetChatMessageTracking = () => {
  chatMessageBaselineReady = false
  knownChatMessageVersions.clear()
  clearUnreadMessages()
}
// The room protocol is text-sensitive: punctuation, order and line breaks come from the server and must not be
// reflowed by the client before players see them.
const formatRobotReply = (value: string) => value

const showCancelFailure = (reason?: string) =>
  ElMessageBox.alert(cancelFailureText(reason), '', {
    confirmButtonText: '确定',
    showClose: false,
    customClass: 'room-cancel-failure'
  }).catch(() => undefined)

const copyInstruction = async (message: ChatItem) => {
  if (message.kind === 'robot' || !message.content.trim()) return
  if (Date.now() < suppressMessageClickUntil) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(message.content)
    } else {
      const input = document.createElement('textarea')
      input.value = message.content
      input.setAttribute('readonly', '')
      input.style.position = 'fixed'
      input.style.opacity = '0'
      document.body.appendChild(input)
      try {
        input.select()
        if (!document.execCommand('copy')) throw new Error('copy failed')
      } finally {
        input.remove()
      }
    }
    await ElMessageBox.alert('复制成功', {
      confirmButtonText: '确定',
      showClose: false,
      center: true,
      customClass: 'room-copy-success'
    })
  } catch (reason) {
    if (reason !== 'cancel' && reason !== 'close') ElMessage.error('复制失败')
  }
}
const messageTime = (value: string) =>
  dayjs(value).isSame(dayjs(), 'day')
    ? dayjs(value).format('HH:mm')
    : dayjs(value).format('MM-DD HH:mm')
const handleChatScroll = () => {
  updateChatScroll()
  const stream = chatRef.value
  if (stream && !autoFollowMessages.value && stream.scrollTop <= 48) {
    void loadOlderRoomMessages()
  }
}

const loadOlderRoomMessages = async () => {
  if (!session.value || loadingOlderMessages.value || !hasOlderMessages.value) return
  const oldestMessage = visibleRoomMessages.value[0]
  if (!oldestMessage) return

  loadingOlderMessages.value = true
  try {
    const result = await getRoomMessageHistoryApi(credential.value, oldestMessage.id)
    const existingIds = new Set(
      [...historicalMessages.value, ...(session.value?.messages || [])].map((message) => message.id)
    )
    const olderMessages = result.messages.filter((message) => !existingIds.has(message.id))
    const scrollAnchor = captureChatScrollAnchor()
    historicalMessages.value = [...olderMessages, ...historicalMessages.value]
    hasOlderMessages.value = Boolean(result.hasMore) && olderMessages.length > 0
    await nextTick()
    restoreChatScrollAnchor(scrollAnchor)
  } catch (reason: any) {
    ElMessage.error(reason?.message || '历史消息加载失败')
  } finally {
    loadingOlderMessages.value = false
  }
}

const retainMessagesDisplacedByRefresh = (nextMessages: RoomSession['messages']) => {
  if (autoFollowMessages.value || !session.value) return
  // The session endpoint is a bounded recent window. While the player reads history, retain rows
  // that the next window evicts so the anchored message cannot disappear underneath the viewport.
  const nextIds = new Set(nextMessages.map((message) => message.id))
  const displacedMessages = session.value.messages.filter((message) => !nextIds.has(message.id))
  if (!displacedMessages.length) return
  const byId = new Map(historicalMessages.value.map((message) => [message.id, message]))
  displacedMessages.forEach((message) => byId.set(message.id, message))
  historicalMessages.value = [...byId.values()].sort((left, right) => left.id - right.id)
}

const loadSession = async (quiet = false) => {
  if (!credential.value.openId) {
    error.value = '会员链接已失效'
    loading.value = false
    return
  }
  const requestSequence = ++sessionRequestSequence
  if (!quiet) loading.value = true
  try {
    const requestStartedAt = Date.now()
    const previousDrawPeriod = session.value?.draws[0]?.period || ''
    const wasFollowing = autoFollowMessages.value
    const previousMessageStatus = new Map(
      (session.value?.messages || []).map((message) => [message.id, message.status])
    )
    const hadSession = Boolean(session.value)
    const nextSession = await getRoomSessionApi(credential.value)
    const responseReceivedAt = Date.now()
    if (requestSequence !== sessionRequestSequence) return
    const preserveNewerDrawState = lastDrawStateAppliedAt > requestStartedAt
    const currentDrawState = session.value
    const appliedSession =
      preserveNewerDrawState && currentDrawState
        ? {
            ...nextSession,
            suggestedPeriod: currentDrawState.suggestedPeriod,
            issue: currentDrawState.issue,
            draws: currentDrawState.draws
          }
        : nextSession
    const nextDrawPeriod = appliedSession.draws[0]?.period || ''
    const scrollAnchor = captureChatScrollAnchor()
    retainMessagesDisplacedByRefresh(appliedSession.messages)
    session.value = appliedSession
    await nextTick()
    restoreChatScrollAnchor(scrollAnchor)
    collectUnreadMessages(wasFollowing)
    if (trackedBetMessageIds.value.length) {
      trackedBetMessageIds.value = trackedBetMessageIds.value.filter((messageId) => {
        const trackedMessage = nextSession.messages.find((message) => message.id === messageId)
        const trackedOrder = nextSession.orders.find((order) => order.id === trackedMessage?.orderId)
        return Boolean(trackedOrder?.processing) || (Boolean(trackedMessage) && !trackedMessage?.reply)
      })
      if (!trackedBetMessageIds.value.length) betReplyFastPollUntilMs.value = 0
    }
    if (hadSession) {
      for (const message of nextSession.messages) {
        if (message.own === false || message.commandType !== 'BET') continue
        const previousStatus = previousMessageStatus.get(message.id)
        if (message.status === '退码失败' && previousStatus !== message.status) {
          void showCancelFailure(message.error)
        } else if (message.status === '退码待确认' && previousStatus !== message.status) {
          ElMessage.warning('退码结果待确认，请联系管理员')
        }
      }
    }
    applyAuthoritativeIssueClock(appliedSession.issue, responseReceivedAt)
    if (
      previousDrawPeriod &&
      nextDrawPeriod &&
      previousDrawPeriod !== nextDrawPeriod &&
      nextSession.room.features.prizeCard &&
      autoScratch.value
    ) {
      scratchVisible.value = true
    }
    error.value = ''
  } catch (reason: any) {
    if (requestSequence !== sessionRequestSequence) return
    error.value = reason?.message || '会员链接已失效'
  } finally {
    if (requestSequence === sessionRequestSequence) loading.value = false
  }
}

const loadDrawState = async () => {
  if (!credential.value.openId || !session.value) {
    await loadSession(true)
    return
  }
  const requestSequence = ++drawStateRequestSequence
  try {
    const previousDrawPeriod = session.value.draws[0]?.period || ''
    const wasFollowing = autoFollowMessages.value
    const nextState = await getRoomDrawStateApi(credential.value)
    const responseReceivedAt = Date.now()
    if (requestSequence !== drawStateRequestSequence || !session.value) return
    const nextDrawPeriod = nextState.draws[0]?.period || ''
    const scrollAnchor = captureChatScrollAnchor()
    session.value = { ...session.value, ...nextState }
    await nextTick()
    restoreChatScrollAnchor(scrollAnchor)
    collectUnreadMessages(wasFollowing)
    lastDrawStateAppliedAt = responseReceivedAt
    applyAuthoritativeIssueClock(nextState.issue, responseReceivedAt)
    refreshCompletedDrawMessage(nextState.draws)
    if (
      previousDrawPeriod &&
      nextDrawPeriod &&
      previousDrawPeriod !== nextDrawPeriod &&
      session.value.room.features.prizeCard &&
      autoScratch.value
    ) {
      scratchVisible.value = true
    }
    error.value = ''
  } catch (reason: any) {
    if (requestSequence !== drawStateRequestSequence) return
    error.value = reason?.message || '开奖状态刷新失败'
  }
}

const refreshCompletedDrawMessage = (draws: RoomDraw[]) => {
  const latestCompleted = draws.find((draw) => Boolean(draw.settledAt))
  if (!latestCompleted || latestCompleted.period === requestedDrawMessagePeriod) return
  const alreadyVisible = visibleRoomMessages.value.some(
    (message) =>
      message.commandType === 'DRAW_RESULT' &&
      message.period === latestCompleted.period &&
      Boolean(message.drawImage)
  )
  if (alreadyVisible) return
  requestedDrawMessagePeriod = latestCompleted.period
  // One refresh per completed period, not one heavy request per 250ms draw-state tick.
  void loadSession(true)
}

const scheduleSessionRefresh = () => {
  if (refreshTimer) window.clearTimeout(refreshTimer)
  refreshTimer = window.setTimeout(async () => {
    await loadSession(true)
    scheduleSessionRefresh()
    scheduleDrawStateRefresh()
  }, 5000)
}

const scheduleBetReplyRefresh = () => {
  if (betReplyTimer) window.clearTimeout(betReplyTimer)
  if (!trackedBetMessageIds.value.length || Date.now() >= betReplyFastPollUntilMs.value) return
  betReplyTimer = window.setTimeout(async () => {
    const sequence = ++betReplyRequestSequence
    const wasFollowing = autoFollowMessages.value
    try {
      const replies = await getRoomBetRepliesApi(credential.value, trackedBetMessageIds.value)
      if (sequence !== betReplyRequestSequence || !session.value) return
      // Only invalidate a full snapshot when a reply changed; ordinary pending polls must not starve group chat.
      if (
        replies.some((reply) =>
          session.value?.messages.some(
            (message) => message.id === reply.id && message.reply !== reply.reply
          )
        )
      )
        sessionRequestSequence++
      const scrollAnchor = captureChatScrollAnchor()
      for (const reply of replies) {
        const message = session.value.messages.find((item) => item.id === reply.id)
        if (message)
          Object.assign(message, {
            reply: reply.reply,
            status: reply.status,
            replyUpdatedAt: reply.replyUpdatedAt
          })
        const order = session.value.orders.find((item) => item.id === reply.orderId)
        if (order) order.processing = reply.processing
        if (!reply.processing) {
          trackedBetMessageIds.value = trackedBetMessageIds.value.filter((id) => id !== reply.id)
        }
      }
      await nextTick()
      restoreChatScrollAnchor(scrollAnchor)
      collectUnreadMessages(wasFollowing)
    } catch {
      // Normal five-second session refresh remains the fallback. Never turn an accepted bet into a UI failure.
    }
    if (sequence === betReplyRequestSequence) scheduleBetReplyRefresh()
  }, 500)
}

const scheduleDrawStateRefresh = () => {
  if (drawRefreshTimer) window.clearTimeout(drawRefreshTimer)
  const waitingForResult = Boolean(scratchPendingPeriod.value && !hasPendingCandidate.value)
  // The scratch countdown includes a five-second display compensation, so 15 means the
  // authoritative market draw is at most ten seconds away. Poll faster only in this small window.
  const approachingOfficialDraw = waitingForResult && scratchDrawRemaining.value <= 15
  if (
    !waitingForCandidateAtBoundary.value &&
    !approachingOfficialDraw &&
    !scratchVisible.value &&
    !waitingForResult
  ) {
    drawRefreshTimer = undefined
    return
  }
  const delay = waitingForCandidateAtBoundary.value ? 250 : approachingOfficialDraw ? 500 : 2000
  drawRefreshTimer = window.setTimeout(async () => {
    await loadDrawState()
    scheduleDrawStateRefresh()
  }, delay)
}

watch(waitingForCandidateAtBoundary, (waiting) => {
  if (waiting) scheduleDrawStateRefresh()
})

const updateAutoScratch = (value: boolean) => {
  autoScratch.value = value
  localStorage.setItem('lucky5-auto-scratch', String(value))
}

const clampScratchLauncherTop = (value: number) => {
  const minimum = 12
  const maximum = Math.max(minimum, viewportHeight.value - composerHeight.value - 50 - 12)
  return Math.min(Math.max(minimum, value), maximum)
}

const restoreScratchLauncherTop = () => {
  const storedValue = localStorage.getItem('lucky5-scratch-launcher-top')
  const stored = storedValue === null ? Number.NaN : Number(storedValue)
  const fallback = viewportHeight.value * 0.4 - 20
  scratchLauncherTop.value = clampScratchLauncherTop(Number.isFinite(stored) ? stored : fallback)
}

const beginScratchLauncherDrag = (clientY: number) => {
  scratchLauncherDragActive = true
  scratchLauncherStartY = clientY
  scratchLauncherStartTop = scratchLauncherTop.value ?? viewportHeight.value * 0.4 - 20
  scratchLauncherDragging.value = false
}

const moveScratchLauncher = (clientY: number) => {
  if (!scratchLauncherDragActive) return
  const delta = clientY - scratchLauncherStartY
  if (Math.abs(delta) >= 4) scratchLauncherDragging.value = true
  scratchLauncherTop.value = clampScratchLauncherTop(scratchLauncherStartTop + delta)
}

const finishScratchLauncherDrag = () => {
  if (!scratchLauncherDragActive) return
  scratchLauncherDragActive = false
  const wasDragging = scratchLauncherDragging.value
  scratchLauncherDragging.value = false
  if (!wasDragging || scratchLauncherTop.value === null) return
  localStorage.setItem('lucky5-scratch-launcher-top', String(Math.round(scratchLauncherTop.value)))
  suppressScratchLauncherClick = true
  window.setTimeout(() => {
    suppressScratchLauncherClick = false
  }, 0)
}

const moveScratchLauncherByMouse = (event: MouseEvent) => moveScratchLauncher(event.clientY)

const finishScratchLauncherMouseDrag = () => {
  window.removeEventListener('mousemove', moveScratchLauncherByMouse)
  window.removeEventListener('mouseup', finishScratchLauncherMouseDrag)
  finishScratchLauncherDrag()
}

const startScratchLauncherMouseDrag = (event: MouseEvent) => {
  if (event.button !== 0) return
  beginScratchLauncherDrag(event.clientY)
  window.addEventListener('mousemove', moveScratchLauncherByMouse)
  window.addEventListener('mouseup', finishScratchLauncherMouseDrag)
}

const startScratchLauncherTouchDrag = (event: TouchEvent) => {
  const touch = event.touches[0]
  if (touch) beginScratchLauncherDrag(touch.clientY)
}

const moveScratchLauncherByTouch = (event: TouchEvent) => {
  const touch = event.touches[0]
  if (touch) moveScratchLauncher(touch.clientY)
}

const openScratchCard = () => {
  if (suppressScratchLauncherClick) return
  scratchVisible.value = true
  scheduleDrawStateRefresh()
}

const handleRoomResize = () => {
  if (scratchLauncherTop.value !== null) {
    scratchLauncherTop.value = clampScratchLauncherTop(scratchLauncherTop.value)
  }
  resizeComposer()
}

watch([viewportHeight, composerHeight], () => {
  if (scratchLauncherTop.value !== null) {
    scratchLauncherTop.value = clampScratchLauncherTop(scratchLauncherTop.value)
  }
})

const resizeComposer = () => {
  const textarea = composerRef.value
  if (!textarea) return
  textarea.style.height = 'auto'
  textarea.style.height = `${textarea.scrollHeight}px`
}

watch(composer, async () => {
  await nextTick()
  resizeComposer()
})

const submitChat = async () => {
  const content = composer.value.trim()
  if (!content || !session.value || saving.value) return

  const externalId = uniqueId()
  const optimisticMessageId = `pending-member-message-${externalId}`
  const submittedAt = new Date().toISOString()
  const optimisticMessage: ChatItem = {
    id: optimisticMessageId,
    kind: 'member',
    type: 'text',
    content,
    createdAt: submittedAt,
    displayTimeAt: submittedAt,
    senderName: session.value.member.name,
    avatar: session.value.member.avatar
  }
  const optimisticRobotMessageId = `pending-robot-message-${externalId}`
  const optimisticRobotDrawMessageId = `pending-robot-draw-${externalId}`
  bottomPanel.value = ''
  saving.value = true
  composer.value = ''
  localMessages.value = [...localMessages.value, optimisticMessage]
  await scrollToBottom()
  try {
    const result = await sendRoomMessageApi(credential.value, {
      period: session.value.issue.status === 'OPEN' ? session.value.suggestedPeriod : undefined,
      content,
      externalId,
      sentAt: new Date(submittedAt).getTime()
    })
    optimisticMessage.serverMessageId = result.messageId
    rememberPlayerSentAt(result.messageId, submittedAt)
    if (result.commandType === 'BET' && !result.reply?.trim()) {
      trackedBetMessageIds.value = [...new Set([...trackedBetMessageIds.value, result.messageId])]
      betReplyFastPollUntilMs.value = Math.max(betReplyFastPollUntilMs.value, Date.now() + 30_000)
    }
    if (result.commandType === 'DRAW_REQUEST' && result.drawImage) {
      const matchingDraw = session.value.draws.find((draw) => draw.period === result.period)
      const resultNumbers = matchingDraw?.numbers || [...(result.result || '')]
      localMessages.value = [
        ...localMessages.value,
        {
          id: `pending-robot-message-${externalId}`,
          kind: 'robot',
          type: 'text',
          content: roomReplyTemplates.draw(result.period || '', resultNumbers),
          createdAt: dayjs(submittedAt).add(1, 'millisecond').toISOString(),
          displayTimeAt: submittedAt,
          serverMessageId: result.messageId
        },
        {
          id: optimisticRobotDrawMessageId,
          kind: 'robot',
          type: 'draw',
          content: '',
          createdAt: dayjs(submittedAt).add(2, 'millisecond').toISOString(),
          displayTimeAt: submittedAt,
          serverMessageId: result.messageId,
          drawImage: result.drawImage,
          draw: matchingDraw || {
            period: result.period || '',
            result: result.result || '',
            numbers: [...(result.result || '')],
            bigSmall: '',
            oddEven: '',
            dragonTiger: '',
            status: '已开奖',
            drawTime: submittedAt,
            settledAt: submittedAt
          }
        }
      ]
    } else {
      await loadSession(true)
    }
    scheduleSessionRefresh()
    scheduleBetReplyRefresh()
    if (session.value.messages.some((message) => message.id === result.messageId)) {
      localMessages.value = localMessages.value.filter(
        (message) => message.id !== optimisticMessageId && message.id !== optimisticRobotMessageId
      )
    }
  } catch (reason: any) {
    localMessages.value = localMessages.value.filter(
      (message) =>
        message.id !== optimisticMessageId &&
        message.id !== optimisticRobotMessageId &&
        message.id !== optimisticRobotDrawMessageId
    )
    if (!composer.value.trim()) composer.value = content
    ElMessage.error(reason?.message || '发送失败')
  } finally {
    saving.value = false
    if (!optimisticMessage.serverMessageId) await loadSession(true)
    if (autoFollowMessages.value) await scrollToBottom()
  }
}

const appendKey = (key: string) => {
  if (key === '←') composer.value = composer.value.slice(0, -1)
  else if (key === '清除') composer.value = ''
  else if (key === '换行') composer.value += '\n'
  else if (key === '查') {
    composer.value = key
  } else {
    const expansions: Record<string, string> = {
      大: '56789',
      小: '01234',
      单: '13579',
      双: '02468',
      全: '0123456789'
    }
    composer.value += expansions[key] || key
  }
}

const togglePanel = async (panel: 'keyboard' | 'commands') => {
  bottomPanel.value = bottomPanel.value === panel ? '' : panel
  if (bottomPanel.value === 'keyboard') composerRef.value?.blur()
  if (bottomPanel.value === 'commands') await loadSession(true)
  if (bottomPanel.value === '') composerRef.value?.focus({ preventScroll: true })
  void scrollToBottom()
}

const handleDocumentPointerDown = (event: PointerEvent) => {
  if (!bottomPanel.value) return
  const target = event.target
  if (!(target instanceof Element)) return
  if (composerPanelRef.value?.contains(target)) return
  if (target.closest('.keyboard-toggle, .history-toggle')) return
  bottomPanel.value = ''
}

const useHistory = (content: string) => {
  composer.value = content
  bottomPanel.value = ''
  composerRef.value?.focus({ preventScroll: true })
}

let longPressTimer: number | undefined
let suppressMessageClickUntil = 0
const clearMessageLongPress = () => {
  if (longPressTimer) window.clearTimeout(longPressTimer)
  longPressTimer = undefined
}
const beginMessageLongPress = (callback: () => void) => {
  clearMessageLongPress()
  longPressTimer = window.setTimeout(() => {
    suppressMessageClickUntil = Date.now() + 400
    callback()
    composerRef.value?.focus({ preventScroll: true })
  }, 500)
}
const appendMention = (message: ChatItem) => {
  if (message.kind !== 'other') return
  const name = message.senderName?.trim()
  if (name) composer.value += `@${name} `
}
const appendMessageContent = (message: ChatItem) => {
  if (message.kind === 'robot' || !message.content.trim()) return
  composer.value += message.content
}

const openQuickPicker = () => {
  bottomPanel.value = ''
  quickPickerVisible.value = true
}

const submitQuickGenerated = async (content: string) => {
  composer.value = content
  quickPickerVisible.value = false
  await submitChat()
}

const cancelOrder = async (order: Pick<RoomOrder, 'id' | 'period'>) => {
  try {
    await ElMessageBox.confirm(`确认退回第 ${order.period} 期订单？`, '退码', {
      type: 'warning',
      confirmButtonText: '确认退码',
      cancelButtonText: '取消'
    })
    saving.value = true
    const result = await cancelRoomOrderApi(credential.value, order.id)
    await loadSession(true)
    if (result.status === '退码处理中') {
      ElMessage.info('退码处理中，结果确认后自动更新')
      const receipt = session.value?.messages.find(
        (message) => message.orderId === order.id && message.own !== false && message.commandType === 'BET'
      )
      if (receipt) scheduleCancelReceiptRefresh(receipt.id)
    }
  } catch (reason: any) {
    if (reason !== 'cancel' && reason !== 'close') {
      await showCancelFailure(reason?.message)
    }
  } finally {
    saving.value = false
  }
}

const scheduleCancelReceiptRefresh = (messageId: number) => {
  if (cancelReceiptTimer) window.clearTimeout(cancelReceiptTimer)
  const sequence = ++cancelReceiptSequence
  const deadline = Date.now() + 30000
  const poll = async () => {
    if (sequence !== cancelReceiptSequence || Date.now() >= deadline) return
    try {
      const [receipt] = await getRoomBetRepliesApi(credential.value, [messageId])
      if (sequence !== cancelReceiptSequence) return
      if (receipt && ['已退码', '退码失败', '退码待确认'].includes(receipt.status)) {
        await loadSession(true)
        return
      }
    } catch {
      // 正常的五秒会话刷新仍会兜底，短时查询失败不改变退码结果。
    }
    if (sequence === cancelReceiptSequence && Date.now() < deadline) {
      cancelReceiptTimer = window.setTimeout(poll, 500)
    }
  }
  cancelReceiptTimer = window.setTimeout(poll, 500)
}

watch(
  () => {
    const lastMessage = chatMessages.value.at(-1)
    return lastMessage
      ? `${lastMessage.id}:${lastMessage.order?.status || ''}:${lastMessage.content}`
      : ''
  },
  () => {
    if (autoFollowMessages.value) void scrollToBottom()
  }
)

watch(
  () => `${credential.value.openId}:${credential.value.roomMode || 'DEFAULT'}`,
  async (credentialKey, previousCredentialKey) => {
    if (!credential.value.openId || credentialKey === previousCredentialKey) return
    cancelReceiptSequence++
    if (cancelReceiptTimer) window.clearTimeout(cancelReceiptTimer)
    sessionStartedAt.value = new Date().toISOString()
    localMessages.value = []
    historicalMessages.value = []
    hasOlderMessages.value = true
    loadingOlderMessages.value = false
    restorePlayerSentAtOverrides()
    resetChatMessageTracking()
    trackedBetMessageIds.value = []
    requestedDrawMessagePeriod = ''
    betReplyRequestSequence++
    if (betReplyTimer) window.clearTimeout(betReplyTimer)
    betReplyFastPollUntilMs.value = 0
    bettingCutoffAtMs.value = null
    await loadSession()
    await scrollToBottom()
    composerRef.value?.focus({ preventScroll: true })
  }
)

onMounted(async () => {
  setupRoomPwa()
  restoreScratchLauncherTop()
  restorePlayerSentAtOverrides()
  window.addEventListener('resize', handleRoomResize)
  document.addEventListener('pointerdown', handleDocumentPointerDown)
  await loadSession()
  await scrollToBottom()
  await nextTick()
  resizeComposer()
  composerRef.value?.focus({ preventScroll: true })
  scheduleSessionRefresh()
  scheduleDrawStateRefresh()
  countdownTimer = window.setInterval(() => {
    clockNowMs.value = Date.now() + authoritativeClockOffsetMs.value
    if (session.value?.issue.status === 'OPEN') {
      scratchRemaining.value = bettingCutoffAtMs.value
        ? Math.max(0, Math.ceil((bettingCutoffAtMs.value - clockNowMs.value) / 1000))
        : Math.max(0, scratchRemaining.value - 1)
    }
  }, 1000)
})

onBeforeUnmount(() => {
  betReplyRequestSequence++
  cancelReceiptSequence++
  sessionRequestSequence++
  if (betReplyTimer) window.clearTimeout(betReplyTimer)
  if (cancelReceiptTimer) window.clearTimeout(cancelReceiptTimer)
  window.removeEventListener('resize', handleRoomResize)
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  window.removeEventListener('mousemove', moveScratchLauncherByMouse)
  window.removeEventListener('mouseup', finishScratchLauncherMouseDrag)
  if (refreshTimer) window.clearTimeout(refreshTimer)
  if (drawRefreshTimer) window.clearTimeout(drawRefreshTimer)
  if (countdownTimer) window.clearInterval(countdownTimer)
})
</script>

<template>
  <div class="chat-room" :style="viewportStyle">
    <div v-if="loading" class="room-state-page">
      <span class="room-loader"></span>
    </div>

    <div v-else-if="error" class="room-state-page room-state-page-error">
      <img :src="logo" alt="Lucky5" />
      <strong>{{ error }}</strong>
    </div>

    <template v-else-if="session">
      <button
        class="scratch-launcher"
        :class="{ 'is-dragging': scratchLauncherDragging }"
        :style="scratchLauncherStyle"
        type="button"
        aria-label="打开刮刮卡"
        @click="openScratchCard"
        @mousedown="startScratchLauncherMouseDrag"
        @touchstart="startScratchLauncherTouchDrag"
        @touchmove.prevent="moveScratchLauncherByTouch"
        @touchend="finishScratchLauncherDrag"
        @touchcancel="finishScratchLauncherDrag"
      >
        <img :src="scratchButton" alt="开始刮奖" />
      </button>

      <ScratchCard
        :visible="scratchVisible"
        :draw="scratchResultDraw"
        :result-period="scratchResultPeriod"
        :current-period="scratchWaitingPeriod"
        :remaining-seconds="scratchDrawRemaining"
        :auto-popup="autoScratch"
        @close="scratchVisible = false"
        @refresh="loadSession(true)"
        @update:auto-popup="updateAutoScratch"
      />

      <main ref="chatRef" class="chat-stream" aria-live="polite" @scroll.passive="handleChatScroll">
        <div ref="chatContentRef" class="chat-content">
        <article
          v-for="message in chatMessages"
          :key="message.id"
          :data-chat-message-id="message.id"
          :class="[
            'chat-message',
            `chat-message-${message.kind}`,
            {
              'chat-message-receipt': message.type === 'order' || Boolean(message.receiptAction),
              'chat-message-summary': message.issueSequenceRole === 'PERIOD_SUMMARY'
            }
          ]"
        >
          <div v-if="message.showTime" class="chat-time"
            ><span>{{ messageTime(message.createdAt) }}</span></div
          >
          <div class="chat-row">
            <img
              class="chat-avatar"
              loading="lazy"
              decoding="async"
              :src="message.kind === 'robot' ? robotAvatar : lotteryPlayerAvatarSrc(message.avatar ?? session.member.avatar)"
              :alt="message.kind === 'robot' ? '机器人' : message.senderName || session.member.name"
              @pointerdown="beginMessageLongPress(() => appendMention(message))"
              @pointerup="clearMessageLongPress"
              @pointercancel="clearMessageLongPress"
              @pointerleave="clearMessageLongPress"
            />
            <div class="chat-body">
              <h5>
                {{
                  message.kind === 'robot' ? '机器人' : message.senderName || session.member.name
                }}
              </h5>
              <div class="chat-bubble">
                <template v-if="message.type === 'draw' && message.draw">
                  <img
                    class="draw-history-image"
                    :src="message.drawImage"
                    :alt="`第 ${message.draw.period} 期开奖图`"
                    @load="restoreChatScrollAnchor()"
                  />
                </template>

                <pre v-else-if="message.type === 'payout'" class="payout-receipt"><template
                  v-for="(part, index) in payoutReceiptParts(message.content)"
                  :key="index"
                >{{ part.text }}<span v-if="part.current" class="payout-current-suffix">现</span></template></pre>

                <template v-else-if="message.type === 'order' && message.order">
                  <CancelSuccessReceipt
                    v-if="message.receiptAction === 'canceled'"
                    :value="message.content"
                  />
                  <template v-else>
                    <pre class="reference-receipt">{{ receiptText(message.content) }}</pre>
                    <button
                      v-if="message.receiptAction === 'cancelable'"
                      class="cancel-link"
                      type="button"
                      @click="cancelOrder(message.order)"
                    >
                      点击退码
                    </button>
                  </template>
                </template>

                <template v-else-if="message.kind === 'robot' && message.receiptAction">
                  <CancelSuccessReceipt
                    v-if="message.receiptAction === 'canceled'"
                    :value="message.content"
                  />
                  <template v-else>
                    <pre class="reference-receipt">{{ receiptText(message.content) }}</pre>
                    <button
                      v-if="message.cancelOrderId"
                      class="cancel-link"
                      type="button"
                      @click="
                        cancelOrder({
                          id: message.cancelOrderId,
                          period: message.cancelPeriod || ''
                        })
                      "
                    >
                      点击退码
                    </button>
                  </template>
                </template>

                <template v-else-if="message.type === 'amount' && message.amountRecord">
                  <div class="amount-reply">
                    <strong>{{ message.content }}</strong>
                    <span>分数：{{ money(message.amountRecord.amount) }}</span>
                    <span v-if="message.amountRecord.remark">{{
                      message.amountRecord.remark
                    }}</span>
                  </div>
                </template>

                <pre
                  v-else
                  :class="{ 'is-copyable': message.kind !== 'robot' }"
                  @click.stop="copyInstruction(message)"
                  @pointerdown="beginMessageLongPress(() => appendMessageContent(message))"
                  @pointerup="clearMessageLongPress"
                  @pointercancel="clearMessageLongPress"
                  @pointerleave="clearMessageLongPress"
                  >{{ message.content }}</pre
                >
              </div>
            </div>
          </div>
        </article>
        </div>
      </main>

      <button
        v-if="!autoFollowMessages"
        class="new-message-tip"
        type="button"
        :aria-label="`回到最新消息，${unreadMessageKeys.length} 条未读`"
        @click="scrollToBottom()"
      >
        <span aria-hidden="true">▼</span>{{ unreadMessageKeys.length }}条新消息
      </button>

      <form ref="composerFormRef" class="chat-composer" @submit.prevent>
        <div class="composer-row">
          <button
            class="keyboard-toggle"
            :class="{ 'is-active': bottomPanel === 'keyboard' }"
            type="button"
            aria-label="虚拟键盘"
            @click="togglePanel('keyboard')"
          >
            <span v-for="index in 4" :key="index"></span>
          </button>
          <textarea
            ref="composerRef"
            v-model="composer"
            rows="1"
            autocomplete="off"
            enterkeyhint="enter"
            aria-label="聊天输入"
            placeholder="输入聊天或下注指令"
            @focus="bottomPanel = ''"
          ></textarea>
          <button class="fast-select" type="button" @click="openQuickPicker">快选</button>
          <button
            class="send-button"
            type="button"
            :disabled="saving || !composer.trim()"
            @pointerdown.prevent
            @click="submitChat"
          >
            {{ saving ? '处理中' : '发送' }}
          </button>
          <button
            class="history-toggle"
            :class="{ 'is-active': bottomPanel === 'commands' }"
            type="button"
            aria-label="快捷指令"
            @click="togglePanel('commands')"
          ></button>
        </div>

        <div
          v-if="bottomPanel === 'keyboard'"
          ref="composerPanelRef"
          class="composer-panel virtual-keyboard"
          @pointerdown.stop
        >
          <div v-for="(row, rowIndex) in keyboardRows" :key="rowIndex" class="keyboard-row">
            <button
              v-for="key in row"
              :key="key"
              :class="{ 'is-danger': key === '←', 'is-accent': key === '换行' }"
              type="button"
              @click="appendKey(key)"
            >
              {{ key }}
            </button>
          </div>
        </div>

        <div
          v-else-if="bottomPanel === 'commands'"
          ref="composerPanelRef"
          class="composer-panel history-panel command-panel"
          @pointerdown.stop
        >
          <button
            v-for="command in recentCommands"
            :key="command"
            type="button"
            :title="command"
            @click="useHistory(command)"
          >
            <span>{{ command }}</span>
          </button>
          <div v-if="!recentCommands.length" class="history-empty">暂无历史指令</div>
        </div>

      </form>
      <QuickPickDialog
        :visible="quickPickerVisible"
        :period="session.suggestedPeriod"
        :balance="session.member.balance"
        :credential="credential"
        @close="quickPickerVisible = false"
        @submit="submitQuickGenerated"
      />
    </template>
  </div>
</template>

<style scoped>
.chat-room {
  --room-overview-height: 0px;
  position: fixed;
  z-index: 1;
  overflow: hidden;
  font: 14px/21px 'Lucida Grande', 'Lucida Sans Unicode', Helvetica, Arial, Verdana, sans-serif;
  color: #333;
  color-scheme: light;
  background: #f5f5f7;
  inset: 0 0 auto;
}

.room-overview {
  position: fixed;
  z-index: 9;
  top: 0;
  right: 0;
  left: 0;
  height: var(--room-overview-height);
  padding-top: env(safe-area-inset-top);
  color: #253247;
  background: rgb(255 255 255 / 97%);
  border-bottom: 1px solid #d9e0e8;
  box-shadow: 0 2px 8px rgb(26 45 70 / 10%);
  box-sizing: content-box;
  backdrop-filter: blur(10px);
}

.room-overview__profile,
.room-overview__market,
.room-overview__history {
  box-sizing: border-box;
}

.room-overview__profile {
  display: flex;
  height: 48px;
  padding: 5px 12px;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.room-member {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 9px;
}

.room-member img {
  width: 36px;
  height: 36px;
  object-fit: cover;
  border: 1px solid #d9e0e8;
  border-radius: 50%;
}

.room-member > div,
.room-balance {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.room-member strong {
  max-width: min(44vw, 260px);
  overflow: hidden;
  font-size: 15px;
  line-height: 19px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.room-member span,
.room-balance span {
  overflow: hidden;
  color: #8792a2;
  font-size: 11px;
  line-height: 15px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.room-balance {
  align-items: flex-end;
  flex: none;
}

.room-balance strong {
  color: #d05b2d;
  font-size: 17px;
  line-height: 20px;
}

.room-overview__market {
  display: grid;
  height: 40px;
  padding: 5px 12px;
  align-items: center;
  grid-template-columns: auto auto minmax(0, 1fr);
  gap: 8px;
  background: #f7f9fc;
  border-top: 1px solid #edf0f4;
  border-bottom: 1px solid #e7ebf0;
}

.room-current-period {
  display: flex;
  align-items: baseline;
  gap: 3px;
  white-space: nowrap;
}

.room-current-period span {
  color: #7b8694;
  font-size: 11px;
}

.room-current-period strong {
  color: #26364c;
  font-size: 17px;
}

.room-status {
  padding: 3px 7px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 700;
  line-height: 16px;
  white-space: nowrap;
}

.room-status.is-open {
  color: #087a3d;
  background: #dff6e9;
}

.room-status.is-closed {
  color: #a35a00;
  background: #fff0d8;
}

.room-status.is-pending {
  color: #1764aa;
  background: #e1efff;
}

.room-status.is-abnormal {
  color: #b4232e;
  background: #ffe4e7;
}

.room-status.is-muted {
  color: #66717e;
  background: #e9edf2;
}

.room-countdown {
  color: #d05b2d;
  font-size: 13px;
  white-space: nowrap;
}

.room-countdown.is-urgent {
  color: #d01824;
}

.room-overview__history {
  display: flex;
  height: 40px;
  padding: 4px 8px;
  align-items: center;
}

.has-pending-draw .room-overview__history {
  height: 74px;
  flex-direction: column;
  gap: 7px;
}

.room-pending-draw {
  display: flex;
  width: 100%;
  height: 27px;
  padding: 0 9px;
  align-items: center;
  color: #b4232e;
  background: #fff1f2;
  border: 1px solid #ffd4d8;
  border-radius: 6px;
  box-sizing: border-box;
  gap: 5px;
  font-size: 11px;
}

.room-pending-draw strong {
  font-size: 12px;
}

.room-pending-draw span {
  color: #d05b2d;
  font-weight: 700;
}

.room-history-latest,
.room-history-panel__title button {
  font: inherit;
  cursor: pointer;
  border: 0;
}

.room-history-latest {
  display: grid;
  width: 100%;
  height: 30px;
  padding: 0 9px;
  align-items: center;
  grid-template-columns: auto auto auto auto minmax(0, 1fr) auto;
  gap: 6px;
  min-width: 0;
  color: #48556a;
  background: #f3f6f9;
  border: 1px solid #e1e6ec;
  border-radius: 6px;
  text-align: left;
}

.room-history-label,
.room-history-latest-time {
  color: #7b8694;
  font-size: 11px;
  white-space: nowrap;
}

.room-history-latest strong {
  color: #26364c;
  font-size: 12px;
  white-space: nowrap;
}

.room-history-latest-numbers {
  overflow: hidden;
  gap: 4px;
}

.room-history-empty {
  color: #9aa3ad;
  font-size: 12px;
}

.room-history-panel {
  position: absolute;
  z-index: 12;
  top: calc(100% + 1px);
  left: 50%;
  width: min(520px, calc(100% - 16px));
  max-height: min(390px, calc(100vh - var(--room-overview-height) - 70px));
  overflow: hidden;
  background: #fff;
  border: 1px solid #dbe1e8;
  border-radius: 0 0 10px 10px;
  box-shadow: 0 12px 30px rgb(30 47 68 / 18%);
  transform: translateX(-50%);
}

.room-history-panel__title {
  display: flex;
  height: 40px;
  padding: 0 12px;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #e8ecf1;
}

.room-history-panel__title button {
  display: grid;
  width: 30px;
  height: 30px;
  padding: 0;
  color: #687383;
  background: transparent;
  place-items: center;
}

.room-history-panel__list {
  max-height: min(350px, calc(100vh - var(--room-overview-height) - 110px));
  overflow-y: auto;
}

.room-history-panel__list > div {
  display: grid;
  min-height: 42px;
  padding: 5px 12px;
  align-items: center;
  grid-template-columns: 94px 42px minmax(126px, 1fr) auto;
  gap: 7px;
  border-bottom: 1px solid #eef1f4;
  box-sizing: border-box;
}

.room-history-panel__list > div:nth-child(even) {
  background: #f8f9fb;
}

.room-history-period {
  font-size: 12px;
  font-weight: 700;
}

.room-history-time,
.room-history-panel__list small {
  color: #87919e;
  font-size: 11px;
  white-space: nowrap;
}

.room-history-numbers {
  display: flex;
  gap: 4px;
}

.room-history-numbers i {
  display: grid;
  width: 22px;
  height: 22px;
  color: #fff;
  background: #d05b4a;
  border-radius: 50%;
  place-items: center;
  font-size: 12px;
  font-style: normal;
  font-weight: 700;
}

.room-history-latest .room-history-numbers i {
  width: 20px;
  height: 20px;
  font-size: 11px;
}

.room-history-panel__empty {
  padding: 28px;
  color: #98a1ac;
  text-align: center;
}

.room-state-page {
  display: grid;
  width: 100%;
  height: 100%;
  place-items: center;
}

.room-state-page-error {
  align-content: center;
  gap: 14px;
  color: #666;
}

.room-state-page-error img {
  width: 58px;
  height: 58px;
  object-fit: contain;
}

.room-loader,
.room-loader::before,
.room-loader::after {
  width: 8px;
  height: 16px;
  background: #6b9dc8;
  animation: loading 1.4s infinite ease-in-out;
}

.room-loader {
  position: relative;
  animation-delay: 0.15s;
}

.room-loader::before,
.room-loader::after {
  position: absolute;
  top: 0;
  content: '';
}

.room-loader::before {
  left: -15px;
}

.room-loader::after {
  right: -15px;
  animation-delay: 0.3s;
}

.chat-stream {
  position: absolute;
  padding: 8px 0 24px;
  overflow: hidden auto;
  overscroll-behavior-y: contain;
  overflow-anchor: none;
  box-sizing: border-box;
  inset: calc(var(--room-overview-height) + env(safe-area-inset-top)) 0 var(--composer-height);
}

.chat-content {
  display: flow-root;
}

.new-message-tip {
  position: absolute;
  right: 30px;
  bottom: calc(var(--composer-height) + 6px);
  z-index: 7;
  min-height: 24px;
  padding: 0 8px 0 24px;
  font: inherit;
  font-size: 12px;
  font-weight: 700;
  line-height: 22px;
  color: #09bb07;
  background: #fff;
  border: 1px solid #e7e7e7;
  border-radius: 13px;
}

.new-message-tip span {
  position: absolute;
  top: 9px;
  left: 6px;
  width: 0;
  height: 0;
  margin: 0;
  overflow: hidden;
  border: 7px solid transparent;
  border-top-color: #09bb07;
  font-size: 0;
}

.command-panel {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
  padding: 5px;
}

.command-panel > button {
  min-width: 0;
  height: 34px;
  padding: 0 7px;
  overflow: hidden;
  border: 1px solid #d3d9e2;
  background: #fff;
  color: #111;
  font-weight: 700;
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-message {
  position: relative;
  display: flow-root;
  padding: 0 14px;
}

.chat-time {
  width: 100%;
  margin: 13px 0 7px;
  font-size: 12px;
  text-align: center;
}

.chat-time span {
  display: inline-block;
  padding: 2px 5px;
  color: #fff;
  background: #cecece;
  border-radius: 4px;
}

.chat-row {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 12px;
  margin-top: 20px;
}

.chat-message-member .chat-row {
  flex-direction: row-reverse;
}

.chat-avatar {
  width: 48px;
  height: 48px;
  background: #fff;
  border-radius: 4px;
  flex: 0 0 48px;
  object-fit: cover;
}

.chat-message-robot .chat-avatar {
  padding: 0;
  background: transparent;
}

.chat-body {
  position: relative;
  max-width: min(65%, 680px);
  min-width: 30px;
}

.chat-body h5 {
  height: 21px;
  margin: -1px 0 0;
  overflow: hidden;
  font-size: 14px;
  font-weight: 400;
  line-height: 21px;
  color: #6f6f6f;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-message-member .chat-body h5 {
  text-align: right;
}

.chat-bubble {
  position: relative;
  min-height: 30px;
  padding: 0;
  font-size: 16px;
  line-height: 18px;
  color: #333;
  background: #fff;
  border: 1px solid #d1d1d1;
  border-radius: 7px;
  box-sizing: border-box;
}

.chat-bubble::before,
.chat-bubble::after {
  position: absolute;
  top: 8px;
  width: 0;
  height: 0;
  border-style: solid;
  content: '';
}

.chat-message-robot .chat-bubble::before,
.chat-message-other .chat-bubble::before {
  top: 7px;
  left: -16px;
  border-color: transparent #d1d1d1 transparent transparent;
  border-width: 8px;
}

.chat-message-robot .chat-bubble::after,
.chat-message-other .chat-bubble::after {
  top: 5px;
  left: -16px;
  border-color: transparent #fff transparent transparent;
  border-width: 10px;
}

.chat-message-member .chat-bubble {
  color: #253f0f;
  background: #a1e85a;
  border-color: #84b559;
}

.chat-message-member .chat-bubble::before {
  top: 7px;
  right: -16px;
  border-color: transparent transparent transparent #84b559;
  border-width: 8px;
}

.chat-message-member .chat-bubble::after {
  top: 5px;
  right: -16px;
  border-color: transparent transparent transparent #a1e85a;
  border-width: 10px;
}

.chat-bubble pre {
  margin: 6px;
  font: 16px/18px monospace;
  word-break: break-word;
  white-space: pre-wrap;
  user-select: text;
}

.payout-current-suffix {
  color: var(--el-color-danger);
}

.chat-bubble pre.reference-receipt {
  margin-bottom: 0;
  font-family: monospace;
  font-weight: 400;
}

@media (width >= 900px) {
  .chat-message-receipt .chat-body,
  .chat-message-summary .chat-body {
    max-width: calc(100% - 60px);
  }

  .chat-message-receipt .chat-bubble pre.reference-receipt,
  .chat-message-summary .chat-bubble > pre {
    max-width: 100%;
    overflow-x: auto;
    white-space: pre;
  }
}

.chat-bubble pre.is-copyable {
  cursor: pointer;
}

:global(.room-copy-success .el-message-box__message) {
  justify-content: center;
  color: #00b83f;
  font-size: 17px;
}

:global(.room-copy-success .el-message-box__btns) {
  justify-content: center;
}

:global(.room-cancel-failure.el-message-box) {
  width: min(600px, calc(100vw - 32px));
  max-width: none;
  padding: 0;
  border: 0;
  border-radius: 16px;
  overflow: hidden;
  font-family: 'Times New Roman', SimSun, '宋体', serif;
}

:global(.room-cancel-failure .el-message-box__header) {
  display: none;
}

:global(.room-cancel-failure .el-message-box__content) {
  padding: 11px 20px 15px;
}

:global(.room-cancel-failure .el-message-box__message) {
  display: block;
  font-size: 28px;
  line-height: 36px;
  text-align: center;
}

:global(.room-cancel-failure .el-message-box__btns) {
  justify-content: center;
  padding: 19px 0 20px;
  border-top: 1px solid #eee;
}

:global(.room-cancel-failure .el-message-box__btns .el-button) {
  height: auto;
  padding: 0;
  border: 0;
  color: #00c800;
  background: transparent;
  font: 400 30px/40px 'Times New Roman', SimSun, '宋体', serif;
}

.cancel-link {
  display: block;
  margin: 18px 6px 6px;
  font: 400 16px/18px monospace;
}

.cancel-link {
  padding: 0;
  color: #ffa500;
  cursor: pointer;
  background: transparent;
  border: 0;
}

.amount-reply {
  display: grid;
  gap: 3px;
  min-width: 180px;
}

.amount-reply span {
  font-size: 13px;
  color: #666;
}

.chat-composer {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 5;
  padding-bottom: env(safe-area-inset-bottom);
  background: #f5f5f7;
  border-top: 1px solid #dadadc;
  box-sizing: border-box;
}

.composer-row {
  display: grid;
  min-height: 46px;
  grid-template-columns: 26px minmax(80px, 1fr) 50px 50px 26px;
  align-items: end;
  gap: 10px;
  padding: 7px 10px;
  box-sizing: border-box;
}

.composer-row.is-chat-only {
  grid-template-columns: minmax(80px, 1fr) 50px;
}

.composer-row textarea {
  width: 100%;
  max-height: 194px;
  min-height: 32px;
  padding: 6px 8px;
  overflow-y: auto;
  font-family: inherit;
  font-size: 16px;
  line-height: 18px;
  color: #202124 !important;
  caret-color: #202124;
  -webkit-text-fill-color: #202124 !important;
  color-scheme: light;
  background: #fff !important;
  border: 1px solid #dcdcde;
  border-radius: 8px;
  outline: none;
  box-sizing: border-box;
  resize: none;
}

.composer-row textarea::placeholder {
  color: #8a8f98 !important;
  opacity: 1;
  -webkit-text-fill-color: #8a8f98 !important;
}

.composer-row textarea:focus {
  border-color: #b8b8ba;
}

.keyboard-toggle,
.history-toggle {
  position: relative;
  width: 26px;
  height: 26px;
  padding: 0;
  margin-bottom: 2px;
  cursor: pointer;
  background: transparent;
  border: 1px solid #a7a7a9;
  border-radius: 50%;
}

.keyboard-toggle {
  display: block;
}

.keyboard-toggle span,
.keyboard-toggle span::after {
  position: absolute;
  width: 4px;
  height: 4px;
  background: #7f8085;
  border-radius: 2px;
}

.keyboard-toggle span {
  top: 6px;
}

.keyboard-toggle span:nth-child(1) { left: 4px; }
.keyboard-toggle span:nth-child(2) { left: 9px; }
.keyboard-toggle span:nth-child(3) { left: 14px; }
.keyboard-toggle span:nth-child(4) { left: 19px; }

.keyboard-toggle span::after {
  top: 5px;
  left: 0;
  content: '';
}

.keyboard-toggle::before {
  position: absolute;
  top: 18px;
  left: 50%;
  width: 12px;
  height: 3px;
  background: #7f8085;
  border-radius: 2px;
  content: '';
  transform: translateX(-50%);
}

.keyboard-toggle.is-active,
.history-toggle.is-active {
  border-color: darkorange;
}

.keyboard-toggle.is-active::before,
.keyboard-toggle.is-active span,
.keyboard-toggle.is-active span::after,
.history-toggle.is-active::before,
.history-toggle.is-active::after {
  background: #d2691e;
}

.history-toggle::before,
.history-toggle::after {
  position: absolute;
  top: 50%;
  left: 50%;
  background: #7f8085;
  content: '';
  transform: translate(-50%, -50%);
}

.history-toggle::before {
  width: 16px;
  height: 2px;
}

.history-toggle::after {
  width: 2px;
  height: 16px;
}

.fast-select,
.send-button {
  width: 50px;
  height: 26px;
  padding: 0;
  margin-bottom: 2px;
  font-weight: 700;
  color: #fff;
  cursor: pointer;
  background: #1aac19;
  border: 1px solid #1f8b1b;
  border-radius: 3px;
}

.send-button:disabled {
  opacity: 1;
  color: #fff;
  background: #1aac19;
  border-color: #1f8b1b;
}

.composer-panel {
  background: #d0d3dc;
  border-top: 1px solid #b9bcc4;
  box-sizing: border-box;
}

.virtual-keyboard {
  display: grid;
  gap: 5px;
  width: 100%;
  height: 190px;
  padding: 5px 2%;
  overflow: hidden;
  color-scheme: light;
  background: #d0d3dc;
  grid-template-rows: repeat(5, minmax(0, 1fr));
}

.keyboard-row {
  display: grid;
  grid-template-columns: repeat(9, minmax(0, 1fr));
  gap: 2%;
  min-width: 0;
}

.keyboard-row button {
  min-width: 0;
  min-height: 30px;
  padding: 0;
  overflow: hidden;
  font-size: 15px;
  font-weight: 700;
  color: #202124 !important;
  -webkit-text-fill-color: #202124 !important;
  cursor: pointer;
  background: #fff !important;
  border: 0;
  border-radius: 20%;
  box-shadow: none;
  text-overflow: clip;
  white-space: nowrap;
}

.keyboard-row button:active {
  background: darkorange !important;
}

.keyboard-row button.is-danger {
  color: #d90000 !important;
  -webkit-text-fill-color: #d90000 !important;
}

.keyboard-row button.is-accent {
  color: #3d2a00 !important;
  -webkit-text-fill-color: #3d2a00 !important;
  background: orange !important;
}

.quick-panel {
  padding: 12px;
}

.quick-options {
  display: grid;
  grid-template-columns: repeat(7, minmax(38px, 1fr));
  gap: 6px;
}

.quick-options button,
.quick-amount button,
.quick-amount input {
  height: 34px;
  background: #fff;
  border: 1px solid #b7bac2;
  border-radius: 4px;
}

.quick-options button.is-selected {
  color: #fff;
  background: #1aac19;
  border-color: #1f8b1b;
}

.quick-amount {
  display: grid;
  max-width: 420px;
  margin: 10px auto 0;
  grid-template-columns: 42px minmax(80px, 1fr) 42px 74px;
  gap: 6px;
}

.quick-amount input {
  min-width: 0;
  padding: 0 8px;
  text-align: center;
}

.quick-amount .quick-confirm {
  color: #fff;
  background: #1aac19;
  border-color: #1f8b1b;
}

.history-panel {
  display: grid;
  max-height: 350px;
  padding: 6px 2%;
  overflow-y: auto;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
}

.history-panel > button {
  display: flex;
  height: 34px;
  min-width: 0;
  padding: 0 8px;
  text-align: left;
  cursor: pointer;
  background: #fdffff;
  border: 0;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.history-panel > button span {
  color: #111;
  font-weight: 700;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-panel > button small {
  flex: none;
  color: #888;
}

.history-empty {
  padding: 24px;
  color: #777;
  text-align: center;
  grid-column: 1 / -1;
}

.scratch-launcher {
  position: absolute;
  z-index: 8;
  right: 0;
  width: 50px;
  height: 50px;
  padding: 0;
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 50%;
  box-sizing: border-box;
  box-shadow: none;
  touch-action: none;
  user-select: none;
}

.scratch-launcher img {
  display: block;
  width: 50px;
  height: 50px;
  border-radius: 50%;
}

.scratch-launcher.is-dragging {
  cursor: grabbing;
}

.draw-history-image {
  display: block;
  width: 381px;
  max-width: 95%;
  height: auto;
  margin: 5px auto;
}



@media (width <= 700px) {
  .chat-message {
    padding: 0 10px;
  }

  .composer-row {
    grid-template-columns: 28px minmax(48px, 1fr) 46px 46px 28px;
    gap: 6px;
    padding-right: 8px;
    padding-left: 8px;
  }

  .fast-select,
  .send-button {
    width: 46px;
  }

  .quick-options {
    grid-template-columns: repeat(4, minmax(42px, 1fr));
  }
}

@media (width <= 420px) {
  .room-overview__profile,
  .room-overview__market {
    padding-right: 9px;
    padding-left: 9px;
  }

  .room-overview__market {
    gap: 6px;
  }

  .room-history-panel__list > div {
    padding-right: 9px;
    padding-left: 9px;
    grid-template-columns: 94px 38px minmax(120px, 1fr);
    gap: 5px;
  }

  .room-history-panel__list small {
    display: none;
  }

  .composer-row {
    grid-template-columns: 28px minmax(52px, 1fr) 42px 42px 28px;
    gap: 4px;
  }

  .fast-select,
  .send-button {
    width: 42px;
    font-size: 13px;
  }

  .keyboard-row button {
    font-size: 13px;
  }
}

@media (width <= 350px) {
  .composer-row {
    grid-template-columns: 26px minmax(0, 1fr) 38px 38px 26px;
    gap: 3px;
    padding-right: 4px;
    padding-left: 4px;
  }

  .keyboard-toggle,
  .history-toggle {
    width: 26px;
    height: 26px;
  }

  .fast-select,
  .send-button {
    width: 38px;
    font-size: 12px;
  }

  .keyboard-row button {
    font-size: 12px;
  }

  .room-history-latest {
    grid-template-columns: auto auto auto minmax(0, 1fr) auto;
  }

  .room-history-label {
    display: none;
  }

  .room-overview__market {
    grid-template-columns: auto auto minmax(0, 1fr);
  }

  .room-countdown {
    overflow: hidden;
    text-align: right;
    text-overflow: ellipsis;
  }
}

@keyframes loading {
  0%,
  60%,
  100% {
    background: #dde2e7;
  }

  30% {
    background: #6b9dc8;
  }
}
</style>
