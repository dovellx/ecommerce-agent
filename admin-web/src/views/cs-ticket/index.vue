<template>
  <div class="cs-ticket-center space-y-3">
    <!-- Top SLA & Status KPI Cards -->
    <n-grid cols="2 s:3 m:6" responsive="screen" :x-gap="12" :y-gap="12">
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">工单总量</div>
          <div class="text-2xl font-bold text-slate-800 mt-1">{{ stats.totalCount }}</div>
          <div class="text-[11px] text-gray-400 mt-1">今日新建 {{ stats.todayCreatedCount }}</div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">待分配 / 已分配</div>
          <div class="text-2xl font-bold text-amber-600 mt-1">
            {{ stats.openCount + stats.assignedCount }}
          </div>
          <div class="text-[11px] text-gray-400 mt-1">
            待分配 {{ stats.openCount }} · 已分配 {{ stats.assignedCount }}
          </div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">处理中</div>
          <div class="text-2xl font-bold text-blue-600 mt-1">{{ stats.inProgressCount }}</div>
          <div class="text-[11px] text-gray-400 mt-1">
            待买家反馈 {{ stats.pendingCustomerCount }}
          </div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">已解决 / 已关闭</div>
          <div class="text-2xl font-bold text-emerald-600 mt-1">
            {{ stats.resolvedCount + stats.closedCount }}
          </div>
          <div class="text-[11px] text-gray-400 mt-1">今日解决 {{ stats.todayResolvedCount }}</div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">SLA 临期预警</div>
          <div class="text-2xl font-bold text-orange-500 mt-1">{{ stats.slaWarningCount }}</div>
          <div class="text-[11px] text-gray-400 mt-1">距截止 ≤ 30 分钟</div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false">
          <div class="text-xs text-gray-500">SLA 已超时</div>
          <div class="text-2xl font-bold text-rose-600 mt-1">{{ stats.slaBreachedCount }}</div>
          <div class="text-[11px] text-rose-400 mt-1">需优先升级处理</div>
        </n-card>
      </n-grid-item>
    </n-grid>

    <!-- Search & Action Toolbar -->
    <n-card size="small" :bordered="false">
      <div class="flex flex-wrap items-center gap-2 justify-between">
        <div class="flex flex-wrap items-center gap-2">
          <n-input
            v-model:value="filters.keyword"
            placeholder="搜索工单号 / 标题 / 订单号 / 买家ID"
            clearable
            style="width: 240px"
            @keydown.enter="handleSearch(1)"
          />
          <n-select
            v-model:value="filters.status"
            placeholder="状态"
            clearable
            :options="statusOptions"
            style="width: 130px"
            @update:value="handleSearch(1)"
          />
          <n-select
            v-model:value="filters.priority"
            placeholder="优先级"
            clearable
            :options="priorityOptions"
            style="width: 120px"
            @update:value="handleSearch(1)"
          />
          <n-select
            v-model:value="filters.category"
            placeholder="类型"
            clearable
            :options="categoryOptions"
            style="width: 130px"
            @update:value="handleSearch(1)"
          />
          <n-select
            v-model:value="filters.source"
            placeholder="来源入口"
            clearable
            :options="sourceOptions"
            style="width: 150px"
            @update:value="handleSearch(1)"
          />
          <n-checkbox v-model:checked="filters.slaBreached" @update:checked="handleSearch(1)">
            仅看 SLA 超时
          </n-checkbox>
          <n-button type="primary" size="small" @click="handleSearch(1)">查询</n-button>
          <n-button size="small" @click="resetFilters">重置</n-button>
        </div>
        <div class="flex items-center gap-2">
          <n-button
            v-if="canInspectSla"
            size="small"
            secondary
            type="warning"
            :loading="inspectingSla"
            @click="handleInspectSla"
          >
            立即 SLA 巡检
          </n-button>
          <n-button size="small" type="primary" @click="openCreateModal">新建工单</n-button>
        </div>
      </div>
    </n-card>

    <!-- Tickets Table -->
    <n-card size="small" :bordered="false">
      <n-data-table
        :columns="columns"
        :data="tickets"
        :loading="loading"
        :row-key="(row: CsTicketItem) => row.uuid"
        :scroll-x="1280"
        size="small"
      />
      <div class="flex justify-end mt-3">
        <n-pagination
          v-model:page="pagination.page"
          v-model:page-size="pagination.pageSize"
          :item-count="pagination.total"
          show-size-picker
          :page-sizes="[10, 20, 50]"
          @update:page="handleSearch"
          @update:page-size="
            (size) => {
              pagination.pageSize = size
              handleSearch(1)
            }
          "
        />
      </div>
    </n-card>

    <!-- Create Ticket Modal -->
    <n-modal
      v-model:show="showCreateModal"
      preset="card"
      title="新建客服工单"
      style="width: 560px"
      :bordered="false"
    >
      <n-form :model="createForm" label-placement="left" label-width="86">
        <n-form-item label="工单标题" required>
          <n-input v-model:value="createForm.title" placeholder="例如：订单物流丢件赔付核实" />
        </n-form-item>
        <n-form-item label="类型与优先级">
          <div class="flex gap-2 w-full">
            <n-select v-model:value="createForm.category" :options="categoryOptions" />
            <n-select v-model:value="createForm.priority" :options="priorityOptions" />
          </div>
        </n-form-item>
        <n-form-item label="关联订单号">
          <n-input v-model:value="createForm.orderNo" placeholder="可选，如 ORD202611280008" />
        </n-form-item>
        <n-form-item label="指派处理人">
          <n-select
            v-model:value="createForm.assigneeUuid"
            :options="assigneeOptions"
            placeholder="默认指派给当前登录人"
            clearable
          />
        </n-form-item>
        <n-form-item label="问题描述">
          <n-input
            v-model:value="createForm.description"
            type="textarea"
            :rows="4"
            placeholder="详细说明买家诉求、订单背景及核查要点"
          />
        </n-form-item>
      </n-form>
      <template #footer>
        <div class="flex justify-end gap-2">
          <n-button @click="showCreateModal = false">取消</n-button>
          <n-button type="primary" :loading="creating" @click="submitCreateTicket">
            提交创建
          </n-button>
        </div>
      </template>
    </n-modal>

    <!-- Ticket Detail & Workflow Drawer -->
    <n-drawer v-model:show="showDetailDrawer" :width="640" placement="right">
      <n-drawer-content
        v-if="detailData"
        :title="`工单详情 · ${detailData.ticket.ticketNo}`"
        closable
      >
        <div class="space-y-4">
          <!-- Ticket Header Info -->
          <div class="rounded-lg bg-slate-50 border border-gray-200 p-3 space-y-2">
            <div class="flex items-center justify-between gap-2">
              <div class="text-base font-bold text-slate-800">{{ detailData.ticket.title }}</div>
              <n-space size="small">
                <n-tag size="small" :type="priorityTagType(detailData.ticket.priority)">
                  {{ detailData.ticket.priority }}
                </n-tag>
                <n-tag size="small" :type="statusTagType(detailData.ticket.status)">
                  {{ detailData.ticket.statusLabel }}
                </n-tag>
              </n-space>
            </div>
            <div class="text-xs text-gray-600 whitespace-pre-wrap leading-relaxed">
              {{ detailData.ticket.description || '暂无详细描述' }}
            </div>
            <div
              class="grid grid-cols-2 gap-y-1.5 text-xs text-gray-500 pt-2 border-t border-gray-200"
            >
              <div>来源入口：{{ detailData.ticket.sourceLabel }}</div>
              <div>工单分类：{{ detailData.ticket.categoryLabel }}</div>
              <div>
                关联买家：{{ detailData.ticket.customerNickname || '匿名访客' }}
                {{ detailData.ticket.buyerId ? `(${detailData.ticket.buyerId})` : '' }}
              </div>
              <div>关联订单：{{ detailData.ticket.orderNo || '-' }}</div>
              <div>当前处理人：{{ detailData.ticket.assigneeName || '未分配' }}</div>
              <div>
                SLA 截止：
                <span
                  :class="
                    detailData.ticket.slaBreached
                      ? 'text-rose-600 font-semibold'
                      : detailData.ticket.slaWarning
                      ? 'text-orange-500 font-semibold'
                      : 'text-gray-700'
                  "
                >
                  {{ detailData.ticket.slaDeadline || '-' }}
                  {{
                    detailData.ticket.slaBreached
                      ? '（已超时）'
                      : detailData.ticket.slaWarning
                      ? '（临期预警）'
                      : ''
                  }}
                </span>
              </div>
            </div>

            <div
              v-if="detailData.ticket.attachments && detailData.ticket.attachments.length > 0"
              class="pt-2 border-t border-gray-200"
            >
              <div class="text-xs font-medium text-gray-600 mb-1.5">
                会话/凭证附件 ({{ detailData.ticket.attachments.length }})
              </div>
              <div class="flex flex-wrap gap-2">
                <n-image
                  v-for="(att, idx) in detailData.ticket.attachments"
                  :key="idx"
                  :src="resolveMediaUrl(att)"
                  width="76"
                  height="76"
                  object-fit="cover"
                  class="rounded border border-gray-200"
                />
              </div>
            </div>

            <div
              v-if="detailData.ticket.resolution"
              class="rounded bg-emerald-50 border border-emerald-200 p-2 text-xs text-emerald-800"
            >
              <strong>处理结论：</strong>{{ detailData.ticket.resolution }}
            </div>
          </div>

          <!-- Workflow Operations -->
          <div
            v-if="detailData.ticket.status !== 'CLOSED'"
            class="rounded-lg border border-gray-200 p-3 space-y-3"
          >
            <div class="text-xs font-semibold text-slate-700">
              工单流转与指派（变更将实时推送买家卡片）
            </div>

            <!-- Assign Row -->
            <div class="flex items-center gap-2">
              <n-select
                v-model:value="assignForm.assigneeUuid"
                size="small"
                :options="assigneeOptions"
                placeholder="选择处理坐席/运营"
                style="width: 220px"
              />
              <n-input
                v-model:value="assignForm.remark"
                size="small"
                placeholder="指派备注（可选）"
              />
              <n-button
                size="small"
                secondary
                type="info"
                :loading="updating"
                @click="handleAssign"
              >
                指派
              </n-button>
            </div>

            <!-- Status Transition Row -->
            <div
              v-if="detailData.allowedNextStatuses.length > 0"
              class="space-y-2 pt-2 border-t border-gray-100"
            >
              <div class="flex items-center gap-2">
                <n-select
                  v-model:value="statusForm.status"
                  size="small"
                  :options="allowedStatusOptions"
                  placeholder="选择目标流转状态"
                  style="width: 180px"
                />
                <n-input
                  v-model:value="statusForm.remark"
                  size="small"
                  placeholder="填写流转说明（实时回推买家）"
                />
                <n-button
                  size="small"
                  type="primary"
                  :loading="updating"
                  @click="handleUpdateStatus"
                >
                  更新状态
                </n-button>
              </div>
              <n-input
                v-if="statusForm.status === 'RESOLVED' || statusForm.status === 'CLOSED'"
                v-model:value="statusForm.resolution"
                type="textarea"
                :rows="2"
                size="small"
                placeholder="填写最终处理方案/结案结论（将展示在买家「我的工单」中）"
              />
            </div>

            <!-- Reply Progress Row -->
            <div class="flex items-start gap-2 pt-2 border-t border-gray-100">
              <n-input
                v-model:value="replyContent"
                type="textarea"
                :rows="2"
                size="small"
                placeholder="追加处理进展说明（同步推送买家消息卡片）"
              />
              <n-button
                size="small"
                type="success"
                secondary
                :loading="updating"
                @click="handleReply"
              >
                发送进展
              </n-button>
            </div>
          </div>

          <!-- Timeline Logs -->
          <div class="space-y-2">
            <div class="text-xs font-semibold text-slate-700">
              处理时间线 ({{ detailData.logs.length }})
            </div>
            <n-timeline>
              <n-timeline-item
                v-for="item in detailData.logs"
                :key="item.uuid"
                :type="logTimelineType(item.action)"
                :title="`${item.operatorName || item.operatorType} · ${actionLabel(item.action)}`"
                :time="item.createTime || ''"
              >
                <div class="text-xs text-gray-700 whitespace-pre-wrap">{{ item.content }}</div>
                <div
                  v-if="item.fromStatus && item.toStatus && item.fromStatus !== item.toStatus"
                  class="text-[11px] text-gray-400 mt-0.5"
                >
                  状态变更：{{ item.fromStatus }} → {{ item.toStatus }}
                </div>
              </n-timeline-item>
            </n-timeline>
          </div>
        </div>
      </n-drawer-content>
    </n-drawer>
  </div>
</template>

<script lang="ts" setup>
  import { computed, h, onMounted, reactive, ref } from 'vue'
  import { NButton, NTag, useMessage } from 'naive-ui'
  import type { DataTableColumns } from 'naive-ui'
  import {
    assignTicket,
    createTicket,
    getTicketDetail,
    getTicketStats,
    listTicketAssignees,
    replyTicket,
    searchTickets,
    triggerTicketSlaInspect,
    updateTicketStatus,
    type CsTicketAssignee,
    type CsTicketDetailResp,
    type CsTicketItem,
    type CsTicketStatsResp,
  } from '@/api/csTicket'
  import { useUserStore } from '@/store/modules/user'
  import { RoleEnum } from '@/enums/roleEnum'

  const message = useMessage()
  const userStore = useUserStore()

  const canInspectSla = computed(() =>
    [RoleEnum.ADMIN, RoleEnum.OPERATOR].includes(userStore.getRole as RoleEnum)
  )

  const loading = ref(false)
  const inspectingSla = ref(false)
  const tickets = ref<CsTicketItem[]>([])
  const assignees = ref<CsTicketAssignee[]>([])
  const pagination = reactive({ page: 1, pageSize: 15, total: 0 })

  const stats = reactive<CsTicketStatsResp>({
    totalCount: 0,
    openCount: 0,
    assignedCount: 0,
    inProgressCount: 0,
    pendingCustomerCount: 0,
    resolvedCount: 0,
    closedCount: 0,
    slaBreachedCount: 0,
    slaWarningCount: 0,
    todayCreatedCount: 0,
    todayResolvedCount: 0,
  })

  const filters = reactive({
    keyword: '',
    status: null as string | null,
    priority: null as string | null,
    category: null as string | null,
    source: null as string | null,
    slaBreached: false,
  })

  const statusOptions = [
    { label: '待分配 (OPEN)', value: 'OPEN' },
    { label: '已分配 (ASSIGNED)', value: 'ASSIGNED' },
    { label: '处理中 (IN_PROGRESS)', value: 'IN_PROGRESS' },
    { label: '待买家反馈', value: 'PENDING_CUSTOMER' },
    { label: '已解决 (RESOLVED)', value: 'RESOLVED' },
    { label: '已关闭 (CLOSED)', value: 'CLOSED' },
  ]

  const priorityOptions = [
    { label: 'P1 紧急 (2h)', value: 'P1' },
    { label: 'P2 高优 (8h)', value: 'P2' },
    { label: 'P3 普通 (24h)', value: 'P3' },
    { label: 'P4 低优 (48h)', value: 'P4' },
  ]

  const categoryOptions = [
    { label: '退款售后', value: 'REFUND' },
    { label: '换货/补发', value: 'EXCHANGE' },
    { label: '物流催件/丢件', value: 'LOGISTICS' },
    { label: '服务投诉', value: 'COMPLAINT' },
    { label: '发票税务', value: 'INVOICE' },
    { label: '其他咨询', value: 'OTHER' },
  ]

  const sourceOptions = [
    { label: '买家离线/排队留言', value: 'CUSTOMER_OFFLINE' },
    { label: 'AI 复杂售后升级', value: 'AI_ESCALATION' },
    { label: '坐席一键转单', value: 'AGENT_TRANSFER' },
  ]

  const assigneeOptions = computed(() =>
    assignees.value.map((a) => ({
      label: `${a.displayName} (${a.role})`,
      value: a.userUuid,
    }))
  )

  const showCreateModal = ref(false)
  const creating = ref(false)
  const createForm = reactive({
    title: '',
    category: 'REFUND',
    priority: 'P2',
    orderNo: '',
    assigneeUuid: null as string | null,
    description: '',
  })

  const showDetailDrawer = ref(false)
  const detailData = ref<CsTicketDetailResp | null>(null)
  const updating = ref(false)
  const assignForm = reactive({ assigneeUuid: null as string | null, remark: '' })
  const statusForm = reactive({ status: null as string | null, remark: '', resolution: '' })
  const replyContent = ref('')

  const statusLabelMap: Record<string, string> = {
    OPEN: '待分配',
    ASSIGNED: '已分配',
    IN_PROGRESS: '处理中',
    PENDING_CUSTOMER: '待买家反馈',
    RESOLVED: '已解决',
    CLOSED: '已关闭',
  }

  const allowedStatusOptions = computed(() =>
    (detailData.value?.allowedNextStatuses || []).map((st) => ({
      label: `${statusLabelMap[st] || st} (${st})`,
      value: st,
    }))
  )

  function priorityTagType(p: string): 'error' | 'warning' | 'info' | 'default' {
    if (p === 'P1') return 'error'
    if (p === 'P2') return 'warning'
    if (p === 'P3') return 'info'
    return 'default'
  }

  function statusTagType(st: string): 'warning' | 'info' | 'success' | 'default' | 'error' {
    switch (st) {
      case 'OPEN':
        return 'warning'
      case 'ASSIGNED':
      case 'IN_PROGRESS':
        return 'info'
      case 'PENDING_CUSTOMER':
        return 'error'
      case 'RESOLVED':
        return 'success'
      default:
        return 'default'
    }
  }

  function logTimelineType(action: string): 'error' | 'warning' | 'success' | 'info' | 'default' {
    if (action === 'SLA_BREACHED') return 'error'
    if (action === 'SLA_WARNING') return 'warning'
    if (action === 'RESOLVED' || action === 'CLOSED') return 'success'
    if (action === 'CREATED' || action === 'ASSIGNED') return 'info'
    return 'default'
  }

  function actionLabel(action: string): string {
    const map: Record<string, string> = {
      CREATED: '创建工单',
      ASSIGNED: '指派处理人',
      STATUS_CHANGED: '更新状态',
      AGENT_REPLY: '客服进展回复',
      CUSTOMER_REPLY: '买家补充回复',
      SLA_WARNING: 'SLA 临期预警',
      SLA_BREACHED: 'SLA 超时告警',
      RESOLVED: '标记已解决',
      CLOSED: '结案关闭',
    }
    return map[action] || action
  }

  function resolveMediaUrl(url: string): string {
    if (!url) return ''
    if (url.startsWith('http://') || url.startsWith('https://')) return url
    const base = (import.meta.env.VITE_GLOB_API_URL || '/api').replace(/\/$/, '')
    return url.startsWith(`${base}/`) ? url : `${base}${url.startsWith('/') ? url : `/${url}`}`
  }

  const columns: DataTableColumns<CsTicketItem> = [
    {
      title: '工单号',
      key: 'ticketNo',
      width: 175,
      render: (row) => h('span', { class: 'font-mono font-medium text-xs' }, row.ticketNo),
    },
    {
      title: '优先级',
      key: 'priority',
      width: 75,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: priorityTagType(row.priority), bordered: false },
          { default: () => row.priority }
        ),
    },
    {
      title: '标题 / 关联订单',
      key: 'title',
      minWidth: 230,
      render: (row) =>
        h('div', { class: 'space-y-0.5' }, [
          h('div', { class: 'font-medium text-slate-800 text-xs' }, row.title),
          h(
            'div',
            { class: 'text-[11px] text-gray-400' },
            `${row.categoryLabel} · ${row.sourceLabel}${
              row.orderNo ? ` · 订单 ${row.orderNo}` : ''
            }`
          ),
        ]),
    },
    {
      title: '买家',
      key: 'buyerId',
      width: 130,
      render: (row) =>
        h(
          'div',
          { class: 'text-xs' },
          row.customerNickname
            ? `${row.customerNickname}${row.buyerId ? ` (${row.buyerId})` : ''}`
            : row.buyerId || '匿名访客'
        ),
    },
    {
      title: '状态',
      key: 'status',
      width: 108,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: statusTagType(row.status) },
          { default: () => row.statusLabel || row.status }
        ),
    },
    {
      title: '处理人',
      key: 'assigneeName',
      width: 110,
      render: (row) => h('span', { class: 'text-xs' }, row.assigneeName || '待分配'),
    },
    {
      title: 'SLA 状态',
      key: 'slaDeadline',
      width: 170,
      render: (row) => {
        if (row.status === 'RESOLVED' || row.status === 'CLOSED') {
          return h(
            NTag,
            { size: 'small', type: 'success', bordered: false },
            { default: () => '已达标/办结' }
          )
        }
        if (row.slaBreached) {
          return h(NTag, { size: 'small', type: 'error' }, { default: () => 'SLA 已超时' })
        }
        if (row.slaWarning) {
          return h(
            NTag,
            { size: 'small', type: 'warning' },
            { default: () => `剩 ${Math.max(1, row.slaRemainingMinutes)} 分钟` }
          )
        }
        return h('span', { class: 'text-xs text-gray-500' }, row.slaDeadline || '-')
      },
    },
    {
      title: '操作',
      key: 'actions',
      width: 96,
      fixed: 'right',
      render: (row) =>
        h(
          NButton,
          { size: 'tiny', type: 'primary', secondary: true, onClick: () => openDetail(row.uuid) },
          { default: () => '处理/详情' }
        ),
    },
  ]

  async function loadStats() {
    try {
      const res: any = await getTicketStats()
      if (res?.data) {
        Object.assign(stats, res.data)
      }
    } catch {
      // ignore
    }
  }

  async function loadAssignees() {
    try {
      const res: any = await listTicketAssignees()
      assignees.value = res?.data || []
    } catch {
      assignees.value = []
    }
  }

  async function handleSearch(page = pagination.page) {
    pagination.page = page
    loading.value = true
    try {
      const res: any = await searchTickets(
        {
          keyword: filters.keyword.trim() || undefined,
          status: filters.status || undefined,
          priority: filters.priority || undefined,
          category: filters.category || undefined,
          source: filters.source || undefined,
          slaBreached: filters.slaBreached ? true : undefined,
        },
        pagination.page,
        pagination.pageSize
      )
      tickets.value = res?.data?.records || []
      pagination.total = Number(res?.data?.total || 0)
    } finally {
      loading.value = false
    }
  }

  function resetFilters() {
    filters.keyword = ''
    filters.status = null
    filters.priority = null
    filters.category = null
    filters.source = null
    filters.slaBreached = false
    handleSearch(1)
  }

  function openCreateModal() {
    createForm.title = ''
    createForm.category = 'REFUND'
    createForm.priority = 'P2'
    createForm.orderNo = ''
    createForm.assigneeUuid = null
    createForm.description = ''
    showCreateModal.value = true
  }

  async function submitCreateTicket() {
    if (!createForm.title.trim()) {
      message.warning('请填写工单标题')
      return
    }
    creating.value = true
    try {
      const res: any = await createTicket({
        title: createForm.title.trim(),
        category: createForm.category,
        priority: createForm.priority,
        orderNo: createForm.orderNo.trim() || undefined,
        assigneeUuid: createForm.assigneeUuid || undefined,
        description: createForm.description.trim() || undefined,
      })
      if (res?.data?.ticket) {
        message.success(`工单 ${res.data.ticket.ticketNo} 已创建`)
        showCreateModal.value = false
        await Promise.all([handleSearch(1), loadStats()])
      }
    } finally {
      creating.value = false
    }
  }

  async function openDetail(ticketUuid: string) {
    const res: any = await getTicketDetail(ticketUuid)
    if (res?.data) {
      detailData.value = res.data
      assignForm.assigneeUuid = res.data.ticket.assigneeUuid || null
      assignForm.remark = ''
      statusForm.status = res.data.allowedNextStatuses?.[0] || null
      statusForm.remark = ''
      statusForm.resolution = res.data.ticket.resolution || ''
      replyContent.value = ''
      showDetailDrawer.value = true
    }
  }

  async function handleAssign() {
    if (!detailData.value || !assignForm.assigneeUuid) {
      message.warning('请选择处理人')
      return
    }
    updating.value = true
    try {
      const res: any = await assignTicket(detailData.value.ticket.uuid, {
        assigneeUuid: assignForm.assigneeUuid,
        remark: assignForm.remark.trim() || undefined,
      })
      if (res?.data) {
        detailData.value = res.data
        assignForm.remark = ''
        message.success('指派成功并已通知买家')
        await Promise.all([handleSearch(), loadStats()])
      }
    } finally {
      updating.value = false
    }
  }

  async function handleUpdateStatus() {
    if (!detailData.value || !statusForm.status) {
      message.warning('请选择目标流转状态')
      return
    }
    updating.value = true
    try {
      const res: any = await updateTicketStatus(detailData.value.ticket.uuid, {
        status: statusForm.status,
        remark: statusForm.remark.trim() || undefined,
        resolution: statusForm.resolution.trim() || undefined,
      })
      if (res?.data) {
        detailData.value = res.data
        statusForm.status = res.data.allowedNextStatuses?.[0] || null
        statusForm.remark = ''
        message.success('工单状态已更新并实时推送买家')
        await Promise.all([handleSearch(), loadStats()])
      }
    } finally {
      updating.value = false
    }
  }

  async function handleReply() {
    if (!detailData.value || !replyContent.value.trim()) {
      message.warning('请填写进展回复内容')
      return
    }
    updating.value = true
    try {
      const res: any = await replyTicket(detailData.value.ticket.uuid, {
        content: replyContent.value.trim(),
      })
      if (res?.data) {
        detailData.value = res.data
        replyContent.value = ''
        message.success('进展已记录并推送至买家会话')
      }
    } finally {
      updating.value = false
    }
  }

  async function handleInspectSla() {
    inspectingSla.value = true
    try {
      const res: any = await triggerTicketSlaInspect()
      const count = res?.data?.alertedCount ?? 0
      message.info(`SLA 巡检完成，本次触发预警/超时告警 ${count} 条`)
      await Promise.all([handleSearch(), loadStats()])
    } finally {
      inspectingSla.value = false
    }
  }

  onMounted(async () => {
    await Promise.all([loadStats(), loadAssignees(), handleSearch(1)])
  })
</script>
