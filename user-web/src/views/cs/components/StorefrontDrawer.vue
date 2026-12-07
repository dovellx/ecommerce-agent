<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { NButton, NInput, NSelect, NTabPane, NTabs, NTag, useMessage } from 'naive-ui'
import csApi, {
  type CsTicketDetailInfo,
  type CsTicketItem,
  type EcAfterSaleItem,
  type EcLogisticsInfo,
  type EcOrderItem,
  type EcProductItem,
  resolveCsMediaUrl,
} from '@/api/cs'
import { useCsStore } from '@/store'

const emit = defineEmits<{
  (e: 'consultProduct', product: EcProductItem): void
  (e: 'consultOrder', order: EcOrderItem, prompt: string): void
  (e: 'requestTicket', orderNo?: string): void
  (e: 'buyerSwitched', buyerId: string): void
}>()

const csStore = useCsStore()
const ms = useMessage()

const activeTab = ref<'products' | 'orders' | 'afterSales'>('products')
const switchingBuyer = ref(false)
const keyword = ref('')
const category = ref<string | null>(null)
const loadingProducts = ref(false)
const products = ref<EcProductItem[]>([])

const loadingOrders = ref(false)
const orders = ref<EcOrderItem[]>([])
const afterSales = ref<EcAfterSaleItem[]>([])
const tickets = ref<CsTicketItem[]>([])
const loadingTickets = ref(false)
const expandedTicketDetails = ref<Record<string, CsTicketDetailInfo | null>>({})
const loadingTicketUuid = ref('')
const ticketReplyDrafts = ref<Record<string, string>>({})
const replyingTicketUuid = ref('')
const expandedLogistics = ref<Record<string, EcLogisticsInfo | null>>({})
const loadingLogisticsOrderNo = ref('')

const categoryOptions = [
  { label: '全部分类', value: '' },
  { label: '数码 3C', value: 'DIGITAL' },
  { label: '服饰鞋包', value: 'APPAREL' },
  { label: '家居家电', value: 'HOME' },
  { label: '生鲜食品', value: 'FRESH' },
  { label: '美妆护肤', value: 'BEAUTY' },
]

async function loadProducts() {
  loadingProducts.value = true
  try {
    const res = await csApi.listProducts({
      keyword: keyword.value.trim() || undefined,
      category: category.value || undefined,
      currentPage: 1,
      pageSize: 20,
    })
    if (res.success)
      products.value = res.data?.records || []
  } finally {
    loadingProducts.value = false
  }
}

async function loadBuyerOrdersAndAfterSales() {
  if (!csStore.visitor?.externalBuyerId) {
    orders.value = []
    afterSales.value = []
    return
  }
  loadingOrders.value = true
  try {
    const [ordRes, asRes] = await Promise.all([
      csApi.listMyOrders({ currentPage: 1, pageSize: 20 }),
      csApi.listMyAfterSales(),
    ])
    if (ordRes.success)
      orders.value = ordRes.data?.records || []
    if (asRes.success)
      afterSales.value = asRes.data || []
  } catch {
    orders.value = []
    afterSales.value = []
  } finally {
    loadingOrders.value = false
  }
}

async function loadMyTickets() {
  loadingTickets.value = true
  try {
    const res = await csApi.listMyTickets({ currentPage: 1, pageSize: 20 })
    if (res.success)
      tickets.value = res.data?.records || []
  } catch {
    tickets.value = []
  } finally {
    loadingTickets.value = false
  }
}

async function toggleTicketDetail(ticketUuid: string) {
  if (expandedTicketDetails.value[ticketUuid] !== undefined) {
    delete expandedTicketDetails.value[ticketUuid]
    return
  }
  loadingTicketUuid.value = ticketUuid
  try {
    const res = await csApi.getMyTicketDetail(ticketUuid)
    expandedTicketDetails.value[ticketUuid] = res.success ? res.data : null
  } catch {
    expandedTicketDetails.value[ticketUuid] = null
  } finally {
    loadingTicketUuid.value = ''
  }
}

async function submitTicketReply(ticketUuid: string) {
  const content = (ticketReplyDrafts.value[ticketUuid] || '').trim()
  if (!content) {
    ms.warning('请输入要补充说明的内容')
    return
  }
  replyingTicketUuid.value = ticketUuid
  try {
    const res = await csApi.replyMyTicket(ticketUuid, { content })
    if (res.success && res.data) {
      expandedTicketDetails.value[ticketUuid] = res.data
      ticketReplyDrafts.value[ticketUuid] = ''
      ms.success('补充留言已提交给处理专席')
      await loadMyTickets()
    } else {
      ms.error(res.message || '提交回复失败')
    }
  } finally {
    replyingTicketUuid.value = ''
  }
}

function ticketStatusTagType(status: string): 'warning' | 'info' | 'success' | 'error' | 'default' {
  switch (status) {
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

async function handleSwitchBuyer(buyerId: string) {
  switchingBuyer.value = true
  try {
    const res = await csStore.switchBuyer(buyerId)
    if (res.success) {
      ms.success(buyerId ? `已切换测试买家：${res.data.nickname} (${buyerId})` : '已切换为匿名访客')
      expandedLogistics.value = {}
      expandedTicketDetails.value = {}
      await Promise.all([loadBuyerOrdersAndAfterSales(), loadMyTickets()])
      emit('buyerSwitched', buyerId)
    } else {
      ms.error(res.message || '切换买家失败')
    }
  } finally {
    switchingBuyer.value = false
  }
}

async function toggleOrderLogistics(orderNo: string) {
  if (expandedLogistics.value[orderNo] !== undefined) {
    delete expandedLogistics.value[orderNo]
    return
  }
  loadingLogisticsOrderNo.value = orderNo
  try {
    const res = await csApi.getMyLogistics(orderNo)
    expandedLogistics.value[orderNo] = res.success ? res.data : null
  } catch {
    expandedLogistics.value[orderNo] = null
  } finally {
    loadingLogisticsOrderNo.value = ''
  }
}

watch(
  () => csStore.visitor?.externalBuyerId,
  () => {
    loadBuyerOrdersAndAfterSales()
    loadMyTickets()
  },
)

onMounted(async () => {
  await Promise.all([loadProducts(), loadBuyerOrdersAndAfterSales(), loadMyTickets()])
})

defineExpose({
  refreshTickets: loadMyTickets,
})
</script>

<template>
  <div class="h-full flex flex-col bg-white border-r border-gray-200 overflow-hidden">
    <!-- 顶部测试买家一键切换栏 -->
    <div class="p-3 bg-gradient-to-r from-blue-50 to-indigo-50 border-b border-gray-200 space-y-2">
      <div class="flex items-center justify-between">
        <span class="text-xs font-bold text-slate-800">模拟商城体验抽屉</span>
        <NTag size="tiny" :type="csStore.visitor?.externalBuyerId ? 'success' : 'default'" :bordered="false">
          {{ csStore.visitor?.externalBuyerId ? `${csStore.visitor.nickname} · ${csStore.visitor.vipLevel}` : '匿名访客' }}
        </NTag>
      </div>
      <div class="text-[11px] text-gray-500">
        一键切换演示买家，即可浏览订单/物流并体验防越权查单与售后 SOP：
      </div>
      <div class="flex flex-wrap gap-1.5">
        <NButton
          size="tiny"
          :type="!csStore.visitor?.externalBuyerId ? 'primary' : 'default'"
          :loading="switchingBuyer"
          @click="handleSwitchBuyer('')"
        >
          匿名访客
        </NButton>
        <NButton
          v-for="b in csStore.demoBuyers"
          :key="b.externalBuyerId"
          size="tiny"
          :type="csStore.visitor?.externalBuyerId === b.externalBuyerId ? 'primary' : 'default'"
          :loading="switchingBuyer"
          @click="handleSwitchBuyer(b.externalBuyerId)"
        >
          {{ b.nickname }} ({{ b.vipLevel }})
        </NButton>
      </div>
    </div>

    <!-- 商城体验功能 Tabs -->
    <NTabs v-model:value="activeTab" type="line" justify-content="space-evenly" size="small" class="px-2">
      <NTabPane name="products" tab="浏览商品" />
      <NTabPane name="orders" :tab="`我的订单 (${orders.length})`" />
      <NTabPane name="afterSales" :tab="`工单/售后 (${tickets.length + afterSales.length})`" />
    </NTabs>

    <div class="flex-1 overflow-y-auto p-3 space-y-2.5">
      <!-- Tab 1: 商品浏览 -->
      <template v-if="activeTab === 'products'">
        <div class="flex gap-1.5">
          <NInput
            v-model:value="keyword"
            size="small"
            placeholder="搜索商品名称/卖点..."
            clearable
            @keydown.enter="loadProducts"
          />
          <NSelect
            v-model:value="category"
            size="small"
            style="width: 112px"
            :options="categoryOptions"
            placeholder="分类"
            @update:value="loadProducts"
          />
        </div>
        <div v-if="loadingProducts" class="py-8 text-center text-xs text-gray-400">
          加载商品中...
        </div>
        <div v-else-if="products.length === 0" class="py-8 text-center text-xs text-gray-400">
          暂无匹配在售商品
        </div>
        <div
          v-for="prod in products"
          :key="prod.uuid"
          class="rounded-xl border border-gray-200 p-2.5 hover:border-blue-300 transition-all space-y-2"
        >
          <div class="flex gap-2.5">
            <img
              v-if="prod.imageUrl"
              :src="resolveCsMediaUrl(prod.imageUrl)"
              class="w-16 h-16 rounded-lg object-cover bg-gray-100 flex-shrink-0"
              alt="prod"
            >
            <div class="min-w-0 flex-1 space-y-0.5">
              <div class="text-xs font-semibold text-gray-800 line-clamp-2">
                {{ prod.title }}
              </div>
              <div class="text-[11px] text-gray-500">
                {{ prod.brand }} · {{ prod.spuCode }}
              </div>
              <div class="flex items-center justify-between pt-0.5">
                <span class="text-sm font-bold text-rose-600">¥{{ prod.price }}</span>
                <NTag size="tiny" :type="prod.support7dayReturn ? 'success' : 'warning'" :bordered="false">
                  {{ prod.support7dayReturn ? '7天无理由' : '不支持7天退' }}
                </NTag>
              </div>
            </div>
          </div>
          <div class="flex items-center justify-between text-[11px] text-gray-400">
            <span>库存 {{ prod.stock }} · 质保 {{ prod.warrantyMonths }} 个月</span>
            <NButton size="tiny" type="primary" secondary @click="emit('consultProduct', prod)">
              咨询该商品
            </NButton>
          </div>
        </div>
      </template>

      <!-- Tab 2: 我的订单与物流 -->
      <template v-else-if="activeTab === 'orders'">
        <div v-if="!csStore.visitor?.externalBuyerId" class="py-10 text-center text-xs text-gray-400 space-y-2">
          <div>当前为匿名访客模式</div>
          <div>请点击上方任意演示买家切换身份，查看专属订单与物流轨迹</div>
        </div>
        <div v-else-if="loadingOrders" class="py-8 text-center text-xs text-gray-400">
          加载订单中...
        </div>
        <div v-else-if="orders.length === 0" class="py-8 text-center text-xs text-gray-400">
          暂无订单记录
        </div>
        <div
          v-for="ord in orders"
          :key="ord.orderNo"
          class="rounded-xl border border-gray-200 p-2.5 space-y-2 bg-slate-50/40"
        >
          <div class="flex items-center justify-between text-xs">
            <span class="font-mono font-semibold text-gray-800">{{ ord.orderNo }}</span>
            <NTag size="tiny" type="info">
              {{ ord.status }}
            </NTag>
          </div>
          <div v-for="it in ord.items || []" :key="it.skuUuid || it.productTitle" class="text-xs text-gray-700 truncate">
            {{ it.productTitle }} <span class="text-gray-400">×{{ it.quantity }}</span>
          </div>
          <div class="flex items-center justify-between text-xs text-gray-500">
            <span>{{ ord.receiverName }}</span>
            <span class="font-bold text-rose-600">实付 ¥{{ ord.payAmount }}</span>
          </div>
          <div class="flex flex-wrap gap-1.5 pt-1 border-t border-gray-100">
            <NButton
              size="tiny"
              secondary
              :loading="loadingLogisticsOrderNo === ord.orderNo"
              @click="toggleOrderLogistics(ord.orderNo)"
            >
              {{ expandedLogistics[ord.orderNo] !== undefined ? '收起物流' : '看物流' }}
            </NButton>
            <NButton
              size="tiny"
              type="primary"
              secondary
              @click="emit('consultOrder', ord, `帮我查询订单 ${ord.orderNo} 的状态和物流`)"
            >
              咨询该订单
            </NButton>
            <NButton
              size="tiny"
              type="warning"
              secondary
              @click="emit('consultOrder', ord, `我要对订单 ${ord.orderNo} 申请退货退款`)"
            >
              申请售后
            </NButton>
          </div>

          <!-- 展开物流轨迹 -->
          <div
            v-if="expandedLogistics[ord.orderNo] !== undefined"
            class="mt-1.5 rounded-lg bg-white border border-gray-200 p-2 text-[11px] space-y-1"
          >
            <template v-if="expandedLogistics[ord.orderNo]">
              <div class="font-semibold text-gray-700">
                {{ expandedLogistics[ord.orderNo]?.carrierName }} · {{ expandedLogistics[ord.orderNo]?.trackingNo }}
              </div>
              <div v-if="expandedLogistics[ord.orderNo]?.exceptionReason" class="text-rose-600">
                异常：{{ expandedLogistics[ord.orderNo]?.exceptionReason }}
              </div>
              <div
                v-for="(trk, tIdx) in (expandedLogistics[ord.orderNo]?.tracks || []).slice(0, 3)"
                :key="tIdx"
                class="text-gray-600 border-l-2 border-blue-400 pl-2"
              >
                <div class="text-gray-400">
                  {{ trk.time }}
                </div>
                <div>{{ trk.description }}</div>
              </div>
            </template>
            <div v-else class="text-gray-400">
              该订单暂无物流运单记录
            </div>
          </div>
        </div>
      </template>

      <!-- Tab 3: 我的工单与售后单 -->
      <template v-else>
        <div class="rounded-xl border border-indigo-200 bg-indigo-50/50 p-3 space-y-2">
          <div class="text-xs font-semibold text-indigo-800">
            离线留言 / 复杂争议工单入口
          </div>
          <div class="text-[11px] text-gray-600">
            涉及物流丢件核实、大额破损理赔、开票或非工作时间留言，可直接提交工单并实时追踪处理进展。
          </div>
          <NButton size="small" type="primary" block @click="emit('requestTicket')">
            + 提交留言 / 售后工单
          </NButton>
        </div>

        <div class="flex items-center justify-between pt-1">
          <span class="text-xs font-semibold text-gray-700">我的工单 ({{ tickets.length }})</span>
          <NButton size="tiny" text type="primary" :loading="loadingTickets" @click="loadMyTickets">
            刷新
          </NButton>
        </div>
        <div v-if="loadingTickets" class="py-4 text-center text-xs text-gray-400">
          加载工单中...
        </div>
        <div v-else-if="tickets.length === 0" class="py-4 text-center text-xs text-gray-400">
          暂无工单记录
        </div>
        <div
          v-for="tkt in tickets"
          :key="tkt.uuid"
          class="rounded-xl border border-indigo-100 bg-white p-2.5 text-xs space-y-1.5 shadow-2xs"
        >
          <div class="flex items-center justify-between gap-1.5">
            <span class="font-mono font-semibold text-slate-800">{{ tkt.ticketNo }}</span>
            <div class="flex items-center gap-1">
              <NTag size="tiny" :type="tkt.priority === 'P1' ? 'error' : 'info'" :bordered="false">
                {{ tkt.priority }}
              </NTag>
              <NTag size="tiny" :type="ticketStatusTagType(tkt.status)">
                {{ tkt.statusLabel || tkt.status }}
              </NTag>
            </div>
          </div>
          <div class="font-medium text-gray-800">
            {{ tkt.title }}
          </div>
          <div class="text-[11px] text-gray-500 flex flex-wrap gap-x-2">
            <span>{{ tkt.categoryLabel }}</span>
            <span v-if="tkt.orderNo" class="font-mono">订单 {{ tkt.orderNo }}</span>
            <span v-if="tkt.assigneeName">专席：{{ tkt.assigneeName }}</span>
          </div>
          <div v-if="tkt.resolution" class="text-[11px] text-emerald-700 bg-emerald-50 border border-emerald-200 rounded px-2 py-1">
            处理结论：{{ tkt.resolution }}
          </div>
          <div class="flex items-center justify-between pt-1 border-t border-gray-100">
            <span class="text-[10px]" :class="tkt.slaBreached ? 'text-rose-500' : 'text-gray-400'">
              {{ tkt.slaBreached ? 'SLA 已超时（加急中）' : `SLA 截止：${(tkt.slaDeadline || '').slice(5, 16)}` }}
            </span>
            <NButton
              size="tiny"
              secondary
              type="primary"
              :loading="loadingTicketUuid === tkt.uuid"
              @click="toggleTicketDetail(tkt.uuid)"
            >
              {{ expandedTicketDetails[tkt.uuid] !== undefined ? '收起进展' : '查看进展' }}
            </NButton>
          </div>

          <!-- 展开工单处理时间线与买家补充回复 -->
          <div
            v-if="expandedTicketDetails[tkt.uuid]"
            class="mt-1.5 rounded-lg bg-slate-50 border border-gray-200 p-2 space-y-2"
          >
            <div class="text-[11px] font-semibold text-slate-700">
              处理进展时间线
            </div>
            <div class="space-y-1.5 max-h-44 overflow-y-auto pr-1">
              <div
                v-for="lg in expandedTicketDetails[tkt.uuid]?.logs || []"
                :key="lg.uuid"
                class="text-[11px] border-l-2 border-indigo-400 pl-2 space-y-0.5"
              >
                <div class="text-[10px] text-gray-400 flex justify-between">
                  <span>{{ lg.operatorName || lg.operatorType }}</span>
                  <span>{{ (lg.createTime || '').slice(5, 16) }}</span>
                </div>
                <div class="text-gray-700">
                  {{ lg.content }}
                </div>
              </div>
            </div>
            <div v-if="tkt.status !== 'CLOSED'" class="flex gap-1.5 pt-1 border-t border-gray-200">
              <NInput
                v-model:value="ticketReplyDrafts[tkt.uuid]"
                size="tiny"
                placeholder="补充留言或反馈信息..."
                @keydown.enter="submitTicketReply(tkt.uuid)"
              />
              <NButton
                size="tiny"
                type="primary"
                :loading="replyingTicketUuid === tkt.uuid"
                @click="submitTicketReply(tkt.uuid)"
              >
                回复
              </NButton>
            </div>
          </div>
        </div>

        <div class="text-xs font-semibold text-gray-700 pt-2 border-t border-gray-100">
          我的售后单 ({{ afterSales.length }})
        </div>
        <div v-if="afterSales.length === 0" class="py-6 text-center text-xs text-gray-400">
          暂无售后单记录
        </div>
        <div
          v-for="asItem in afterSales"
          :key="asItem.afterSaleNo"
          class="rounded-xl border border-amber-200 bg-amber-50/30 p-2.5 text-xs space-y-1"
        >
          <div class="flex items-center justify-between">
            <span class="font-mono font-medium">{{ asItem.afterSaleNo }}</span>
            <NTag size="tiny" type="warning">
              {{ asItem.status }}
            </NTag>
          </div>
          <div class="text-[11px] text-gray-600">
            订单 {{ asItem.orderNo }} · {{ asItem.type }} · ¥{{ asItem.refundAmount }}
          </div>
          <div class="text-[11px] text-gray-500">
            原因：{{ asItem.reason }}
          </div>
          <div v-if="asItem.auditRemark" class="text-[11px] text-indigo-600">
            审核备注：{{ asItem.auditRemark }}
          </div>
        </div>
      </template>
    </div>
  </div>
</template>
