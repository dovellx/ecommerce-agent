<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { NAvatar, NButton, NForm, NFormItem, NImage, NInput, NModal, NPopover, NSelect, NTag, useMessage } from 'naive-ui'
import CsRichCard from './CsRichCard.vue'
import csApi, {
  type CsActionConfirmInfo,
  type CsMessageInfo,
  type CsQueueStatusInfo,
  buildCustomerWsUrl,
  resolveCsMediaUrl,
} from '@/api/cs'
import { useCsStore } from '@/store'
import AudioRecorder from '@/components/AudioRecorder.vue'

const props = withDefaults(defineProps<{
  compact?: boolean
  themeColor?: string
  customTitle?: string
  showCloseButton?: boolean
}>(), {
  compact: false,
  themeColor: '#2563eb',
  customTitle: '',
  showCloseButton: false,
})

const emit = defineEmits<{
  (e: 'closeWidget'): void
  (e: 'unreadChange', count: number): void
  (e: 'ticketUpdated'): void
}>()

const csStore = useCsStore()
const ms = useMessage()

const messages = ref<CsMessageInfo[]>([])
const loadingMessages = ref(false)
const draftText = ref('')
const pendingImages = ref<string[]>([])
const uploadingImage = ref(false)
const sending = ref(false)
const showVoiceModal = ref(false)

// Buyer Ticket Creation Modal (offline / queue timeout / AI escalation)
const showTicketModal = ref(false)
const ticketSubmitting = ref(false)
const ticketForm = reactive({
  source: 'CUSTOMER_OFFLINE',
  category: 'REFUND',
  priority: 'P2',
  orderNo: '',
  title: '',
  description: '',
})
const ticketCategoryOptions = [
  { label: '退款售后', value: 'REFUND' },
  { label: '换货/补发', value: 'EXCHANGE' },
  { label: '物流催件/丢件', value: 'LOGISTICS' },
  { label: '服务投诉', value: 'COMPLAINT' },
  { label: '发票税务', value: 'INVOICE' },
  { label: '其他咨询', value: 'OTHER' },
]
const ticketPriorityOptions = [
  { label: 'P1 紧急 (2h)', value: 'P1' },
  { label: 'P2 高优 (8h)', value: 'P2' },
  { label: 'P3 普通 (24h)', value: 'P3' },
]

// Streaming & Realtime state
const wsConnected = ref(false)
const streamingText = ref('')
const streamingActive = ref(false)
const queueStatus = ref<CsQueueStatusInfo | null>(null)
const assignedAgentName = ref('')
const agentTyping = ref(false)
const msgScrollRef = ref<HTMLElement | null>(null)

let ws: WebSocket | null = null
let heartbeatTimer: ReturnType<typeof setInterval> | null = null
let reconnectTimer: ReturnType<typeof setTimeout> | null = null
let agentTypingTimer: ReturnType<typeof setTimeout> | null = null
let lastCustomerTypingSent = 0
let unmounted = false

const activeSession = computed(() => csStore.activeSession)
const sessionUuid = computed(() => activeSession.value?.uuid || '')
const sessionStatus = computed(() => activeSession.value?.status || 'AI_SERVING')
const isClosed = computed(() => sessionStatus.value === 'CLOSED')

const headerTitle = computed(() => props.customTitle || csStore.bot?.name || '小智电商客服')

const statusMeta = computed(() => {
  switch (sessionStatus.value) {
    case 'AGENT_SERVING':
      return { label: assignedAgentName.value ? `人工坐席：${assignedAgentName.value}` : '人工坐席接待中', type: 'success' as const }
    case 'QUEUING':
      return {
        label: queueStatus.value?.position ? `人工排队中 (第 ${queueStatus.value.position} 位)` : '人工排队中',
        type: 'warning' as const,
      }
    case 'CLOSED':
      return { label: '会话已结束', type: 'default' as const }
    default:
      return { label: 'AI 智能接待中', type: 'info' as const }
  }
})

function scrollToBottom() {
  nextTick(() => {
    if (msgScrollRef.value)
      msgScrollRef.value.scrollTop = msgScrollRef.value.scrollHeight
  })
}

function appendMessageUnique(msg?: CsMessageInfo | null) {
  if (!msg?.uuid)
    return
  const idx = messages.value.findIndex(m => m.uuid === msg.uuid)
  if (idx >= 0)
    messages.value.splice(idx, 1, msg)
  else
    messages.value.push(msg)
  scrollToBottom()
}

async function loadSessionMessages(targetUuid: string) {
  if (!targetUuid)
    return
  loadingMessages.value = true
  try {
    const res = await csApi.listMessages(targetUuid, 1, 100)
    if (res.success) {
      messages.value = res.data?.records || []
      scrollToBottom()
    }
    if (activeSession.value?.status === 'QUEUING') {
      const qRes = await csApi.getQueueStatus(targetUuid).catch(() => null)
      if (qRes?.success)
        queueStatus.value = qRes.data
    } else {
      queueStatus.value = null
    }
  } finally {
    loadingMessages.value = false
  }
}

async function ensureOpenSession() {
  if (!activeSession.value || activeSession.value.status === 'CLOSED') {
    await csStore.startNewSession()
    if (csStore.activeSession?.uuid)
      await loadSessionMessages(csStore.activeSession.uuid)
  }
}

function openTicketModal(prefill?: {
  title?: string
  category?: string
  priority?: string
  orderNo?: string
  description?: string
  source?: string
}) {
  ticketForm.source = prefill?.source || 'CUSTOMER_OFFLINE'
  ticketForm.category = prefill?.category || 'REFUND'
  ticketForm.priority = prefill?.priority || 'P2'
  ticketForm.orderNo = prefill?.orderNo || csStore.contextOrderNo || ''
  ticketForm.title = prefill?.title || (ticketForm.orderNo ? `订单 ${ticketForm.orderNo} 售后/物流跟进` : '')
  ticketForm.description = prefill?.description || ''
  showTicketModal.value = true
}

async function submitCustomerTicket() {
  if (!ticketForm.title.trim()) {
    ms.warning('请填写工单标题')
    return
  }
  ticketSubmitting.value = true
  try {
    const res = await csApi.createTicket({
      sessionUuid: sessionUuid.value || undefined,
      orderNo: ticketForm.orderNo.trim() || undefined,
      source: ticketForm.source,
      category: ticketForm.category,
      priority: ticketForm.priority,
      title: ticketForm.title.trim(),
      description: ticketForm.description.trim() || undefined,
    })
    if (res.success && res.data?.ticket) {
      ms.success(`工单 ${res.data.ticket.ticketNo} 已提交，处理进展将实时推送给您！`)
      showTicketModal.value = false
      if (sessionUuid.value)
        await loadSessionMessages(sessionUuid.value)
      emit('ticketUpdated')
    } else {
      ms.error(res.message || '提交工单失败')
    }
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '提交工单失败')
  } finally {
    ticketSubmitting.value = false
  }
}

async function sendMessage(overrideText?: string, overrideOrderNo?: string, overrideProductUuid?: string) {
  await ensureOpenSession()
  const targetUuid = csStore.activeSession?.uuid
  if (!targetUuid)
    return

  const text = (overrideText !== undefined ? overrideText : draftText.value).trim()
  const imgs = overrideText !== undefined ? [] : [...pendingImages.value]
  if (!text && imgs.length === 0)
    return

  const content = text || '[图片]'
  const msgType = (!text && imgs.length > 0) ? 'IMAGE' : 'TEXT'
  const contextOrderNo = overrideOrderNo || csStore.contextOrderNo || undefined
  const contextProductUuid = overrideProductUuid || csStore.contextProductUuid || undefined

  if (overrideText === undefined) {
    draftText.value = ''
    pendingImages.value = []
  }

  // Prefer WebSocket when open for real-time AI streaming & agent duplex
  if (ws && ws.readyState === WebSocket.OPEN) {
    if (sessionStatus.value === 'AI_SERVING') {
      streamingText.value = ''
      streamingActive.value = true
    }
    ws.send(JSON.stringify({
      event: 'SEND_MSG',
      requestId: `req_${Date.now()}`,
      sessionUuid: targetUuid,
      data: {
        msgType,
        content,
        images: imgs,
        payload: imgs.length > 0 ? { imageUrl: imgs[0], images: imgs } : {},
        contextProductUuid,
        contextOrderNo,
      },
    }))
    scrollToBottom()
    return
  }

  // HTTP fallback when WS not connected
  sending.value = true
  try {
    const res = await csApi.sendMessage(targetUuid, {
      msgType,
      content,
      images: imgs,
      payload: imgs.length > 0 ? { imageUrl: imgs[0], images: imgs } : {},
      contextProductUuid,
      contextOrderNo,
    })
    if (res.success && res.data) {
      appendMessageUnique(res.data.customerMessage)
      for (const reply of res.data.replyMessages || [])
        appendMessageUnique(reply)
      if (activeSession.value && res.data.sessionStatus)
        csStore.setActiveSession({ ...activeSession.value, status: res.data.sessionStatus })
      if (res.data.sessionStatus === 'QUEUING') {
        const qRes = await csApi.getQueueStatus(targetUuid).catch(() => null)
        if (qRes?.success)
          queueStatus.value = qRes.data
      }
    } else {
      ms.error(res.message || '发送失败')
    }
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '消息发送失败')
  } finally {
    sending.value = false
  }
}

async function handleImageUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file)
    return
  uploadingImage.value = true
  try {
    const res = await csApi.uploadImage(file)
    if (res.success && res.data?.url)
      pendingImages.value.push(res.data.url)
    else
      ms.error(res.message || '图片上传失败')
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '图片上传失败')
  } finally {
    uploadingImage.value = false
  }
}

async function handleVoiceSubmitted(uuid: string, url: string, duration: number, transcript?: string) {
  showVoiceModal.value = false
  await ensureOpenSession()
  const targetUuid = csStore.activeSession?.uuid
  if (!targetUuid)
    return
  if (transcript && transcript.trim()) {
    await sendMessage(transcript.trim())
    return
  }
  // If ASR is not configured on backend, send structured AUDIO message
  const res = await csApi.sendMessage(targetUuid, {
    msgType: 'AUDIO',
    content: `[语音消息 ${Math.max(1, Math.round(duration))}秒]`,
    payload: { audioUuid: uuid, audioUrl: url, duration },
  })
  if (res.success && res.data) {
    appendMessageUnique(res.data.customerMessage)
    for (const r of res.data.replyMessages || [])
      appendMessageUnique(r)
  }
}

async function handleRequestHandoff(skillGroup?: string, reason?: string) {
  await ensureOpenSession()
  const targetUuid = csStore.activeSession?.uuid
  if (!targetUuid)
    return
  try {
    const res = await csApi.requestHandoff(targetUuid, {
      skillGroup: skillGroup || undefined,
      reason: reason || 'EXPLICIT_REQUEST',
    })
    if (res.success && res.data) {
      queueStatus.value = res.data
      if (activeSession.value) {
        csStore.setActiveSession({
          ...activeSession.value,
          status: res.data.status as any,
          skillGroup: res.data.skillGroup,
        })
      }
      if (res.data.status === 'AGENT_SERVING') {
        assignedAgentName.value = res.data.assignedAgentName || '人工客服'
        ms.success(`已接入人工坐席：${assignedAgentName.value}`)
      } else {
        ms.info(`已进入人工排队队列（当前第 ${res.data.position} 位）`)
      }
      await loadSessionMessages(targetUuid)
    } else {
      ms.error(res.message || '转人工失败')
    }
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '转人工失败')
  }
}

async function handleCancelQueue() {
  if (!sessionUuid.value)
    return
  const res = await csApi.cancelHandoff(sessionUuid.value)
  if (res.success && res.data) {
    queueStatus.value = null
    csStore.setActiveSession(res.data)
    ms.info('已取消排队，继续由 AI 客服为您服务')
    await loadSessionMessages(sessionUuid.value)
  }
}

async function handleCloseSession() {
  if (!sessionUuid.value || isClosed.value)
    return
  const res = await csApi.closeSession(sessionUuid.value)
  if (res.success && res.data) {
    queueStatus.value = null
    csStore.setActiveSession(res.data)
    await loadSessionMessages(sessionUuid.value)
    ms.success('会话已结束，欢迎为本次服务评分')
  }
}

async function handleStartNewSession() {
  streamingActive.value = false
  streamingText.value = ''
  queueStatus.value = null
  assignedAgentName.value = ''
  const res = await csStore.startNewSession()
  if (res.success && res.data)
    await loadSessionMessages(res.data.uuid)
}

async function handleSwitchSession(targetUuid: string) {
  const found = csStore.sessions.find(s => s.uuid === targetUuid)
  if (found) {
    csStore.setActiveSession(found)
    await loadSessionMessages(found.uuid)
  }
}

async function handleFeedback(msg: CsMessageInfo, value: 'LIKE' | 'DISLIKE') {
  if (!sessionUuid.value)
    return
  const next = msg.feedback === value ? 'NONE' : value
  const res = await csApi.submitFeedback(sessionUuid.value, msg.uuid, next)
  if (res.success && res.data) {
    msg.feedback = res.data.feedback
    if (next === 'LIKE')
      ms.success('感谢您的认可！')
    else if (next === 'DISLIKE')
      ms.info('已记录您的反馈，如需人工进一步协助可点击上方「转人工」')
  }
}

function handleActionConfirmed(resp: CsActionConfirmInfo) {
  if (resp.systemMessage)
    appendMessageUnique(resp.systemMessage)
}

function handleConsultProduct(productUuid: string, title: string) {
  csStore.setContextProduct(productUuid, title)
  sendMessage(`我想了解商品「${title}」的参数、优惠和售后政策`, undefined, productUuid)
}

function handleEditorKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

function notifyTyping() {
  if (!ws || ws.readyState !== WebSocket.OPEN || sessionStatus.value !== 'AGENT_SERVING' || !sessionUuid.value)
    return
  const now = Date.now()
  if (now - lastCustomerTypingSent < 1800)
    return
  lastCustomerTypingSent = now
  ws.send(JSON.stringify({
    event: 'TYPING',
    sessionUuid: sessionUuid.value,
    data: { isTyping: true },
  }))
}

function connectCustomerWebSocket() {
  const token = csStore.visitorToken || csApi.getStoredVisitorToken()
  if (!token || unmounted)
    return
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING))
    return
  try {
    ws = new WebSocket(buildCustomerWsUrl(token))
  } catch {
    scheduleReconnect()
    return
  }
  ws.onopen = () => {
    wsConnected.value = true
    if (heartbeatTimer)
      clearInterval(heartbeatTimer)
    heartbeatTimer = setInterval(() => {
      if (ws && ws.readyState === WebSocket.OPEN)
        ws.send(JSON.stringify({ event: 'PING', timestamp: Date.now() }))
    }, 25000)
  }
  ws.onmessage = (evt) => {
    try {
      const frame = JSON.parse(evt.data)
      handleWsFrame(frame)
    } catch {
      // ignore malformed frame
    }
  }
  ws.onclose = () => {
    wsConnected.value = false
    if (heartbeatTimer) {
      clearInterval(heartbeatTimer)
      heartbeatTimer = null
    }
    if (!unmounted)
      scheduleReconnect()
  }
  ws.onerror = () => {
    wsConnected.value = false
  }
}

function scheduleReconnect() {
  if (reconnectTimer || unmounted)
    return
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null
    connectCustomerWebSocket()
  }, 3000)
}

function handleWsFrame(frame: any) {
  const event = frame?.event
  const sessUuid = frame?.sessionUuid
  const data = frame?.data || {}

  switch (event) {
    case 'AI_STREAM_CHUNK': {
      if (!sessUuid || sessUuid === sessionUuid.value) {
        streamingActive.value = true
        streamingText.value += data.chunk || ''
        scrollToBottom()
      }
      break
    }
    case 'AI_STREAM_DONE': {
      streamingActive.value = false
      streamingText.value = ''
      if (data.customerMessage)
        appendMessageUnique(data.customerMessage)
      if (Array.isArray(data.replyMessages)) {
        for (const r of data.replyMessages)
          appendMessageUnique(r)
      }
      if (activeSession.value && data.sessionStatus)
        csStore.setActiveSession({ ...activeSession.value, status: data.sessionStatus })
      break
    }
    case 'MSG_NEW': {
      const msg: CsMessageInfo | undefined = data.message
      if (msg && (!sessUuid || sessUuid === sessionUuid.value)) {
        appendMessageUnique(msg)
        if (msg.senderType === 'AGENT' || msg.senderType === 'AI')
          emit('unreadChange', 1)
      }
      break
    }
    case 'QUEUE_POSITION': {
      if (!sessUuid || sessUuid === sessionUuid.value) {
        queueStatus.value = data
        if (activeSession.value)
          csStore.setActiveSession({ ...activeSession.value, status: 'QUEUING', skillGroup: data.skillGroup || activeSession.value.skillGroup })
      }
      break
    }
    case 'SESSION_ASSIGNED': {
      if (!sessUuid || sessUuid === sessionUuid.value) {
        queueStatus.value = null
        assignedAgentName.value = data.agentName || '人工客服'
        if (activeSession.value)
          csStore.setActiveSession({ ...activeSession.value, status: 'AGENT_SERVING', assignedAgentUuid: data.agentUuid || '' })
        if (data.systemMessage)
          appendMessageUnique(data.systemMessage)
      }
      break
    }
    case 'SESSION_RELEASED': {
      if (!sessUuid || sessUuid === sessionUuid.value) {
        queueStatus.value = null
        assignedAgentName.value = ''
        if (activeSession.value)
          csStore.setActiveSession({ ...activeSession.value, status: 'AI_SERVING', assignedAgentUuid: '' })
        if (data.systemMessage)
          appendMessageUnique(data.systemMessage)
      }
      break
    }
    case 'SESSION_CLOSED': {
      if (!sessUuid || sessUuid === sessionUuid.value) {
        queueStatus.value = null
        if (activeSession.value)
          csStore.setActiveSession({ ...activeSession.value, status: 'CLOSED' })
        if (data.systemMessage)
          appendMessageUnique(data.systemMessage)
      }
      break
    }
    case 'TICKET_UPDATED': {
      if (data.message)
        ms.info(data.message)
      emit('ticketUpdated')
      break
    }
    case 'TYPING': {
      if (sessUuid === sessionUuid.value && data.senderType === 'AGENT') {
        agentTyping.value = Boolean(data.isTyping)
        if (agentTypingTimer)
          clearTimeout(agentTypingTimer)
        agentTypingTimer = setTimeout(() => {
          agentTyping.value = false
        }, 3000)
      }
      break
    }
    case 'ERROR': {
      streamingActive.value = false
      streamingText.value = ''
      if (data.message)
        ms.error(data.message)
      break
    }
    default:
      break
  }
}

watch(
  () => csStore.activeSession?.uuid,
  (nextUuid, prevUuid) => {
    if (nextUuid && nextUuid !== prevUuid)
      loadSessionMessages(nextUuid)
  },
)

watch(
  () => csStore.visitorToken,
  (nextToken) => {
    if (nextToken && !wsConnected.value)
      connectCustomerWebSocket()
  },
)

onMounted(() => {
  if (csStore.activeSession?.uuid)
    loadSessionMessages(csStore.activeSession.uuid)
  if (csStore.visitorToken)
    connectCustomerWebSocket()
})

onBeforeUnmount(() => {
  unmounted = true
  if (heartbeatTimer)
    clearInterval(heartbeatTimer)
  if (reconnectTimer)
    clearTimeout(reconnectTimer)
  if (agentTypingTimer)
    clearTimeout(agentTypingTimer)
  if (ws) {
    ws.close()
    ws = null
  }
})

defineExpose({
  sendMessage,
  handleRequestHandoff,
  handleStartNewSession,
  openTicketModal,
})
</script>

<template>
  <div class="h-full flex flex-col bg-slate-50/70 overflow-hidden">
    <!-- 顶部客服栏 -->
    <div
      class="px-3.5 py-2.5 text-white flex items-center justify-between gap-2 shadow-sm flex-shrink-0"
      :style="{ background: `linear-gradient(135deg, ${themeColor}, #1d4ed8)` }"
    >
      <div class="flex items-center gap-2.5 min-w-0">
        <NAvatar round size="small" class="bg-white/20 text-white font-bold flex-shrink-0">
          智
        </NAvatar>
        <div class="min-w-0">
          <div class="text-sm font-semibold truncate flex items-center gap-1.5">
            <span>{{ headerTitle }}</span>
            <span
              class="inline-block w-2 h-2 rounded-full"
              :class="wsConnected ? 'bg-emerald-300' : 'bg-amber-300'"
              :title="wsConnected ? '实时通道在线' : 'HTTP 兼容模式'"
            />
          </div>
          <div class="text-[11px] text-white/85 truncate flex items-center gap-1.5">
            <span>{{ statusMeta.label }}</span>
            <span v-if="agentTyping" class="animate-pulse">· 坐席正在输入...</span>
          </div>
        </div>
      </div>

      <div class="flex items-center gap-1.5 flex-shrink-0">
        <NPopover v-if="!compact" trigger="click" placement="bottom-end" :width="260">
          <template #trigger>
            <NButton size="tiny" quaternary class="!text-white">
              历史会话
            </NButton>
          </template>
          <div class="space-y-1.5 max-h-64 overflow-y-auto">
            <div class="flex items-center justify-between pb-1 border-b border-gray-100">
              <span class="text-xs font-semibold">近期会话</span>
              <NButton size="tiny" type="primary" text @click="handleStartNewSession">
                + 新建
              </NButton>
            </div>
            <div
              v-for="s in csStore.sessions"
              :key="s.uuid"
              class="p-2 rounded text-xs cursor-pointer hover:bg-blue-50"
              :class="s.uuid === sessionUuid ? 'bg-blue-50 font-semibold text-blue-700' : 'text-gray-700'"
              @click="handleSwitchSession(s.uuid)"
            >
              <div class="truncate">
                {{ s.title || '新咨询会话' }}
              </div>
              <div class="text-[10px] text-gray-400 flex justify-between mt-0.5">
                <span>{{ s.status }}</span>
                <span>{{ (s.lastMessageTime || '').slice(5, 16) }}</span>
              </div>
            </div>
          </div>
        </NPopover>

        <NButton
          v-if="sessionStatus === 'AI_SERVING'"
          size="tiny"
          secondary
          class="!bg-white/20 !text-white !border-white/30"
          @click="handleRequestHandoff('GENERAL', 'EXPLICIT_REQUEST')"
        >
          转人工
        </NButton>
        <NButton
          v-else-if="sessionStatus === 'QUEUING'"
          size="tiny"
          secondary
          class="!bg-amber-400/90 !text-slate-900"
          @click="handleCancelQueue"
        >
          取消排队
        </NButton>
        <NButton
          v-if="!isClosed"
          size="tiny"
          quaternary
          class="!text-white"
          @click="handleCloseSession"
        >
          结束评价
        </NButton>
        <NButton
          v-else
          size="tiny"
          secondary
          class="!bg-white !text-blue-700"
          @click="handleStartNewSession"
        >
          新会话
        </NButton>
        <NButton
          v-if="showCloseButton"
          size="tiny"
          quaternary
          class="!text-white !px-1.5"
          @click="emit('closeWidget')"
        >
          ✕
        </NButton>
      </div>
    </div>

    <!-- 排队状态横幅 -->
    <div
      v-if="sessionStatus === 'QUEUING'"
      class="px-3.5 py-2 bg-amber-50 border-b border-amber-200 flex items-center justify-between gap-2 text-xs text-amber-900 flex-shrink-0"
    >
      <div class="space-y-0.5">
        <div class="font-semibold">
          正在为您转接「{{ queueStatus?.skillGroup || activeSession?.skillGroup || 'GENERAL' }}」人工专席，当前排在第 {{ queueStatus?.position || 1 }} 位
        </div>
        <div class="text-[11px] text-amber-700">
          <template v-if="queueStatus?.suggestTicket">
            当前暂无在线人工坐席，您可继续留言说明诉求，或点击「取消排队」继续由 AI 智能客服协助。
          </template>
          <template v-else>
            预计等待约 {{ queueStatus?.estimatedWaitSeconds || 45 }} 秒，期间可继续补充问题描述。
          </template>
        </div>
      </div>
      <div class="flex items-center gap-1.5 flex-shrink-0">
        <NButton
          size="tiny"
          type="primary"
          @click="openTicketModal({ source: 'CUSTOMER_OFFLINE', title: '排队超时/离线留言跟进工单' })"
        >
          留言建工单
        </NButton>
        <NButton size="tiny" type="warning" secondary @click="handleCancelQueue">
          取消排队
        </NButton>
      </div>
    </div>

    <!-- 当前附带商品/订单上下文提示条 -->
    <div
      v-if="csStore.contextProductUuid || csStore.contextOrderNo"
      class="px-3.5 py-1.5 bg-blue-50 border-b border-blue-100 flex items-center justify-between text-xs text-blue-800 flex-shrink-0"
    >
      <div class="flex items-center gap-2 truncate">
        <NTag size="tiny" type="info">
          当前上下文
        </NTag>
        <span v-if="csStore.contextProductUuid" class="truncate">
          商品：{{ csStore.contextProductTitle || csStore.contextProductUuid }}
        </span>
        <span v-if="csStore.contextOrderNo" class="font-mono">
          订单：{{ csStore.contextOrderNo }}
        </span>
      </div>
      <NButton text size="tiny" type="primary" @click="csStore.clearContext()">
        清除
      </NButton>
    </div>

    <!-- 消息列表区 -->
    <div ref="msgScrollRef" class="flex-1 overflow-y-auto p-3.5 space-y-3">
      <!-- 猜你想问引导卡 -->
      <div
        v-if="csStore.bot?.quickQuestions?.length && messages.length <= 2"
        class="rounded-xl bg-white border border-blue-100 p-3 shadow-2xs space-y-2"
      >
        <div class="text-xs font-semibold text-blue-800">
          猜你想问
        </div>
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="(q, idx) in csStore.bot.quickQuestions"
            :key="idx"
            type="button"
            class="text-xs px-2.5 py-1 rounded-full bg-blue-50 hover:bg-blue-100 text-blue-700 border border-blue-200/70 transition-colors cursor-pointer"
            @click="sendMessage(q)"
          >
            {{ q }}
          </button>
        </div>
      </div>

      <div v-if="loadingMessages" class="py-8 text-center text-xs text-gray-400">
        正在加载对话记录...
      </div>

      <template v-for="msg in messages" :key="msg.uuid">
        <!-- SYSTEM / CSAT 居中展示 -->
        <div
          v-if="msg.senderType === 'SYSTEM' || msg.msgType === 'CARD_CSAT'"
          class="flex justify-center"
        >
          <CsRichCard
            :message="msg"
            :session-uuid="sessionUuid"
            @request-handoff="handleRequestHandoff"
            @open-ticket="openTicketModal"
          />
        </div>

        <!-- 买家消息（右侧） -->
        <div v-else-if="msg.senderType === 'CUSTOMER'" class="flex justify-end items-start gap-2">
          <div class="max-w-[82%] flex flex-col items-end space-y-1">
            <div
              class="rounded-2xl rounded-tr-sm px-3.5 py-2 text-white shadow-2xs"
              :style="{ backgroundColor: themeColor }"
            >
              <CsRichCard :message="msg" :session-uuid="sessionUuid" />
            </div>
          </div>
        </div>

        <!-- AI / 人工坐席消息（左侧） -->
        <div v-else class="flex items-start gap-2 max-w-[88%]">
          <NAvatar
            round
            size="small"
            class="flex-shrink-0 text-white font-semibold"
            :class="msg.senderType === 'AGENT' ? 'bg-emerald-600' : 'bg-blue-600'"
          >
            {{ msg.senderType === 'AGENT' ? '人' : '智' }}
          </NAvatar>
          <div class="space-y-1 min-w-0 flex-1">
            <div class="text-[11px] text-gray-400 flex items-center gap-1.5">
              <span>{{ msg.senderType === 'AGENT' ? (assignedAgentName || '人工专席') : headerTitle }}</span>
              <NTag v-if="msg.isHitKb" size="tiny" type="success" :bordered="false">
                政策依据
              </NTag>
            </div>
            <div
              :class="
                msg.msgType === 'TEXT'
                  ? 'rounded-2xl rounded-tl-sm bg-white border border-gray-200/90 px-3.5 py-2.5 shadow-2xs text-gray-800'
                  : ''
              "
            >
              <CsRichCard
                :message="msg"
                :session-uuid="sessionUuid"
                @consult-product="handleConsultProduct"
                @quick-prompt="(txt, ordNo) => sendMessage(txt, ordNo)"
                @request-handoff="handleRequestHandoff"
                @action-confirmed="handleActionConfirmed"
              />
            </div>

            <!-- AI 文本消息点赞 / 点踩 -->
            <div
              v-if="msg.senderType === 'AI' && msg.msgType === 'TEXT'"
              class="flex items-center gap-2 pl-1 text-[11px] text-gray-400"
            >
              <button
                type="button"
                class="hover:text-emerald-600 transition-colors cursor-pointer"
                :class="msg.feedback === 'LIKE' ? 'text-emerald-600 font-semibold' : ''"
                @click="handleFeedback(msg, 'LIKE')"
              >
                👍 有帮助
              </button>
              <button
                type="button"
                class="hover:text-rose-500 transition-colors cursor-pointer"
                :class="msg.feedback === 'DISLIKE' ? 'text-rose-500 font-semibold' : ''"
                @click="handleFeedback(msg, 'DISLIKE')"
              >
                👎 没解决
              </button>
            </div>
          </div>
        </div>
      </template>

      <!-- AI 实时流式输出气泡 -->
      <div v-if="streamingActive" class="flex items-start gap-2 max-w-[88%]">
        <NAvatar round size="small" class="bg-blue-600 text-white font-semibold flex-shrink-0">
          智
        </NAvatar>
        <div class="rounded-2xl rounded-tl-sm bg-white border border-blue-200 px-3.5 py-2.5 text-sm text-gray-800 whitespace-pre-wrap shadow-2xs">
          {{ streamingText || '正在为您核查商品、订单与商城政策...' }}
          <span class="inline-block w-1.5 h-3.5 bg-blue-500 ml-0.5 animate-pulse align-middle" />
        </div>
      </div>
    </div>

    <!-- 底部输入区 -->
    <div class="bg-white border-t border-gray-200 p-2.5 space-y-2 flex-shrink-0">
      <!-- 待发图片预览 -->
      <div v-if="pendingImages.length" class="flex flex-wrap gap-2 px-1">
        <div v-for="(img, idx) in pendingImages" :key="img" class="relative">
          <NImage :src="resolveCsMediaUrl(img)" width="56" height="56" object-fit="cover" class="rounded border border-gray-200" />
          <button
            type="button"
            class="absolute -top-1.5 -right-1.5 w-4 h-4 rounded-full bg-gray-800 text-white text-[10px] flex items-center justify-center cursor-pointer"
            @click="pendingImages.splice(idx, 1)"
          >
            ×
          </button>
        </div>
      </div>

      <div class="flex items-center justify-between px-0.5">
        <div class="flex items-center gap-1.5">
          <label class="inline-flex">
            <input
              type="file"
              accept="image/*"
              class="hidden"
              :disabled="uploadingImage || isClosed"
              @change="handleImageUpload"
            >
            <NButton tag="span" size="tiny" secondary :loading="uploadingImage" :disabled="isClosed">
              📷 发图/破损照
            </NButton>
          </label>
          <NButton size="tiny" secondary :disabled="isClosed" @click="showVoiceModal = true">
            🎤 语音输入
          </NButton>
        </div>
        <NButton
          v-if="isClosed"
          size="tiny"
          type="primary"
          @click="handleStartNewSession"
        >
          会话已结束，点此发起新咨询
        </NButton>
      </div>

      <div class="flex gap-2 items-end">
        <NInput
          v-model:value="draftText"
          type="textarea"
          :autosize="{ minRows: compact ? 1 : 2, maxRows: 4 }"
          :disabled="isClosed"
          placeholder="请输入商品咨询、订单号或售后问题，Enter 发送..."
          @keydown="handleEditorKeydown"
          @input="notifyTyping"
        />
        <NButton
          type="primary"
          :loading="sending"
          :disabled="isClosed || (!draftText.trim() && pendingImages.length === 0)"
          :style="{ backgroundColor: themeColor, borderColor: themeColor }"
          @click="sendMessage()"
        >
          发送
        </NButton>
      </div>
    </div>

    <!-- 轻量语音输入弹窗 -->
    <NModal v-model:show="showVoiceModal" preset="card" title="语音输入（可选 ASR 转文字）" style="width: 360px">
      <AudioRecorder
        @submitted="handleVoiceSubmitted"
        @exit="showVoiceModal = false"
      />
    </NModal>

    <!-- 买家提交工单弹窗（离线/排队超时留言 & AI复杂售后引导） -->
    <NModal v-model:show="showTicketModal" preset="card" title="提交售后服务工单" style="width: 440px">
      <NForm :model="ticketForm" label-placement="top" size="small">
        <NFormItem label="工单标题" required>
          <NInput v-model:value="ticketForm.title" placeholder="例如：包裹破损理赔 / 物流滞留核实" />
        </NFormItem>
        <div class="grid grid-cols-2 gap-2">
          <NFormItem label="问题类型">
            <NSelect v-model:value="ticketForm.category" :options="ticketCategoryOptions" />
          </NFormItem>
          <NFormItem label="紧急程度">
            <NSelect v-model:value="ticketForm.priority" :options="ticketPriorityOptions" />
          </NFormItem>
        </div>
        <NFormItem label="关联订单号（可选）">
          <NInput v-model:value="ticketForm.orderNo" placeholder="如 ORD202611280008" />
        </NFormItem>
        <NFormItem label="详细描述">
          <NInput
            v-model:value="ticketForm.description"
            type="textarea"
            :rows="3"
            placeholder="请补充您的具体诉求，若当前会话已上传破损照片将自动附带"
          />
        </NFormItem>
      </NForm>
      <template #footer>
        <div class="flex justify-end gap-2">
          <NButton size="small" @click="showTicketModal = false">
            取消
          </NButton>
          <NButton size="small" type="primary" :loading="ticketSubmitting" @click="submitCustomerTicket">
            确认提交工单
          </NButton>
        </div>
      </template>
    </NModal>
  </div>
</template>
