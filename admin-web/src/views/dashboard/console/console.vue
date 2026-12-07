<template>
  <div class="cs-console space-y-3">
    <!-- Dashboard Header & Time Range Switcher -->
    <div
      class="flex flex-wrap items-center justify-between gap-2 bg-white rounded-lg px-4 py-3 shadow-sm"
    >
      <div>
        <div class="text-base font-bold text-slate-800">电商智能客服运营大盘</div>
        <div class="text-xs text-gray-400">
          实时汇聚会话接待、AI 独立解决率、转人工与工单 SLA、满意度 CSAT 与 LLM Token 成本
        </div>
      </div>
      <div class="flex items-center gap-2">
        <n-radio-group v-model:value="selectedDays" size="small" @update:value="loadDashboard">
          <n-radio-button :value="7">近 7 天</n-radio-button>
          <n-radio-button :value="14">近 14 天</n-radio-button>
          <n-radio-button :value="30">近 30 天</n-radio-button>
        </n-radio-group>
        <n-button size="small" secondary type="primary" :loading="loading" @click="loadDashboard">
          刷新大盘
        </n-button>
      </div>
    </div>

    <!-- Primary CS Core KPI Cards (8 metrics) -->
    <n-grid cols="2 s:4 xl:4" responsive="screen" :x-gap="12" :y-gap="12">
      <n-grid-item>
        <n-card size="small" :bordered="false" title="会话总量">
          <template #header-extra>
            <n-tag size="small" type="info" :bordered="false">近{{ selectedDays }}天</n-tag>
          </template>
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-3xl font-bold text-slate-800">{{ overview.totalSessions }}</div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>进行中 {{ overview.activeSessions }}</span>
            <span>已结束 {{ overview.closedSessions }}</span>
          </div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="AI 独立解决率">
          <template #header-extra>
            <n-tag size="small" type="success" :bordered="false">核心效率</n-tag>
          </template>
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-3xl font-bold text-emerald-600">
            {{ overview.aiResolutionRate.toFixed(1) }}%
          </div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>AI 独立接待 {{ overview.aiResolvedSessions }}</span>
            <span>目标 ≥ 75%</span>
          </div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="转人工率">
          <template #header-extra>
            <n-tag size="small" type="warning" :bordered="false">人机协同</n-tag>
          </template>
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-3xl font-bold text-amber-600">
            {{ overview.handoffRate.toFixed(1) }}%
          </div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>转人工会话 {{ overview.handoffSessions }}</span>
            <span>含排队与接管</span>
          </div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="满意度 CSAT 均分">
          <template #header-extra>
            <n-tag size="small" type="success" :bordered="false">1~5 星</n-tag>
          </template>
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-3xl font-bold text-indigo-600">
            {{ overview.csatAvgScore.toFixed(2) }}
            <span class="text-sm font-normal text-gray-400">/ 5.0</span>
          </div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>好评率 {{ overview.csatPositiveRate.toFixed(1) }}%</span>
            <span>有效评价 {{ overview.csatTotalCount }}</span>
          </div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="首次响应时长 (FRT)">
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-2xl font-bold text-blue-600">
            {{ formatMs(overview.avgFirstResponseMs) }}
          </div>
          <div class="text-xs text-gray-400 mt-1.5">AI 首轮平均响应耗时</div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="平均处理时长 (AHT)">
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-2xl font-bold text-slate-700">
            {{ formatDuration(overview.avgHandleTimeSeconds) }}
          </div>
          <div class="text-xs text-gray-400 mt-1.5">会话创建至办结平均时长</div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="工单闭环与 SLA 达标">
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-2xl font-bold text-teal-600">
            {{ overview.ticketSlaComplianceRate.toFixed(1) }}%
          </div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>总工单 {{ overview.totalTickets }}</span>
            <span :class="overview.slaBreachedTickets > 0 ? 'text-rose-500 font-medium' : ''">
              超时 {{ overview.slaBreachedTickets }}
            </span>
          </div>
        </n-card>
      </n-grid-item>

      <n-grid-item>
        <n-card size="small" :bordered="false" title="单会话平均 Token 成本">
          <n-skeleton v-if="loading" :width="90" size="medium" />
          <div v-else class="text-2xl font-bold text-purple-600">
            {{ overview.avgTokensPerSession.toLocaleString() }}
            <span class="text-xs font-normal text-gray-400">tokens</span>
          </div>
          <div class="text-xs text-gray-400 mt-1.5 flex justify-between">
            <span>单次约 ¥{{ overview.costPerSessionYuan.toFixed(4) }}</span>
            <span>总计 {{ overview.totalTokens.toLocaleString() }}</span>
          </div>
        </n-card>
      </n-grid-item>
    </n-grid>

    <!-- ECharts Visualization Row 1 -->
    <n-grid cols="1 l:3" responsive="screen" :x-gap="12" :y-gap="12">
      <n-grid-item span="1 l:2">
        <n-card
          size="small"
          :bordered="false"
          title="每日会话趋势（AI 独立解决 vs 转人工 vs 工单）"
        >
          <div ref="trendChartRef" style="height: 300px; width: 100%"></div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false" title="买家满意度 (CSAT) 1~5 星分布">
          <div ref="csatChartRef" style="height: 300px; width: 100%"></div>
        </n-card>
      </n-grid-item>
    </n-grid>

    <!-- ECharts Visualization Row 2 -->
    <n-grid cols="1 l:3" responsive="screen" :x-gap="12" :y-gap="12">
      <n-grid-item>
        <n-card size="small" :bordered="false" title="买家意图分布">
          <div ref="intentChartRef" style="height: 270px; width: 100%"></div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false" title="工单类型分布">
          <div ref="ticketCatChartRef" style="height: 270px; width: 100%"></div>
        </n-card>
      </n-grid-item>
      <n-grid-item>
        <n-card size="small" :bordered="false" title="每日 Token 消耗与平均 FRT">
          <div ref="tokenFrtChartRef" style="height: 270px; width: 100%"></div>
        </n-card>
      </n-grid-item>
    </n-grid>

    <!-- Compact Platform Infrastructure Summary Strip -->
    <n-card size="small" :bordered="false" title="底座资产概览">
      <div class="grid grid-cols-2 md:grid-cols-4 gap-3 text-xs">
        <div class="rounded bg-slate-50 p-2.5 flex items-center justify-between">
          <span class="text-gray-500">知识库总数</span>
          <span class="font-bold text-slate-800">{{ kbStatistic.kbTotal || 0 }}</span>
        </div>
        <div class="rounded bg-slate-50 p-2.5 flex items-center justify-between">
          <span class="text-gray-500">知识文档总数</span>
          <span class="font-bold text-slate-800">{{ kbStatistic.itemTotal || 0 }}</span>
        </div>
        <div class="rounded bg-slate-50 p-2.5 flex items-center justify-between">
          <span class="text-gray-500">系统账号总数</span>
          <span class="font-bold text-slate-800">{{ userStatistic.totalNormal || 0 }}</span>
        </div>
        <div class="rounded bg-slate-50 p-2.5 flex items-center justify-between">
          <span class="text-gray-500">全站本月 Token 消耗</span>
          <span class="font-bold text-slate-800">
            {{ Number(tokenCostStatistic.monthTokenCost || 0).toLocaleString() }}
          </span>
        </div>
      </div>
    </n-card>
  </div>
</template>

<script lang="ts" setup>
  import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
  import * as echarts from 'echarts'
  import { getStatistic } from '@/api/dashboard/console'
  import { getCsAnalyticsOverview, type CsAnalyticsOverview } from '@/api/csAnalytics'

  const loading = ref(true)
  const selectedDays = ref(7)

  const overview = reactive<CsAnalyticsOverview>({
    days: 7,
    totalSessions: 0,
    aiResolvedSessions: 0,
    aiResolutionRate: 0,
    handoffSessions: 0,
    handoffRate: 0,
    activeSessions: 0,
    closedSessions: 0,
    avgFirstResponseMs: 0,
    avgHandleTimeSeconds: 0,
    csatAvgScore: 0,
    csatTotalCount: 0,
    csatPositiveRate: 0,
    csatDistribution: [],
    totalTickets: 0,
    openTickets: 0,
    resolvedTickets: 0,
    slaBreachedTickets: 0,
    ticketResolutionRate: 0,
    ticketSlaComplianceRate: 100,
    totalInputTokens: 0,
    totalOutputTokens: 0,
    totalTokens: 0,
    avgTokensPerSession: 0,
    estimatedTokenCostYuan: 0,
    costPerSessionYuan: 0,
    dailyTrends: [],
    intentDistribution: [],
    ticketCategoryDistribution: [],
    skillGroupDistribution: [],
  })

  const userStatistic = ref<Record<string, any>>({})
  const kbStatistic = ref<Record<string, any>>({})
  const tokenCostStatistic = ref<Record<string, any>>({})

  const trendChartRef = ref<HTMLElement | null>(null)
  const csatChartRef = ref<HTMLElement | null>(null)
  const intentChartRef = ref<HTMLElement | null>(null)
  const ticketCatChartRef = ref<HTMLElement | null>(null)
  const tokenFrtChartRef = ref<HTMLElement | null>(null)

  const chartInstances: echarts.ECharts[] = []

  function formatMs(ms: number): string {
    if (!ms || ms <= 0) return '0 ms'
    if (ms < 1000) return `${ms} ms`
    return `${(ms / 1000).toFixed(2)} s`
  }

  function formatDuration(sec: number): string {
    if (!sec || sec <= 0) return '0 秒'
    if (sec < 60) return `${sec} 秒`
    const m = Math.floor(sec / 60)
    const s = sec % 60
    return s > 0 ? `${m} 分 ${s} 秒` : `${m} 分钟`
  }

  function ensureChart(el: HTMLElement | null): echarts.ECharts | null {
    if (!el) return null
    const existing = echarts.getInstanceByDom(el)
    if (existing) return existing
    const created = echarts.init(el)
    chartInstances.push(created)
    return created
  }

  function renderCharts() {
    // 1. Daily Session Trend
    const trendChart = ensureChart(trendChartRef.value)
    if (trendChart) {
      const dates = overview.dailyTrends.map((d) => d.date.slice(5))
      trendChart.setOption({
        tooltip: { trigger: 'axis' },
        legend: { bottom: 0, data: ['AI 独立解决', '转人工会话', '新建工单'] },
        grid: { top: 20, left: 40, right: 20, bottom: 36 },
        xAxis: { type: 'category', data: dates },
        yAxis: { type: 'value', minInterval: 1 },
        series: [
          {
            name: 'AI 独立解决',
            type: 'bar',
            stack: 'sessions',
            itemStyle: { color: '#10b981' },
            data: overview.dailyTrends.map((d) => d.aiResolvedSessions),
          },
          {
            name: '转人工会话',
            type: 'bar',
            stack: 'sessions',
            itemStyle: { color: '#f59e0b' },
            data: overview.dailyTrends.map((d) => d.handoffSessions),
          },
          {
            name: '新建工单',
            type: 'line',
            smooth: true,
            itemStyle: { color: '#6366f1' },
            data: overview.dailyTrends.map((d) => d.ticketCreated),
          },
        ],
      })
    }

    // 2. CSAT 1~5 Star Distribution
    const csatChart = ensureChart(csatChartRef.value)
    if (csatChart) {
      const colors = ['#ef4444', '#f97316', '#eab308', '#3b82f6', '#10b981']
      csatChart.setOption({
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
        grid: { top: 18, left: 46, right: 20, bottom: 26 },
        xAxis: {
          type: 'category',
          data: overview.csatDistribution.map((b) => `${b.score} 星`),
        },
        yAxis: { type: 'value', minInterval: 1 },
        series: [
          {
            type: 'bar',
            barWidth: 28,
            data: overview.csatDistribution.map((b, idx) => ({
              value: b.count,
              itemStyle: { color: colors[idx] || '#3b82f6', borderRadius: [4, 4, 0, 0] },
            })),
          },
        ],
      })
    }

    // 3. Intent Pie
    const intentChart = ensureChart(intentChartRef.value)
    if (intentChart) {
      const items =
        overview.intentDistribution.length > 0
          ? overview.intentDistribution.map((i) => ({ name: i.label, value: i.value }))
          : [{ name: '暂无会话数据', value: 0 }]
      intentChart.setOption({
        tooltip: { trigger: 'item' },
        legend: { bottom: 0, type: 'scroll' },
        series: [
          {
            type: 'pie',
            radius: ['42%', '68%'],
            center: ['50%', '44%'],
            label: { show: false },
            data: items,
          },
        ],
      })
    }

    // 4. Ticket Category Pie
    const ticketChart = ensureChart(ticketCatChartRef.value)
    if (ticketChart) {
      const items =
        overview.ticketCategoryDistribution.length > 0
          ? overview.ticketCategoryDistribution.map((i) => ({ name: i.label, value: i.value }))
          : [{ name: '暂无工单数据', value: 0 }]
      ticketChart.setOption({
        tooltip: { trigger: 'item' },
        legend: { bottom: 0, type: 'scroll' },
        series: [
          {
            type: 'pie',
            radius: ['42%', '68%'],
            center: ['50%', '44%'],
            label: { show: false },
            data: items,
          },
        ],
      })
    }

    // 5. Daily Token & FRT
    const tokenChart = ensureChart(tokenFrtChartRef.value)
    if (tokenChart) {
      const dates = overview.dailyTrends.map((d) => d.date.slice(5))
      tokenChart.setOption({
        tooltip: { trigger: 'axis' },
        legend: { bottom: 0, data: ['Token 消耗', '平均 FRT (ms)'] },
        grid: { top: 20, left: 48, right: 48, bottom: 36 },
        xAxis: { type: 'category', data: dates },
        yAxis: [
          { type: 'value', name: 'Tokens', minInterval: 1 },
          { type: 'value', name: 'ms', minInterval: 1 },
        ],
        series: [
          {
            name: 'Token 消耗',
            type: 'bar',
            itemStyle: { color: '#8b5cf6' },
            data: overview.dailyTrends.map((d) => d.totalTokens),
          },
          {
            name: '平均 FRT (ms)',
            type: 'line',
            yAxisIndex: 1,
            smooth: true,
            itemStyle: { color: '#06b6d4' },
            data: overview.dailyTrends.map((d) => d.avgFrtMs),
          },
        ],
      })
    }
  }

  function handleResize() {
    chartInstances.forEach((c) => c.resize())
  }

  async function loadDashboard() {
    loading.value = true
    try {
      const [csRes, baseRes]: any[] = await Promise.all([
        getCsAnalyticsOverview(selectedDays.value),
        getStatistic().catch(() => null),
      ])
      if (csRes?.data) {
        Object.assign(overview, csRes.data)
      }
      if (baseRes?.data) {
        userStatistic.value = baseRes.data.userStatistic || {}
        kbStatistic.value = baseRes.data.kbStatistic || {}
        tokenCostStatistic.value = baseRes.data.tokenCostStatistic || {}
      }
      await nextTick()
      renderCharts()
    } finally {
      loading.value = false
    }
  }

  onMounted(() => {
    window.addEventListener('resize', handleResize)
    loadDashboard()
  })

  onBeforeUnmount(() => {
    window.removeEventListener('resize', handleResize)
    chartInstances.forEach((c) => c.dispose())
    chartInstances.length = 0
  })
</script>
