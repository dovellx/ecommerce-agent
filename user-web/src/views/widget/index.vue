<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { NSpin } from 'naive-ui'
import { useCsStore } from '@/store'
import CsChatWindow from '@/views/cs/components/CsChatWindow.vue'

const route = useRoute()
const csStore = useCsStore()

const initializing = ref(true)
const themeColor = ref('#2563eb')
const customTitle = ref('')
const chatWindowRef = ref<InstanceType<typeof CsChatWindow> | null>(null)

function postToParent(type: string, payload?: Record<string, any>) {
  if (window.parent && window.parent !== window) {
    window.parent.postMessage({
      source: 'agy-cs-widget',
      type,
      payload: payload || {},
    }, '*')
  }
}

async function applyInjectedContext(payload: {
  buyerId?: string
  nickname?: string
  productUuid?: string
  orderNo?: string
  title?: string
  themeColor?: string
}) {
  if (payload.themeColor)
    themeColor.value = payload.themeColor
  if (payload.title)
    customTitle.value = payload.title
  if (payload.productUuid)
    csStore.setContextProduct(payload.productUuid)
  if (payload.orderNo)
    csStore.setContextOrder(payload.orderNo)
  if (payload.buyerId !== undefined && payload.buyerId !== csStore.visitor?.externalBuyerId)
    await csStore.switchBuyer(payload.buyerId, payload.nickname)
}

async function handleParentMessage(event: MessageEvent) {
  const msg = event.data
  if (!msg || typeof msg !== 'object' || msg.source !== 'agy-cs-host')
    return
  const payload = msg.payload || {}

  if (msg.type === 'CS_WIDGET_INIT' || msg.type === 'CS_WIDGET_SET_CONTEXT') {
    await applyInjectedContext(payload)
  } else if (msg.type === 'CS_WIDGET_SEND_PROMPT') {
    await applyInjectedContext(payload)
    if (payload.text)
      chatWindowRef.value?.sendMessage(payload.text, payload.orderNo, payload.productUuid)
  }
}

onMounted(async () => {
  const q = route.query
  const buyerId = typeof q.buyerId === 'string' ? q.buyerId.trim() : ''
  const nickname = typeof q.nickname === 'string' ? q.nickname.trim() : ''
  const productUuid = typeof q.productUuid === 'string' ? q.productUuid.trim() : ''
  const orderNo = typeof q.orderNo === 'string' ? q.orderNo.trim() : ''
  if (typeof q.themeColor === 'string' && q.themeColor.trim())
    themeColor.value = q.themeColor.trim()
  if (typeof q.title === 'string' && q.title.trim())
    customTitle.value = q.title.trim()

  window.addEventListener('message', handleParentMessage)
  try {
    await csStore.bootstrap({
      channel: 'WIDGET',
      externalBuyerId: buyerId || undefined,
      nickname: nickname || undefined,
      productUuid: productUuid || undefined,
      orderNo: orderNo || undefined,
    })
    postToParent('CS_WIDGET_READY', {
      visitorUuid: csStore.visitor?.uuid || '',
      sessionUuid: csStore.activeSession?.uuid || '',
    })
  } finally {
    initializing.value = false
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('message', handleParentMessage)
})
</script>

<template>
  <div class="h-screen w-screen overflow-hidden bg-white">
    <NSpin
      v-if="initializing"
      class="h-full w-full flex items-center justify-center"
      description="正在初始化在线客服..."
    />
    <CsChatWindow
      v-else
      ref="chatWindowRef"
      compact
      show-close-button
      :theme-color="themeColor"
      :custom-title="customTitle"
      @close-widget="postToParent('CS_WIDGET_CLOSE')"
      @unread-change="(cnt) => postToParent('CS_WIDGET_UNREAD', { count: cnt })"
    />
  </div>
</template>
