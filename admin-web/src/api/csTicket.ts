import { http } from '@/utils/http/axios'

export interface CsTicketItem {
  uuid: string
  ticketNo: string
  sessionUuid: string
  customerUuid: string
  customerNickname: string
  buyerId: string
  orderNo: string
  afterSaleNo: string
  source: 'CUSTOMER_OFFLINE' | 'AI_ESCALATION' | 'AGENT_TRANSFER' | string
  sourceLabel: string
  category: 'REFUND' | 'EXCHANGE' | 'LOGISTICS' | 'COMPLAINT' | 'INVOICE' | 'OTHER' | string
  categoryLabel: string
  priority: 'P1' | 'P2' | 'P3' | 'P4' | string
  status: 'OPEN' | 'ASSIGNED' | 'IN_PROGRESS' | 'PENDING_CUSTOMER' | 'RESOLVED' | 'CLOSED' | string
  statusLabel: string
  title: string
  description: string
  attachments: string[]
  assigneeUuid: string
  assigneeName: string
  slaDeadline?: string
  slaBreached: boolean
  slaWarning: boolean
  slaRemainingMinutes: number
  slaWarnedAt?: string
  resolution: string
  resolvedAt?: string
  closedAt?: string
  createTime?: string
  updateTime?: string
}

export interface CsTicketLogItem {
  uuid: string
  ticketUuid: string
  operatorType: 'SYSTEM' | 'AI' | 'AGENT' | 'CUSTOMER' | string
  operatorUuid: string
  operatorName: string
  action: string
  fromStatus: string
  toStatus: string
  content: string
  attachments: string[]
  createTime?: string
}

export interface CsTicketDetailResp {
  ticket: CsTicketItem
  logs: CsTicketLogItem[]
  allowedNextStatuses: string[]
}

export interface CsTicketStatsResp {
  totalCount: number
  openCount: number
  assignedCount: number
  inProgressCount: number
  pendingCustomerCount: number
  resolvedCount: number
  closedCount: number
  slaBreachedCount: number
  slaWarningCount: number
  todayCreatedCount: number
  todayResolvedCount: number
}

export interface CsTicketAssignee {
  userUuid: string
  displayName: string
  role: string
  workStatus: string
}

export function searchTickets(
  params: {
    status?: string
    priority?: string
    category?: string
    source?: string
    assigneeUuid?: string
    slaBreached?: boolean
    keyword?: string
  },
  currentPage = 1,
  pageSize = 20
) {
  return http.request({
    url: `/admin/cs/tickets/search?currentPage=${currentPage}&pageSize=${pageSize}`,
    method: 'POST',
    data: params,
  })
}

export function getTicketStats() {
  return http.request<CsTicketStatsResp>({
    url: '/admin/cs/tickets/stats',
    method: 'GET',
  })
}

export function listTicketAssignees() {
  return http.request<CsTicketAssignee[]>({
    url: '/admin/cs/tickets/assignees',
    method: 'GET',
  })
}

export function getTicketDetail(ticketUuid: string) {
  return http.request<CsTicketDetailResp>({
    url: `/admin/cs/tickets/${ticketUuid}`,
    method: 'GET',
  })
}

export function createTicket(data: {
  sessionUuid?: string
  orderNo?: string
  afterSaleNo?: string
  category: string
  priority: string
  title: string
  description?: string
  assigneeUuid?: string
  attachments?: string[]
}) {
  return http.request<CsTicketDetailResp>({
    url: '/admin/cs/tickets/create',
    method: 'POST',
    data,
  })
}

export function assignTicket(ticketUuid: string, data: { assigneeUuid: string; remark?: string }) {
  return http.request<CsTicketDetailResp>({
    url: `/admin/cs/tickets/${ticketUuid}/assign`,
    method: 'POST',
    data,
  })
}

export function updateTicketStatus(
  ticketUuid: string,
  data: { status: string; remark?: string; resolution?: string; attachments?: string[] }
) {
  return http.request<CsTicketDetailResp>({
    url: `/admin/cs/tickets/${ticketUuid}/status`,
    method: 'POST',
    data,
  })
}

export function replyTicket(ticketUuid: string, data: { content: string; attachments?: string[] }) {
  return http.request<CsTicketDetailResp>({
    url: `/admin/cs/tickets/${ticketUuid}/reply`,
    method: 'POST',
    data,
  })
}

export function triggerTicketSlaInspect() {
  return http.request<{ alertedCount: number }>({
    url: '/admin/cs/tickets/sla/inspect',
    method: 'POST',
  })
}
