<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { NButton, NSpin, NTag } from 'naive-ui'
import StorefrontDrawer from './components/StorefrontDrawer.vue'
import CsChatWindow from './components/CsChatWindow.vue'
import { useCsStore } from '@/store'
import type { EcOrderItem, EcProductItem } from '@/api/cs'

const csStore = useCsStore()
const drawerOpen = ref(true)
const initializing = ref(true)
const chatWindowRef = ref<InstanceType<typeof CsChatWindow> | null>(null)
const drawerRef = ref<InstanceType<typeof StorefrontDrawer> | null>(null)

function handleConsultProduct(prod: EcProductItem) {
  csStore.setContextProduct(prod.uuid, prod.title)
  chatWindowRef.value?.sendMessage(
    `我想咨询商品「${prod.title}」（${prod.spuCode}，现价 ¥${prod.price}），请介绍一下核心卖点和售后保障`,
    undefined,
    prod.uuid,
  )
}

function handleConsultOrder(order: EcOrderItem, prompt: string) {
  csStore.setContextOrder(order.orderNo)
  chatWindowRef.value?.sendMessage(prompt, order.orderNo)
}

function handleRequestTicket(orderNo?: string) {
  if (orderNo)
    csStore.setContextOrder(orderNo)
  chatWindowRef.value?.openTicketModal({
    source: 'CUSTOMER_OFFLINE',
    orderNo: orderNo || csStore.contextOrderNo || '',
    title: orderNo ? `订单 ${orderNo} 售后/物流跟进工单` : '',
  })
}

function handleTicketUpdated() {
  drawerRef.value?.refreshTickets()
}

async function handleBuyerSwitched() {
  await csStore.refreshSessions()
}

onMounted(async () => {
  try {
    await csStore.bootstrap({ channel: 'WEB' })
  } finally {
    initializing.value = false
  }
})
</script>

<template>
  <div class="h-screen w-screen flex flex-col bg-slate-100 overflow-hidden">
    <!-- 顶部轻量体验导航条 -->
    <header class="h-12 px-4 bg-white border-b border-gray-200 flex items-center justify-between flex-shrink-0">
      <div class="flex items-center gap-2.5">
        <NButton size="small" secondary @click="drawerOpen = !drawerOpen">
          {{ drawerOpen ? '◀ 收起模拟商城' : '▶ 展开模拟商城' }}
        </NButton>
        <span class="font-bold text-sm text-slate-800">电商智能客服体验中心</span>
        <NTag size="small" type="info" :bordered="false">
          售前导购 · 查单物流 · 售后 SOP · 人机协同
        </NTag>
      </div>
      <div class="flex items-center gap-2 text-xs">
        <NTag v-if="csStore.visitor" size="small" :type="csStore.visitor.externalBuyerId ? 'success' : 'default'">
          {{ csStore.visitor.externalBuyerId ? `${csStore.visitor.nickname} (${csStore.visitor.externalBuyerId})` : csStore.visitor.nickname }}
        </NTag>
        <a
          href="/embed-demo.html"
          target="_blank"
          class="text-blue-600 hover:underline px-2 py-1 rounded bg-blue-50"
        >
          浮窗嵌入演示 ↗
        </a>
      </div>
    </header>

    <!-- 主体：左侧可折叠模拟商城抽屉 + 右侧主客服聊天窗 -->
    <div class="flex-1 min-h-0 flex overflow-hidden">
      <aside
        v-show="drawerOpen"
        class="w-[340px] md:w-[360px] flex-shrink-0 h-full overflow-hidden transition-all"
      >
        <StorefrontDrawer
          ref="drawerRef"
          @consult-product="handleConsultProduct"
          @consult-order="handleConsultOrder"
          @request-ticket="handleRequestTicket"
          @buyer-switched="handleBuyerSwitched"
        />
      </aside>

      <main class="flex-1 min-w-0 h-full overflow-hidden p-0 md:p-3 flex justify-center">
        <div class="w-full max-w-[920px] h-full md:rounded-2xl overflow-hidden md:shadow-md md:border md:border-gray-200 bg-white">
          <NSpin v-if="initializing" class="h-full w-full flex items-center justify-center" description="正在连接电商智能客服..." />
          <CsChatWindow v-else ref="chatWindowRef" @ticket-updated="handleTicketUpdated" />
        </div>
      </main>
    </div>
  </div>
</template>
