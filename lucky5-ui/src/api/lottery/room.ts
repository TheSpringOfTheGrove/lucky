export interface RoomCredential {
  tenantId: number
  uid?: string
  openId: string
  fp?: string
  roomMode?: 'GROUP' | 'PRIVATE'
}

export interface RoomBetItem {
  id: string
  play: string
  selection: string
  amount: number
  odds: number
  won: boolean | null
  payout: number
}

export interface RoomOrder {
  id: string
  period: string
  content: string
  amount: number
  win: number
  status: string
  createdAt: string
  itemCount: number
  items: RoomBetItem[]
  processing?: boolean
  cancelable?: boolean
}

export interface RoomAmountRecord {
  id: string
  member?: string
  recordSource?: 'PLAYER' | 'AUTO_PROXY'
  type: string
  amount: number
  status: string
  remark: string
  createdAt: string
  auditedAt: string | null
}

export type MartingaleStatus =
  | 'DRAFT'
  | 'RUNNING'
  | 'PAUSED'
  | 'REVIEW'
  | 'STOPPING'
  | 'STOPPED'
  | 'FINISHED'

export interface RoomMartingaleExecution {
  id: string
  period: string
  simulation: boolean
  stepNo: number
  perBetAmount: number
  totalAmount: number
  status: string
  outcome: string
  orderId: string
  error: string
  createdAt: string
}

export interface RoomMartingalePlan {
  id: string
  content: string
  baseAmount: number
  itemCount: number
  winPolicy: 'STOP' | 'NEXT' | 'RESET'
  multiplier: number
  maxExecutions: number
  endPolicy: 'STOP' | 'RESET'
  simulationEnabled: boolean
  simulationCount: number
  simulationCompleted: number
  amounts: number[]
  status: MartingaleStatus
  currentStep: number
  cycleExecuted: number
  totalExecuted: number
  reason: string
  createdAt: string
  executions: RoomMartingaleExecution[]
}

export interface RoomDraw {
  period: string
  result: string
  numbers: string[]
  valid?: boolean
  bigSmall: string
  oddEven: string
  dragonTiger: string
  status: string
  drawTime: string
  settledAt: string
}

export interface RoomSession {
  member: {
    id: string
    name: string
    balance: number
    totalBet: number
    profitLoss: number
    avatar: number
  }
  room: {
    name: string
    announcement: string
    mode: 'GROUP' | 'PRIVATE'
    modeName: string
    open: boolean
    online: number
    bettingEnabled: boolean
    cancelEnabled: boolean
    features: {
      groupImage: boolean
      privateImage: boolean
      prizeCard: boolean
      imageBold: boolean
      linkToCode: boolean
    }
  }
  suggestedPeriod: string
  issue: {
    currentPeriod: string
    status: string
    remainingSeconds: number
    nextPeriod: string
    serverTime: string | number | null
    drawTime: string | number | null
    bettingCutoffTime?: string | number | null
    sourceStale?: boolean
    pendingPeriod?: string
    pendingDrawTime?: string | number | null
    pendingResult?: string
    pendingStatus?: string
  }
  issueTransitions: Array<{
    id: number
    period: string
    status: 'OPEN' | 'CLOSED'
    summary: string
    createdAt: string
  }>
  draws: RoomDraw[]
  orders: RoomOrder[]
  amountRecords: RoomAmountRecord[]
  messages: Array<{
    id: number
    memberId: string | null
    member: string
    period: string
    content: string
    status: string
    orderId: string | null
    drawImage?: string
    error: string
    reply: string
    commandType: string
    messageType: 'PLAYER' | 'AUTO_PROXY'
    adminTransfer?: boolean
    own: boolean
    memberAvatar?: number
    createdAt: string
    /** 玩家原始指令的发送时间；后续机器人回复更新不会改变该时间。 */
    sentAt?: string | null
    /** 仅机器人回复使用的最后修改时间。 */
    replyUpdatedAt?: string | null
  }>
  quickCommands: Array<{
    id: string
    label: string
    content: string
  }>
}

export type RoomDrawState = Pick<RoomSession, 'suggestedPeriod' | 'issue' | 'draws'>

export type RoomBetReply = Pick<
  RoomSession['messages'][number],
  'id' | 'orderId' | 'status' | 'reply' | 'replyUpdatedAt'
> & {
  processing: boolean
}

interface ApiEnvelope<T> {
  code: number
  data: T
  msg?: string
  message?: string
}

const request = async <T>(url: string, options?: RequestInit) => {
  const response = await fetch(url, {
    ...options,
    // Room replies are live state. Never allow a browser, proxy, or service worker to replay a stale session.
    cache: 'no-store',
    headers: {
      'Content-Type': 'application/json',
      'Cache-Control': 'no-cache, no-store, max-age=0',
      ...options?.headers
    }
  })
  const result = (await response.json()) as ApiEnvelope<T>
  if (!response.ok || result.code !== 0) {
    throw new Error(result.msg || result.message || '请求失败')
  }
  return result.data
}

const credentialQuery = (credential: RoomCredential) => {
  const query = new URLSearchParams({
    tenantId: String(credential.tenantId),
    openId: credential.openId
  })
  if (credential.uid) query.set('uid', credential.uid)
  if (credential.fp) query.set('fp', credential.fp)
  if (credential.roomMode) query.set('roomMode', credential.roomMode)
  return query.toString()
}

export const roomDrawImageSrc = (credential: RoomCredential, image: string) =>
  image.startsWith('/app-api/lottery/room/messages/')
    ? `${image}?${credentialQuery(credential)}`
    : image

const normalizeDraw = (draw: RoomDraw): RoomDraw => {
  const source =
    Array.isArray(draw.numbers) && draw.numbers.length ? draw.numbers.join('') : draw.result || ''
  return { ...draw, numbers: (source.match(/\d/g) || []).slice(0, 5) }
}

export const getRoomSessionApi = async (credential: RoomCredential) => {
  const session = await request<RoomSession>(
    `/app-api/lottery/room/session?${credentialQuery(credential)}&_=${Date.now()}`
  )
  return { ...session, draws: (session.draws || []).map(normalizeDraw) }
}

export const getRoomDrawStateApi = async (credential: RoomCredential) => {
  const state = await request<RoomDrawState>(
    `/app-api/lottery/room/draw-state?${credentialQuery(credential)}`
  )
  return { ...state, draws: (state.draws || []).map(normalizeDraw) }
}

export const getRoomDrawPushKeyApi = () => request<string>('/app-api/lottery/room/draw-push/key')

export const updateRoomDrawPushApi = (
  action: 'status' | 'subscribe' | 'unsubscribe',
  credential: RoomCredential,
  subscription: PushSubscription
) => {
  const { keys } = subscription.toJSON()
  return request<boolean>(`/app-api/lottery/room/draw-push/${action}`, {
    method: 'POST',
    body: JSON.stringify({ ...credential, endpoint: subscription.endpoint, ...keys })
  })
}

export const getRoomMessageHistoryApi = async (credential: RoomCredential, beforeId: number) =>
  request<{ messages: RoomSession['messages']; hasMore: boolean }>(
    `/app-api/lottery/room/messages/history?${credentialQuery(credential)}&beforeId=${beforeId}`
  )

export const getRoomBetRepliesApi = (credential: RoomCredential, messageIds: number[]) =>
  request<RoomBetReply[]>(
    `/app-api/lottery/room/messages/bet-replies?${credentialQuery(credential)}&messageIds=${messageIds.slice(-5).join(',')}`
  )

export const placeRoomBetApi = (
  credential: RoomCredential,
  data: { period: string; content: string; externalId: string; sentAt?: number }
) =>
  request<{ orderId: string; balance: number }>('/app-api/lottery/room/bets', {
    method: 'POST',
    body: JSON.stringify({ ...credential, ...data })
  })

export const previewRoomBetApi = (credential: RoomCredential, content: string) =>
  request<{ count: number; total: number; selections: string[]; selectionsTruncated?: boolean }>(
    '/app-api/lottery/room/bets/preview',
    {
      method: 'POST',
      body: JSON.stringify({ ...credential, content })
    }
  )

export const previewRoomMartingaleApi = (credential: RoomCredential, content: string) =>
  request<{
    content: string
    count: number
    baseAmount: number
    totalAmount: number
    selectionHash: string
    selections: string[]
    selectionsTruncated: boolean
    amounts: number[]
  }>('/app-api/lottery/room/martingales/preview', {
    method: 'POST',
    body: JSON.stringify({ ...credential, content })
  })

export interface RoomMartingaleSave {
  id?: string
  content: string
  winPolicy: 'STOP' | 'NEXT' | 'RESET'
  multiplier: number
  maxExecutions: number
  endPolicy: 'STOP' | 'RESET'
  simulationEnabled: boolean
  simulationCount: number
  amounts: number[]
}

export const saveRoomMartingaleApi = (
  credential: RoomCredential,
  data: RoomMartingaleSave
) =>
  request<RoomMartingalePlan>('/app-api/lottery/room/martingales', {
    method: 'POST',
    body: JSON.stringify({ ...credential, ...data })
  })

export const getRoomMartingalesApi = (credential: RoomCredential) =>
  request<RoomMartingalePlan[]>(
    `/app-api/lottery/room/martingales?${credentialQuery(credential)}&_=${Date.now()}`
  )

export const controlRoomMartingaleApi = (
  credential: RoomCredential,
  id: string,
  action: 'START' | 'PAUSE' | 'RESUME' | 'STOP'
) =>
  request<RoomMartingalePlan>(
    `/app-api/lottery/room/martingales/${encodeURIComponent(id)}/control`,
    { method: 'POST', body: JSON.stringify({ ...credential, action }) }
  )

export const deleteRoomMartingaleApi = (credential: RoomCredential, id: string) =>
  request<boolean>(`/app-api/lottery/room/martingales/${encodeURIComponent(id)}/delete`, {
    method: 'POST',
    body: JSON.stringify(credential)
  })

export const sendRoomMessageApi = (
  credential: RoomCredential,
  data: { period?: string; content: string; externalId: string; sentAt?: number }
) =>
  request<{
    messageId: number
    reply: string
    commandType: string
    orderId?: string
    period?: string
    result?: string
    drawImage?: string
  }>(
    '/app-api/lottery/room/messages',
    {
      method: 'POST',
      body: JSON.stringify({ ...credential, ...data })
    }
  )

export const createRoomAmountRequestApi = (
  credential: RoomCredential,
  data: { type: '上分' | '下分'; amount: number; remark: string }
) =>
  request<{ id: string }>('/app-api/lottery/room/amount-requests', {
    method: 'POST',
    body: JSON.stringify({ ...credential, ...data })
  })

export const cancelRoomOrderApi = (credential: RoomCredential, orderId: string) =>
  request<{ id: string; status: string; refunded: number }>(
    `/app-api/lottery/room/orders/${encodeURIComponent(orderId)}/cancel`,
    {
      method: 'POST',
      body: JSON.stringify(credential)
    }
  )
