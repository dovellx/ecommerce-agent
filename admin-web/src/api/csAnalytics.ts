import { http } from '@/utils/http/axios'

export interface CsAnalyticsOverview {
  days: number
  totalSessions: number
  aiResolvedSessions: number
  aiResolutionRate: number
  handoffSessions: number
  handoffRate: number
  activeSessions: number
  closedSessions: number
  avgFirstResponseMs: number
  avgHandleTimeSeconds: number
  csatAvgScore: number
  csatTotalCount: number
  csatPositiveRate: number
  csatDistribution: Array<{ score: number; count: number }>
  totalTickets: number
  openTickets: number
  resolvedTickets: number
  slaBreachedTickets: number
  ticketResolutionRate: number
  ticketSlaComplianceRate: number
  totalInputTokens: number
  totalOutputTokens: number
  totalTokens: number
  avgTokensPerSession: number
  estimatedTokenCostYuan: number
  costPerSessionYuan: number
  dailyTrends: Array<{
    date: string
    totalSessions: number
    aiResolvedSessions: number
    handoffSessions: number
    ticketCreated: number
    avgFrtMs: number
    totalTokens: number
  }>
  intentDistribution: Array<{ name: string; label: string; value: number }>
  ticketCategoryDistribution: Array<{ name: string; label: string; value: number }>
  skillGroupDistribution: Array<{ name: string; label: string; value: number }>
}

export interface CsQualitySessionItem {
  sessionUuid: string
  customerUuid: string
  customerNickname: string
  buyerId: string
  title: string
  status: string
  intentCategory: string
  skillGroup: string
  csatScore?: number | null
  csatComment?: string
  firstResponseMs?: number
  messageCount: number
  dislikeCount: number
  kbMissedCount: number
  minKbScore?: number | null
  handoffReason?: string
  aiSummary?: string
  lastMessageTime?: string
  createTime?: string
}

export interface CsMissedQuestionCluster {
  clusterKey: string
  question: string
  occurrenceCount: number
  dislikeCount: number
  missedCount: number
  lowConfidenceCount: number
  avgKbScore: number
  sampleSessionUuid: string
  sampleCustomerMessageUuid: string
  sampleAiMessageUuid: string
  sampleAiReply: string
  sampleAgentReply: string
  alreadyPromoted: boolean
  lastSeenAt?: string
}

export interface CsPromoteFaqReq {
  kbUuid?: string
  docUuid?: string
  question: string
  extraQuestions?: string[]
  answer: string
  sourceSessionUuid?: string
  sourceMessageUuid?: string
}

export interface CsPromoteFaqResp {
  kbUuid: string
  kbTitle: string
  docUuid: string
  docTitle: string
  answerSegmentUuid: string
  questionUuids: string[]
  indexingTriggered: boolean
  message: string
}

export function getCsAnalyticsOverview(days = 7) {
  return http.request<CsAnalyticsOverview>({
    url: `/admin/cs/analytics/overview?days=${days}`,
    method: 'GET',
  })
}

export function searchQualitySessions(
  params: {
    filterType?: string
    intentCategory?: string
    status?: string
    keyword?: string
    days?: number
  },
  currentPage = 1,
  pageSize = 20
) {
  return http.request({
    url: `/admin/cs/quality/sessions/search?currentPage=${currentPage}&pageSize=${pageSize}`,
    method: 'POST',
    data: params,
  })
}

export function listQualitySessionMessages(sessionUuid: string) {
  return http.request({
    url: `/admin/cs/quality/sessions/${sessionUuid}/messages`,
    method: 'GET',
  })
}

export function listMissedQuestions(days = 30, topN = 20) {
  return http.request<CsMissedQuestionCluster[]>({
    url: `/admin/cs/quality/missed-questions?days=${days}&topN=${topN}`,
    method: 'GET',
  })
}

export function promoteQuestionToFaq(data: CsPromoteFaqReq) {
  return http.request<CsPromoteFaqResp>({
    url: '/admin/cs/quality/promote-faq',
    method: 'POST',
    data,
  })
}
