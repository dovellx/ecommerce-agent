import { http } from '@/utils/http/axios'

export interface CsAgentProfileDto {
  uuid: string
  userUuid: string
  displayName: string
  workStatus: 'ONLINE' | 'BUSY' | 'BREAK' | 'OFFLINE'
  skillGroups: string[]
  maxConcurrent: number
  currentLoad: number
  lastHeartbeat?: string
  onlineWsConnected: boolean
}

export interface CsAgentSessionItemDto {
  uuid: string
  title: string
  status: 'AI_SERVING' | 'QUEUING' | 'AGENT_SERVING' | 'CLOSED'
  skillGroup: string
  assignedAgentUuid: string
  assignedAgentName: string
  customerUuid: string
  customerNickname: string
  externalBuyerId: string
  vipLevel: string
  channel: string
  intentCategory: string
  handoffReason: string
  aiSummary: string
  contextProductUuid: string
  contextOrderNo: string
  lastMessagePreview: string
  lastMessageTime?: string
  waitingSeconds: number
  queuePosition: number
  createTime?: string
}

export interface CsMessageDto {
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

export interface CsCopilotSuggestionItem {
  reply: string
  tag: string
  confidence: number
  refSources: Array<Record<string, any>>
}

export interface CsCopilotSuggestionDto {
  sessionUuid: string
  triggerMessageUuid?: string
  summary: string
  suggestions: CsCopilotSuggestionItem[]
  usedFastModel: boolean
  generatedAt?: string
}

export interface CsAgentSessionDetailDto {
  session: Record<string, any>
  customer?: {
    uuid: string
    externalBuyerId: string
    nickname: string
    phoneMasked: string
    vipLevel: string
    channel: string
    tags: string[]
  }
  buyerSemanticFacts: string[]
  buyerEpisodicEvents: string[]
  orders: Array<Record<string, any>>
  afterSales: Array<Record<string, any>>
  transferLogs: Array<{
    uuid: string
    fromType: string
    toType: string
    toSkillGroup: string
    reason: string
    createTime?: string
  }>
  aiSummary: string
}

export interface CsQuickReplyDto {
  uuid: string
  category: string
  shortcut: string
  title: string
  content: string
  scope: 'GLOBAL' | 'PERSONAL'
  ownerUserUuid: string
  useCount: number
  createTime?: string
  updateTime?: string
}

export interface CsQuickReplySaveReq {
  uuid?: string
  category: string
  shortcut: string
  title: string
  content: string
  scope?: 'GLOBAL' | 'PERSONAL'
}

export function buildAgentWsUrl(token: string): string {
  const apiPrefix = (import.meta.env.VITE_GLOB_API_URL || '/api').replace(/\/$/, '')
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  if (apiPrefix.startsWith('http://') || apiPrefix.startsWith('https://')) {
    const wsBase = apiPrefix.replace(/^http/, 'ws')
    return `${wsBase}/ws/agent?token=${encodeURIComponent(token)}`
  }
  return `${protocol}//${window.location.host}${apiPrefix}/ws/agent?token=${encodeURIComponent(
    token
  )}`
}

export function resolveCsMediaUrl(url?: string): string {
  if (!url) return ''
  if (url.startsWith('http://') || url.startsWith('https://') || url.startsWith('data:')) {
    return url
  }
  const apiPrefix = (import.meta.env.VITE_GLOB_API_URL || '/api').replace(/\/$/, '')
  if (url.startsWith(apiPrefix + '/')) return url
  return `${apiPrefix}${url.startsWith('/') ? url : '/' + url}`
}

export default {
  getProfile() {
    return http.request({ url: '/admin/cs/agent/profile', method: 'get' })
  },
  updateStatus(data: { workStatus: string; skillGroups?: string[]; maxConcurrent?: number }) {
    return http.request({ url: '/admin/cs/agent/status', method: 'post', data })
  },
  heartbeat() {
    return http.request({ url: '/admin/cs/agent/heartbeat', method: 'post' })
  },
  listOnlineAgents() {
    return http.request({ url: '/admin/cs/agent/online-agents', method: 'get' })
  },
  listActiveSessions(all = false) {
    return http.request({ url: `/admin/cs/agent/sessions/active?all=${all}`, method: 'get' })
  },
  listQueuedSessions(skillGroup?: string) {
    const qs = skillGroup ? `?skillGroup=${encodeURIComponent(skillGroup)}` : ''
    return http.request({ url: `/admin/cs/agent/sessions/queue${qs}`, method: 'get' })
  },
  getSessionDetail(sessionUuid: string) {
    return http.request({ url: `/admin/cs/agent/sessions/${sessionUuid}/detail`, method: 'get' })
  },
  listSessionMessages(sessionUuid: string, currentPage = 1, pageSize = 100) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/messages?currentPage=${currentPage}&pageSize=${pageSize}`,
      method: 'get',
    })
  },
  sendAgentMessage(
    sessionUuid: string,
    data: { msgType?: string; content: string; payload?: Record<string, any> }
  ) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/messages`,
      method: 'post',
      data,
    })
  },
  claimSession(sessionUuid: string) {
    return http.request({ url: `/admin/cs/agent/sessions/${sessionUuid}/claim`, method: 'post' })
  },
  transferSession(
    sessionUuid: string,
    data: { targetAgentUuid?: string; targetSkillGroup?: string; reason?: string }
  ) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/transfer`,
      method: 'post',
      data,
    })
  },
  releaseToAi(sessionUuid: string, reason?: string) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/release-ai`,
      method: 'post',
      data: { reason: reason || '' },
    })
  },
  closeSession(sessionUuid: string) {
    return http.request({ url: `/admin/cs/agent/sessions/${sessionUuid}/close`, method: 'post' })
  },
  generateCopilotSummary(sessionUuid: string) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/copilot/summary`,
      method: 'post',
      timeout: 30000,
    })
  },
  generateCopilotSuggestions(sessionUuid: string, latestMessage?: string) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/copilot/suggest`,
      method: 'post',
      data: { latestMessage: latestMessage || '' },
      timeout: 30000,
    })
  },
  createTicketDraft(
    sessionUuid: string,
    data: {
      category?: string
      priority?: string
      title: string
      description?: string
      orderNo?: string
    }
  ) {
    return http.request({
      url: `/admin/cs/agent/sessions/${sessionUuid}/ticket-draft`,
      method: 'post',
      data,
    })
  },
  uploadChatImage(file: File) {
    const formData = new FormData()
    formData.append('file', file)
    return http.request({
      url: '/admin/cs/agent/upload-image',
      method: 'post',
      data: formData,
      timeout: 60000,
    })
  },
  listQuickReplies(params?: { scope?: string; category?: string; keyword?: string }) {
    const qs = new URLSearchParams()
    if (params?.scope) qs.set('scope', params.scope)
    if (params?.category) qs.set('category', params.category)
    if (params?.keyword) qs.set('keyword', params.keyword)
    const suffix = qs.toString() ? `?${qs.toString()}` : ''
    return http.request({ url: `/admin/cs/quick-replies${suffix}`, method: 'get' })
  },
  saveQuickReply(data: CsQuickReplySaveReq) {
    return http.request({ url: '/admin/cs/quick-replies/save', method: 'post', data })
  },
  deleteQuickReply(uuid: string) {
    return http.request({ url: `/admin/cs/quick-replies/${uuid}/del`, method: 'post' })
  },
  useQuickReply(uuid: string) {
    return http.request({ url: `/admin/cs/quick-replies/${uuid}/use`, method: 'post' })
  },
}
