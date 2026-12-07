<template>
  <div class="cs-quality-page space-y-3">
    <n-card size="small" :bordered="false">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div class="text-base font-bold text-slate-800">会话质检复盘与知识飞轮</div>
          <div class="text-xs text-gray-500">
            按差评 / 点踩 / 低置信度 / 未命中筛选历史会话，聚合高频未命中问题 Top N，一键沉淀为 FAQ
            问答对并触发向量索引
          </div>
        </div>
        <div class="flex items-center gap-2">
          <n-select
            v-model:value="daysWindow"
            size="small"
            :options="daysOptions"
            style="width: 120px"
            @update:value="refreshAll"
          />
          <n-button size="small" secondary type="primary" @click="refreshAll">刷新数据</n-button>
        </div>
      </div>
    </n-card>

    <n-card size="small" :bordered="false">
      <n-tabs v-model:value="activeTab" type="line">
        <!-- Tab 1: High-Frequency Missed / Disliked Questions (Knowledge Flywheel) -->
        <n-tab-pane
          name="flywheel"
          :tab="`高频未命中 / 差评问题 Top N (${missedQuestions.length})`"
        >
          <div class="mb-3 flex items-center justify-between">
            <div class="text-xs text-gray-500">
              系统自动配对未命中知识库（isHitKb=false）、低置信度（&lt;0.55）或遭买家点踩的 AI
              回复及其对应买家原问，按频次与差评权重排序。
            </div>
            <n-button size="small" type="primary" secondary @click="openPromoteModal()">
              手动沉淀 FAQ
            </n-button>
          </div>
          <n-data-table
            :columns="missedColumns"
            :data="missedQuestions"
            :loading="loadingMissed"
            :row-key="(r: CsMissedQuestionCluster) => r.clusterKey"
            :scroll-x="1100"
            size="small"
          />
        </n-tab-pane>

        <!-- Tab 2: Historical Session Quality Inspection -->
        <n-tab-pane name="sessions" tab="历史会话质检复盘">
          <div class="flex flex-wrap items-center gap-2 mb-3">
            <n-radio-group
              v-model:value="sessionFilters.filterType"
              size="small"
              @update:value="loadSessions(1)"
            >
              <n-radio-button value="ALL">全部会话</n-radio-button>
              <n-radio-button value="LOW_CSAT">差评 (CSAT ≤ 2)</n-radio-button>
              <n-radio-button value="DISLIKED">含点踩回复</n-radio-button>
              <n-radio-button value="LOW_CONFIDENCE">低置信度 (&lt;0.55)</n-radio-button>
              <n-radio-button value="KB_MISSED">知识库未命中</n-radio-button>
            </n-radio-group>
            <n-select
              v-model:value="sessionFilters.intentCategory"
              size="small"
              clearable
              placeholder="意图分类"
              :options="intentOptions"
              style="width: 140px"
              @update:value="loadSessions(1)"
            />
            <n-input
              v-model:value="sessionFilters.keyword"
              size="small"
              clearable
              placeholder="搜索买家 / 订单 / 聊天内容"
              style="width: 220px"
              @keydown.enter="loadSessions(1)"
            />
            <n-button size="small" type="primary" @click="loadSessions(1)">筛选</n-button>
          </div>

          <n-data-table
            :columns="sessionColumns"
            :data="qaSessions"
            :loading="loadingSessions"
            :row-key="(r: CsQualitySessionItem) => r.sessionUuid"
            :scroll-x="1180"
            size="small"
          />
          <div class="flex justify-end mt-3">
            <n-pagination
              v-model:page="sessionPagination.page"
              v-model:page-size="sessionPagination.pageSize"
              :item-count="sessionPagination.total"
              show-size-picker
              :page-sizes="[10, 20, 50]"
              @update:page="loadSessions"
              @update:page-size="
                (s) => {
                  sessionPagination.pageSize = s
                  loadSessions(1)
                }
              "
            />
          </div>
        </n-tab-pane>
      </n-tabs>
    </n-card>

    <!-- Session Transcript QA Review Drawer -->
    <n-drawer v-model:show="showTranscriptDrawer" :width="680" placement="right">
      <n-drawer-content
        v-if="inspectingSession"
        :title="`会话质检复盘 · ${inspectingSession.title || inspectingSession.sessionUuid}`"
        closable
      >
        <div class="space-y-3">
          <div
            class="rounded-lg bg-slate-50 border border-gray-200 p-3 text-xs grid grid-cols-2 gap-2"
          >
            <div>
              买家：{{ inspectingSession.customerNickname || '匿名访客' }}
              {{ inspectingSession.buyerId ? `(${inspectingSession.buyerId})` : '' }}
            </div>
            <div>意图分类：{{ inspectingSession.intentCategory || '-' }}</div>
            <div>
              满意度：
              <span v-if="inspectingSession.csatScore" class="font-semibold text-amber-600">
                {{ inspectingSession.csatScore }} 星 {{ inspectingSession.csatComment || '' }}
              </span>
              <span v-else class="text-gray-400">未评价</span>
            </div>
            <div>
              点踩 {{ inspectingSession.dislikeCount }} 次 · 未命中
              {{ inspectingSession.kbMissedCount }} 次
            </div>
          </div>

          <n-spin :show="loadingMessages">
            <div class="space-y-2.5">
              <div
                v-for="(msg, idx) in transcriptMessages"
                :key="msg.uuid"
                class="rounded-lg border p-3 text-xs space-y-1.5"
                :class="
                  msg.feedback === 'DISLIKE'
                    ? 'border-rose-300 bg-rose-50/40'
                    : msg.senderType === 'CUSTOMER'
                    ? 'border-blue-200 bg-blue-50/30'
                    : msg.senderType === 'AGENT'
                    ? 'border-emerald-200 bg-emerald-50/30'
                    : 'border-gray-200 bg-white'
                "
              >
                <div class="flex items-center justify-between gap-2">
                  <div class="flex items-center gap-1.5">
                    <n-tag size="tiny" :type="senderTagType(msg.senderType)">
                      {{ senderLabel(msg.senderType) }}
                    </n-tag>
                    <n-tag size="tiny" :bordered="false">{{ msg.msgType }}</n-tag>
                    <n-tag
                      v-if="msg.senderType === 'AI' && msg.msgType === 'TEXT'"
                      size="tiny"
                      :type="msg.isHitKb ? 'success' : 'warning'"
                      :bordered="false"
                    >
                      {{
                        msg.isHitKb
                          ? `命中 KB (${Number(msg.kbTopScore || 0).toFixed(2)})`
                          : `未命中 KB (${Number(msg.kbTopScore || 0).toFixed(2)})`
                      }}
                    </n-tag>
                    <n-tag v-if="msg.feedback === 'DISLIKE'" size="tiny" type="error">
                      买家点踩
                    </n-tag>
                    <n-tag v-else-if="msg.feedback === 'LIKE'" size="tiny" type="success">
                      买家点赞
                    </n-tag>
                    <n-tag
                      v-if="msg.payload && msg.payload.promotedToFaq"
                      size="tiny"
                      type="success"
                      :bordered="false"
                    >
                      已沉淀 FAQ
                    </n-tag>
                  </div>
                  <div class="flex items-center gap-2">
                    <span class="text-[11px] text-gray-400">{{ msg.createTime }}</span>
                    <n-button
                      v-if="
                        (msg.senderType === 'AI' || msg.senderType === 'AGENT') &&
                        msg.msgType === 'TEXT'
                      "
                      size="tiny"
                      type="primary"
                      secondary
                      @click="promoteFromTranscriptMessage(msg, idx)"
                    >
                      沉淀为 FAQ
                    </n-button>
                  </div>
                </div>
                <div class="text-slate-800 whitespace-pre-wrap leading-relaxed">
                  {{ msg.content }}
                </div>
              </div>
            </div>
          </n-spin>
        </div>
      </n-drawer-content>
    </n-drawer>

    <!-- One-Click Promote to FAQ Modal -->
    <n-modal
      v-model:show="showPromoteModal"
      preset="card"
      title="一键沉淀为知识库 FAQ 问答对（自动触发向量索引）"
      style="width: 600px"
      :bordered="false"
    >
      <n-form :model="promoteForm" label-placement="top" size="small">
        <n-form-item label="目标知识库" required>
          <n-select
            v-model:value="promoteForm.kbUuid"
            :options="kbOptions"
            placeholder="留空则默认写入默认客服机器人绑定的首个知识库"
            clearable
            filterable
          />
        </n-form-item>
        <n-form-item label="标准问法（主问题）" required>
          <n-input
            v-model:value="promoteForm.question"
            placeholder="例如：跨境/生鲜商品签收后出现破损如何赔付？"
          />
        </n-form-item>
        <n-form-item label="相似扩展问法（每行一条，可选）">
          <n-input
            v-model:value="promoteForm.extraQuestionsText"
            type="textarea"
            :rows="2"
            placeholder="每行输入一种买家常见问法，可显著提升 L2 FAQ 快筛命中率"
          />
        </n-form-item>
        <n-form-item label="官方标准答案" required>
          <n-input
            v-model:value="promoteForm.answer"
            type="textarea"
            :rows="5"
            placeholder="请输入清晰、准确、符合商城售后政策的标准答复"
          />
        </n-form-item>
      </n-form>
      <template #footer>
        <div class="flex justify-end gap-2">
          <n-button @click="showPromoteModal = false">取消</n-button>
          <n-button type="primary" :loading="promoting" @click="submitPromoteFaq">
            沉淀入库并触发向量索引
          </n-button>
        </div>
      </template>
    </n-modal>
  </div>
</template>

<script lang="ts" setup>
  import { h, onMounted, reactive, ref } from 'vue'
  import { NButton, NTag, useMessage } from 'naive-ui'
  import type { DataTableColumns } from 'naive-ui'
  import {
    listMissedQuestions,
    listQualitySessionMessages,
    promoteQuestionToFaq,
    searchQualitySessions,
    type CsMissedQuestionCluster,
    type CsQualitySessionItem,
  } from '@/api/csAnalytics'
  import kbApi from '@/api/knowledgeBase'

  const message = useMessage()
  const activeTab = ref<'flywheel' | 'sessions'>('flywheel')
  const daysWindow = ref(30)

  const daysOptions = [
    { label: '近 7 天', value: 7 },
    { label: '近 30 天', value: 30 },
    { label: '近 90 天', value: 90 },
  ]

  const intentOptions = [
    { label: '售前导购', value: 'PRE_SALE' },
    { label: '售中查单/物流', value: 'IN_SALE' },
    { label: '售后退换/维权', value: 'AFTER_SALE' },
    { label: '规则政策问答', value: 'POLICY_FAQ' },
    { label: '寒暄/其他', value: 'CHITCHAT_OTHER' },
  ]

  // Tab 1 state
  const loadingMissed = ref(false)
  const missedQuestions = ref<CsMissedQuestionCluster[]>([])

  // Tab 2 state
  const loadingSessions = ref(false)
  const qaSessions = ref<CsQualitySessionItem[]>([])
  const sessionPagination = reactive({ page: 1, pageSize: 15, total: 0 })
  const sessionFilters = reactive({
    filterType: 'ALL',
    intentCategory: null as string | null,
    keyword: '',
  })

  // Transcript drawer
  const showTranscriptDrawer = ref(false)
  const inspectingSession = ref<CsQualitySessionItem | null>(null)
  const loadingMessages = ref(false)
  const transcriptMessages = ref<any[]>([])

  // Promote FAQ modal
  const kbOptions = ref<Array<{ label: string; value: string }>>([])
  const showPromoteModal = ref(false)
  const promoting = ref(false)
  const promoteForm = reactive({
    kbUuid: null as string | null,
    question: '',
    extraQuestionsText: '',
    answer: '',
    sourceSessionUuid: '',
    sourceMessageUuid: '',
  })

  const missedColumns: DataTableColumns<CsMissedQuestionCluster> = [
    {
      title: '高频买家原问',
      key: 'question',
      minWidth: 220,
      render: (row) => h('div', { class: 'font-medium text-xs text-slate-800' }, row.question),
    },
    {
      title: '触发频次',
      key: 'occurrenceCount',
      width: 90,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: 'info', bordered: false },
          { default: () => `${row.occurrenceCount} 次` }
        ),
    },
    {
      title: '点踩 / 未命中',
      key: 'dislikeCount',
      width: 130,
      render: (row) =>
        h('div', { class: 'flex gap-1' }, [
          row.dislikeCount > 0
            ? h(NTag, { size: 'tiny', type: 'error' }, { default: () => `踩 ${row.dislikeCount}` })
            : null,
          h(
            NTag,
            { size: 'tiny', type: 'warning', bordered: false },
            { default: () => `未命中 ${row.missedCount}` }
          ),
        ]),
    },
    {
      title: '平均检索分',
      key: 'avgKbScore',
      width: 95,
      render: (row) =>
        h('span', { class: 'text-xs font-mono' }, Number(row.avgKbScore || 0).toFixed(2)),
    },
    {
      title: 'AI 回复 / 人工参考回复',
      key: 'sampleAiReply',
      minWidth: 260,
      render: (row) =>
        h('div', { class: 'text-xs space-y-1' }, [
          h('div', { class: 'text-gray-600 line-clamp-2' }, `AI: ${row.sampleAiReply || '-'}`),
          row.sampleAgentReply
            ? h('div', { class: 'text-emerald-700 line-clamp-2' }, `坐席: ${row.sampleAgentReply}`)
            : null,
        ]),
    },
    {
      title: '状态',
      key: 'alreadyPromoted',
      width: 95,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: row.alreadyPromoted ? 'success' : 'default', bordered: false },
          { default: () => (row.alreadyPromoted ? '已沉淀 FAQ' : '待沉淀') }
        ),
    },
    {
      title: '操作',
      key: 'action',
      width: 140,
      fixed: 'right',
      render: (row) =>
        h(
          NButton,
          {
            size: 'tiny',
            type: 'primary',
            secondary: row.alreadyPromoted,
            onClick: () => openPromoteModal(row),
          },
          { default: () => (row.alreadyPromoted ? '再次沉淀' : '一键沉淀 FAQ') }
        ),
    },
  ]

  const sessionColumns: DataTableColumns<CsQualitySessionItem> = [
    {
      title: '会话标题',
      key: 'title',
      minWidth: 200,
      render: (row) =>
        h('div', { class: 'space-y-0.5' }, [
          h('div', { class: 'font-medium text-xs text-slate-800' }, row.title || row.sessionUuid),
          h(
            'div',
            { class: 'text-[11px] text-gray-400' },
            `${row.intentCategory || '-'} · ${row.skillGroup || 'GENERAL'}`
          ),
        ]),
    },
    {
      title: '买家',
      key: 'buyerId',
      width: 130,
      render: (row) =>
        h(
          'span',
          { class: 'text-xs' },
          row.customerNickname
            ? `${row.customerNickname}${row.buyerId ? ` (${row.buyerId})` : ''}`
            : row.buyerId || '匿名访客'
        ),
    },
    {
      title: '满意度',
      key: 'csatScore',
      width: 95,
      render: (row) => {
        if (!row.csatScore) return h('span', { class: 'text-xs text-gray-400' }, '未评价')
        const type = row.csatScore <= 2 ? 'error' : row.csatScore >= 4 ? 'success' : 'warning'
        return h(NTag, { size: 'small', type }, { default: () => `${row.csatScore} 星` })
      },
    },
    {
      title: '质检信号',
      key: 'dislikeCount',
      width: 180,
      render: (row) =>
        h('div', { class: 'flex flex-wrap gap-1' }, [
          row.dislikeCount > 0
            ? h(
                NTag,
                { size: 'tiny', type: 'error' },
                { default: () => `点踩 ${row.dislikeCount}` }
              )
            : null,
          row.kbMissedCount > 0
            ? h(
                NTag,
                { size: 'tiny', type: 'warning' },
                { default: () => `未命中 ${row.kbMissedCount}` }
              )
            : null,
          row.minKbScore !== null && row.minKbScore !== undefined && row.minKbScore < 0.55
            ? h(
                NTag,
                { size: 'tiny', type: 'default' },
                { default: () => `最低分 ${Number(row.minKbScore).toFixed(2)}` }
              )
            : null,
        ]),
    },
    {
      title: '消息数 / FRT',
      key: 'messageCount',
      width: 110,
      render: (row) =>
        h(
          'span',
          { class: 'text-xs text-gray-500' },
          `${row.messageCount} 条 / ${row.firstResponseMs || 0}ms`
        ),
    },
    {
      title: '最后活跃',
      key: 'lastMessageTime',
      width: 155,
      render: (row) => h('span', { class: 'text-xs text-gray-500' }, row.lastMessageTime || '-'),
    },
    {
      title: '操作',
      key: 'action',
      width: 100,
      fixed: 'right',
      render: (row) =>
        h(
          NButton,
          { size: 'tiny', type: 'primary', secondary: true, onClick: () => openTranscript(row) },
          { default: () => '质检复盘' }
        ),
    },
  ]

  function senderLabel(t: string): string {
    const map: Record<string, string> = {
      CUSTOMER: '买家',
      AI: 'AI 客服',
      AGENT: '人工坐席',
      SYSTEM: '系统事件',
    }
    return map[t] || t
  }

  function senderTagType(t: string): 'info' | 'success' | 'warning' | 'default' {
    if (t === 'CUSTOMER') return 'info'
    if (t === 'AGENT') return 'success'
    if (t === 'AI') return 'warning'
    return 'default'
  }

  async function loadKnowledgeBases() {
    try {
      const res: any = await kbApi.search({}, { current: 1, size: 50 })
      const list = res?.data?.records || []
      kbOptions.value = list.map((k: any) => ({
        label: `${k.title}${k.bizCategory ? ` [${k.bizCategory}]` : ''}`,
        value: k.uuid,
      }))
      if (!promoteForm.kbUuid && kbOptions.value.length > 0) {
        promoteForm.kbUuid = kbOptions.value[0].value
      }
    } catch {
      kbOptions.value = []
    }
  }

  async function loadMissed() {
    loadingMissed.value = true
    try {
      const res: any = await listMissedQuestions(daysWindow.value, 30)
      missedQuestions.value = res?.data || []
    } finally {
      loadingMissed.value = false
    }
  }

  async function loadSessions(page = sessionPagination.page) {
    sessionPagination.page = page
    loadingSessions.value = true
    try {
      const res: any = await searchQualitySessions(
        {
          filterType: sessionFilters.filterType,
          intentCategory: sessionFilters.intentCategory || undefined,
          keyword: sessionFilters.keyword.trim() || undefined,
          days: daysWindow.value,
        },
        sessionPagination.page,
        sessionPagination.pageSize
      )
      qaSessions.value = res?.data?.records || []
      sessionPagination.total = Number(res?.data?.total || 0)
    } finally {
      loadingSessions.value = false
    }
  }

  async function openTranscript(row: CsQualitySessionItem) {
    inspectingSession.value = row
    showTranscriptDrawer.value = true
    loadingMessages.value = true
    try {
      const res: any = await listQualitySessionMessages(row.sessionUuid)
      transcriptMessages.value = res?.data || []
    } finally {
      loadingMessages.value = false
    }
  }

  function openPromoteModal(cluster?: CsMissedQuestionCluster) {
    promoteForm.question = cluster?.question || ''
    promoteForm.extraQuestionsText = ''
    promoteForm.answer = cluster?.sampleAgentReply || cluster?.sampleAiReply || ''
    promoteForm.sourceSessionUuid = cluster?.sampleSessionUuid || ''
    promoteForm.sourceMessageUuid = cluster?.sampleAiMessageUuid || ''
    if (!promoteForm.kbUuid && kbOptions.value.length > 0) {
      promoteForm.kbUuid = kbOptions.value[0].value
    }
    showPromoteModal.value = true
  }

  function promoteFromTranscriptMessage(msg: any, idx: number) {
    // Find nearest preceding customer text message as question
    let customerQuestion = ''
    for (let i = idx - 1; i >= 0; i--) {
      const prev = transcriptMessages.value[i]
      if (prev?.senderType === 'CUSTOMER' && prev?.msgType === 'TEXT' && prev?.content) {
        customerQuestion = prev.content
        break
      }
    }
    promoteForm.question = customerQuestion
    promoteForm.extraQuestionsText = ''
    promoteForm.answer = msg.content || ''
    promoteForm.sourceSessionUuid = inspectingSession.value?.sessionUuid || ''
    promoteForm.sourceMessageUuid = msg.uuid || ''
    if (!promoteForm.kbUuid && kbOptions.value.length > 0) {
      promoteForm.kbUuid = kbOptions.value[0].value
    }
    showPromoteModal.value = true
  }

  async function submitPromoteFaq() {
    if (!promoteForm.question.trim() || !promoteForm.answer.trim()) {
      message.warning('请填写标准问题和标准答案')
      return
    }
    promoting.value = true
    try {
      const extraQuestions = promoteForm.extraQuestionsText
        .split('\n')
        .map((s) => s.trim())
        .filter(Boolean)
      const res: any = await promoteQuestionToFaq({
        kbUuid: promoteForm.kbUuid || undefined,
        question: promoteForm.question.trim(),
        extraQuestions,
        answer: promoteForm.answer.trim(),
        sourceSessionUuid: promoteForm.sourceSessionUuid || undefined,
        sourceMessageUuid: promoteForm.sourceMessageUuid || undefined,
      })
      if (res?.data) {
        message.success(res.data.message || '已成功沉淀为 FAQ 并触发向量索引！')
        showPromoteModal.value = false
        await loadMissed()
        if (inspectingSession.value && showTranscriptDrawer.value) {
          await openTranscript(inspectingSession.value)
        }
      }
    } finally {
      promoting.value = false
    }
  }

  async function refreshAll() {
    await Promise.all([loadMissed(), loadSessions(1)])
  }

  onMounted(async () => {
    await Promise.all([loadKnowledgeBases(), refreshAll()])
  })
</script>
