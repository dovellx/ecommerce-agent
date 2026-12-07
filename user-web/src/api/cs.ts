import request, { VISITOR_TOKEN_STORAGE_KEY } from '@/utils/request/axios'

export interface BaseResponse<T = any> {
  success: boolean
  code?: string
  message?: string
  data: T
}

export interface CsVisitorInfo {
  uuid: string
  visitorToken?: string
  externalBuyerId: string
  nickname: string
  phoneMasked: string
  vipLevel: 'NORMAL' | 'SILVER' | 'GOLD' | 'VIP' | string
  channel: 'WEB' | 'WIDGET' | string
  tags: string[]
  lastActiveTime?: string
}

export interface CsDemoBuyer {
  externalBuyerId: string
  nickname: string
  phoneMasked: string
  vipLevel: string
  tags: string[]
  description?: string
}

export interface CsBotPublicInfo {
  uuid: string
  name: string
  avatar: string
  welcomeMessage: string
  quickQuestions: string[]
}

export interface CsSessionInfo {
  uuid: string
  botUuid: string
  botName: string
  customerUuid: string
  title: string
  status: 'AI_SERVING' | 'QUEUING' | 'AGENT_SERVING' | 'CLOSED'
  skillGroup: string
  assignedAgentUuid: string
  intentCategory: string
  contextProductUuid: string
  contextOrderNo: string
  aiSummary: string
  handoffReason: string
  csatScore?: number | null
  csatComment?: string
  firstResponseMs?: number
  lastMessageTime?: string
  closedAt?: string
  createTime?: string
}

export interface CsMessageInfo {
  uuid: string
  sessionUuid: string
  senderType: 'CUSTOMER' | 'AI' | 'AGENT' | 'SYSTEM'
  senderUuid: string
  msgType:
  | 'TEXT'
  | 'IMAGE'
  | 'AUDIO'
  | 'CARD_PRODUCT'
  | 'CARD_ORDER'
  | 'CARD_LOGISTICS'
  | 'CARD_ACTION_CONFIRM'
  | 'CARD_CSAT'
  | 'SYSTEM_EVENT'
  content: string
  payload?: Record<string, any>
  refSources?: Array<Record<string, any>>
  toolCalls?: Array<Record<string, any>>
  feedback?: 'NONE' | 'LIKE' | 'DISLIKE'
  isHitKb?: boolean
  kbTopScore?: number
  createTime?: string
}

export interface CsChatTurnInfo {
  customerMessage: CsMessageInfo
  replyMessages: CsMessageInfo[]
  sessionUuid: string
  sessionStatus: CsSessionInfo['status']
  intentCategory: string
  faqFastHit: boolean
  handoffSuggested: boolean
  suggestTicket: boolean
  handoffReason: string
  skillGroup: string
  confidenceScore: number
  sentimentScore: number
  elapsedMs: number
}

export interface CsQueueStatusInfo {
  sessionUuid: string
  status: string
  skillGroup: string
  position: number
  queueLength: number
  estimatedWaitSeconds: number
  assignedAgentUuid: string
  assignedAgentName: string
  onlineAgentCount: number
  suggestTicket: boolean
  reason: string
}

export interface CsActionConfirmInfo {
  actionToken: string
  actionType: string
  status: 'EXECUTED' | 'CANCELLED' | string
  idempotentReplay: boolean
  sessionUuid: string
  orderNo: string
  message: string
  requiresHumanReview: boolean
  suggestHandoff: boolean
  suggestTicket: boolean
  riskReasons?: string[]
  resultData?: Record<string, any>
  systemMessage?: CsMessageInfo
  executedAt?: string
}

export interface EcProductItem {
  uuid: string
  spuCode: string
  title: string
  category: string
  brand: string
  price: number
  originalPrice?: number
  stock: number
  highlights: string
  support7dayReturn: boolean
  warrantyMonths: number
  imageUrl: string
  status: string
  skus?: Array<{
    uuid: string
    skuCode: string
    skuName: string
    price: number
    stock: number
  }>
}

export interface EcOrderItem {
  uuid: string
  orderNo: string
  status: string
  totalAmount: number
  payAmount: number
  receiverName: string
  receiverPhone: string
  shippingAddress: string
  paidAt?: string
  shippedAt?: string
  deliveredAt?: string
  items?: Array<{
    productUuid: string
    skuUuid: string
    productTitle: string
    skuName: string
    imageUrl: string
    unitPrice: number
    quantity: number
    support7dayReturn: boolean
  }>
}

export interface EcLogisticsInfo {
  orderUuid: string
  orderNo: string
  carrierCode: string
  carrierName: string
  trackingNo: string
  status: string
  exceptionReason?: string
  estimatedDelivery?: string
  tracks?: Array<{
    time: string
    location: string
    description: string
  }>
}

export interface EcAfterSaleItem {
  uuid: string
  afterSaleNo: string
  orderNo: string
  type: string
  reason: string
  refundAmount: number
  status: string
  auditRemark?: string
  createTime?: string
}

export interface CsTicketLogItem {
  uuid: string
  ticketUuid: string
  operatorType: string
  operatorUuid: string
  operatorName: string
  action: string
  fromStatus: string
  toStatus: string
  content: string
  attachments?: string[]
  createTime?: string
}

export interface CsTicketItem {
  uuid: string
  ticketNo: string
  sessionUuid: string
  customerUuid: string
  buyerId: string
  orderNo: string
  afterSaleNo: string
  source: string
  sourceLabel: string
  category: string
  categoryLabel: string
  priority: string
  status: string
  statusLabel: string
  title: string
  description: string
  attachments: string[]
  assigneeName: string
  slaDeadline?: string
  slaBreached: boolean
  slaWarning: boolean
  slaRemainingMinutes: number
  resolution: string
  resolvedAt?: string
  closedAt?: string
  createTime?: string
  updateTime?: string
}

export interface CsTicketDetailInfo {
  ticket: CsTicketItem
  logs: CsTicketLogItem[]
  allowedNextStatuses: string[]
}

export function resolveCsMediaUrl(url?: string): string {
  if (!url)
    return ''
  if (url.startsWith('http://') || url.startsWith('https://') || url.startsWith('data:'))
    return url
  const apiBase = (import.meta.env.VITE_GLOB_API_URL || '/api').replace(/\/$/, '')
  if (url.startsWith(`${apiBase}/`))
    return url
  return `${apiBase}${url.startsWith('/') ? url : `/${url}`}`
}

export function buildCustomerWsUrl(visitorToken: string): string {
  const apiBase = (import.meta.env.VITE_GLOB_API_URL || '/api').replace(/\/$/, '')
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  if (apiBase.startsWith('http://') || apiBase.startsWith('https://')) {
    const wsBase = apiBase.replace(/^http/, 'ws')
    return `${wsBase}/ws/customer?token=${encodeURIComponent(visitorToken)}`
  }
  return `${protocol}//${window.location.host}${apiBase}/ws/customer?token=${encodeURIComponent(visitorToken)}`
}

async function unwrap<T>(promise: Promise<{ data: BaseResponse<T> }>): Promise<BaseResponse<T>> {
  const res = await promise
  return res.data
}

const csApi = {
  issueOrResumeVisitor(payload?: {
    visitorToken?: string
    externalBuyerId?: string
    nickname?: string
    channel?: 'WEB' | 'WIDGET'
  }) {
    return unwrap<CsVisitorInfo>(request.post('/cs/api/auth/visitor', payload || {}))
  },

  getVisitorMe() {
    return unwrap<CsVisitorInfo>(request.get('/cs/api/visitor/me'))
  },

  listDemoBuyers() {
    return unwrap<CsDemoBuyer[]>(request.get('/cs/api/visitor/demo-buyers'))
  },

  bindBuyer(payload: { externalBuyerId?: string; nickname?: string }) {
    return unwrap<CsVisitorInfo>(request.post('/cs/api/visitor/bind-buyer', payload))
  },

  getDefaultBot() {
    return unwrap<CsBotPublicInfo>(request.get('/cs/api/visitor/bot/default'))
  },

  createSession(payload?: {
    botUuid?: string
    title?: string
    contextProductUuid?: string
    contextOrderNo?: string
  }) {
    return unwrap<CsSessionInfo>(request.post('/cs/api/sessions', payload || {}))
  },

  listSessions(status?: string, currentPage = 1, pageSize = 20) {
    return unwrap<{ records: CsSessionInfo[]; total: number }>(
      request.get('/cs/api/sessions', { params: { status, currentPage, pageSize } }),
    )
  },

  getSession(sessionUuid: string) {
    return unwrap<CsSessionInfo>(request.get(`/cs/api/sessions/${sessionUuid}`))
  },

  closeSession(sessionUuid: string) {
    return unwrap<CsSessionInfo>(request.post(`/cs/api/sessions/${sessionUuid}/close`))
  },

  submitCsat(sessionUuid: string, payload: { score: number; comment?: string }) {
    return unwrap<CsSessionInfo>(request.post(`/cs/api/sessions/${sessionUuid}/csat`, payload))
  },

  listMessages(sessionUuid: string, currentPage = 1, pageSize = 100) {
    return unwrap<{ records: CsMessageInfo[]; total: number }>(
      request.get(`/cs/api/sessions/${sessionUuid}/messages`, { params: { currentPage, pageSize } }),
    )
  },

  sendMessage(
    sessionUuid: string,
    payload: {
      msgType?: string
      content: string
      payload?: Record<string, any>
      images?: string[]
      contextProductUuid?: string
      contextOrderNo?: string
      triggerAi?: boolean
    },
  ) {
    return unwrap<CsChatTurnInfo>(request.post(`/cs/api/sessions/${sessionUuid}/messages`, payload))
  },

  submitFeedback(sessionUuid: string, messageUuid: string, feedback: 'NONE' | 'LIKE' | 'DISLIKE') {
    return unwrap<CsMessageInfo>(
      request.post(`/cs/api/sessions/${sessionUuid}/messages/${messageUuid}/feedback`, { feedback }),
    )
  },

  requestHandoff(sessionUuid: string, payload?: { skillGroup?: string; reason?: string }) {
    return unwrap<CsQueueStatusInfo>(
      request.post(`/cs/api/sessions/${sessionUuid}/handoff`, payload || {}),
    )
  },

  cancelHandoff(sessionUuid: string) {
    return unwrap<CsSessionInfo>(request.post(`/cs/api/sessions/${sessionUuid}/handoff/cancel`))
  },

  getQueueStatus(sessionUuid: string) {
    return unwrap<CsQueueStatusInfo>(request.get(`/cs/api/sessions/${sessionUuid}/queue`))
  },

  confirmAction(payload: { actionToken: string; decision: 'CONFIRM' | 'CANCEL' }) {
    return unwrap<CsActionConfirmInfo>(request.post('/cs/api/actions/confirm', payload))
  },

  listProducts(params?: { keyword?: string; category?: string; currentPage?: number; pageSize?: number }) {
    return unwrap<{ records: EcProductItem[]; total: number }>(
      request.get('/cs/api/ec/products', { params }),
    )
  },

  listMyOrders(params?: { status?: string; currentPage?: number; pageSize?: number }) {
    return unwrap<{ records: EcOrderItem[]; total: number }>(
      request.get('/cs/api/ec/orders', { params }),
    )
  },

  getMyLogistics(orderNo: string) {
    return unwrap<EcLogisticsInfo>(request.get(`/cs/api/ec/orders/${encodeURIComponent(orderNo)}/logistics`))
  },

  listMyAfterSales(orderNo?: string) {
    return unwrap<EcAfterSaleItem[]>(
      request.get('/cs/api/ec/after-sales', { params: orderNo ? { orderNo } : {} }),
    )
  },

  createTicket(payload: {
    sessionUuid?: string
    orderNo?: string
    source?: string
    category?: string
    priority?: string
    title: string
    description?: string
    attachments?: string[]
  }) {
    return unwrap<CsTicketDetailInfo>(request.post('/cs/api/tickets', payload))
  },

  listMyTickets(params?: { status?: string; currentPage?: number; pageSize?: number }) {
    return unwrap<{ records: CsTicketItem[]; total: number }>(
      request.get('/cs/api/tickets', { params }),
    )
  },

  getMyTicketDetail(ticketUuid: string) {
    return unwrap<CsTicketDetailInfo>(request.get(`/cs/api/tickets/${ticketUuid}`))
  },

  replyMyTicket(ticketUuid: string, payload: { content: string; attachments?: string[] }) {
    return unwrap<CsTicketDetailInfo>(request.post(`/cs/api/tickets/${ticketUuid}/reply`, payload))
  },

  uploadImage(file: File) {
    const formData = new FormData()
    formData.append('file', file)
    return unwrap<{ uuid: string; url: string }>(
      request.post('/cs/api/files/image/upload', formData),
    )
  },

  uploadAudio(file: File) {
    const formData = new FormData()
    formData.append('file', file)
    return unwrap<{ uuid: string; url: string; transcript?: string }>(
      request.post('/cs/api/files/upload', formData),
    )
  },

  saveVisitorToken(token: string) {
    if (token)
      window.localStorage.setItem(VISITOR_TOKEN_STORAGE_KEY, token)
  },

  getStoredVisitorToken(): string {
    return window.localStorage.getItem(VISITOR_TOKEN_STORAGE_KEY) || ''
  },
}

export default csApi
