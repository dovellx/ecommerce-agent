<script setup lang="ts">
import { computed, ref } from 'vue'
import { NButton, NImage, NInput, NRate, NTag, useMessage } from 'naive-ui'
import csApi, { type CsActionConfirmInfo, type CsMessageInfo, resolveCsMediaUrl } from '@/api/cs'

const props = defineProps<{
  message: CsMessageInfo
  sessionUuid: string
}>()

const emit = defineEmits<{
  (e: 'consultProduct', productUuid: string, title: string): void
  (e: 'quickPrompt', text: string, orderNo?: string): void
  (e: 'requestHandoff', skillGroup?: string, reason?: string): void
  (e: 'openTicket', prefill?: { title?: string; category?: string; priority?: string; orderNo?: string; description?: string; source?: string }): void
  (e: 'actionConfirmed', resp: CsActionConfirmInfo): void
  (e: 'csatSubmitted', score: number, comment: string): void
}>()

const ms = useMessage()
const payload = computed<Record<string, any>>(() => props.message.payload || {})

// Action confirm local override state
const actionLoading = ref(false)
const actionStatusOverride = ref('')
const actionResultText = ref('')

const effectiveActionStatus = computed(() => actionStatusOverride.value || payload.value.status || 'PENDING')

// CSAT local state
const csatScore = ref<number>(payload.value.score || 5)
const csatComment = ref<string>(payload.value.comment || '')
const csatSubmitted = ref<boolean>(Boolean(payload.value.submitted))
const csatSubmitting = ref(false)

const imageSrc = computed(() => {
  const raw = payload.value.imageUrl
    || payload.value.url
    || (Array.isArray(payload.value.images) ? payload.value.images[0] : '')
    || props.message.content
  return resolveCsMediaUrl(raw)
})

const audioSrc = computed(() => {
  const raw = payload.value.audioUrl || payload.value.url || ''
  return resolveCsMediaUrl(raw)
})

const attachedImages = computed<string[]>(() => {
  const list: string[] = []
  if (Array.isArray(payload.value.images))
    list.push(...payload.value.images.filter(Boolean))
  else if (payload.value.imageUrl)
    list.push(payload.value.imageUrl)
  return list
})

async function handleActionDecision(decision: 'CONFIRM' | 'CANCEL') {
  const token = payload.value.actionToken
  if (!token || actionLoading.value)
    return
  actionLoading.value = true
  try {
    const res = await csApi.confirmAction({ actionToken: token, decision })
    if (res.success && res.data) {
      actionStatusOverride.value = res.data.status
      actionResultText.value = res.data.message
      ms.success(res.data.message || (decision === 'CONFIRM' ? '已确认提交' : '已取消操作'))
      emit('actionConfirmed', res.data)
    } else {
      ms.error(res.message || '操作处理失败')
    }
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '操作确认失败，请稍后重试')
  } finally {
    actionLoading.value = false
  }
}

async function handleSubmitCsat() {
  if (csatSubmitting.value || csatSubmitted.value)
    return
  csatSubmitting.value = true
  try {
    const targetSessionUuid = payload.value.sessionUuid || props.sessionUuid
    const res = await csApi.submitCsat(targetSessionUuid, {
      score: csatScore.value,
      comment: csatComment.value.trim(),
    })
    if (res.success) {
      csatSubmitted.value = true
      ms.success('感谢您的满意度评价！')
      emit('csatSubmitted', csatScore.value, csatComment.value.trim())
    } else {
      ms.error(res.message || '评价提交失败')
    }
  } catch (err: any) {
    ms.error(err?.response?.data?.message || '评价提交失败')
  } finally {
    csatSubmitting.value = false
  }
}
</script>

<template>
  <div class="cs-rich-card">
    <!-- IMAGE -->
    <div v-if="message.msgType === 'IMAGE'" class="space-y-1">
      <NImage
        v-if="imageSrc"
        :src="imageSrc"
        width="180"
        class="rounded-lg border border-gray-200 overflow-hidden"
        object-fit="cover"
      />
      <div v-if="message.content && !message.content.startsWith('[图片]')" class="text-xs opacity-90">
        {{ message.content }}
      </div>
    </div>

    <!-- AUDIO -->
    <div v-else-if="message.msgType === 'AUDIO'" class="space-y-1">
      <audio v-if="audioSrc" :src="audioSrc" controls class="h-8 max-w-[230px]" />
      <div v-if="message.content" class="text-xs">
        {{ message.content }}
      </div>
    </div>

    <!-- CARD_PRODUCT -->
    <div
      v-else-if="message.msgType === 'CARD_PRODUCT'"
      class="bg-white text-gray-800 rounded-xl border border-gray-200 p-3 w-full max-w-[340px] shadow-sm space-y-2.5"
    >
      <div class="text-xs font-semibold text-blue-700 flex items-center justify-between">
        <span>{{ payload.title || '为您推荐以下商品' }}</span>
        <span class="text-[10px] text-gray-400 font-normal">共 {{ (payload.products || []).length }} 款</span>
      </div>
      <div
        v-for="prod in payload.products || []"
        :key="prod.productUuid"
        class="flex gap-2.5 pt-2 border-t border-gray-100 first:border-t-0 first:pt-0"
      >
        <img
          v-if="prod.imageUrl"
          :src="resolveCsMediaUrl(prod.imageUrl)"
          class="w-16 h-16 rounded-lg object-cover bg-gray-100 flex-shrink-0"
          alt="product"
        >
        <div class="min-w-0 flex-1 space-y-1">
          <div class="text-xs font-semibold text-gray-800 line-clamp-2 leading-snug">
            {{ prod.title }}
          </div>
          <div class="text-[11px] text-gray-500 truncate">
            {{ prod.brand }} · 库存 {{ prod.stock }}
          </div>
          <div class="flex items-center justify-between gap-1">
            <div class="flex items-baseline gap-1">
              <span class="text-sm font-bold text-rose-600">¥{{ prod.price }}</span>
              <span v-if="prod.originalPrice && prod.originalPrice > prod.price" class="text-[10px] text-gray-400 line-through">
                ¥{{ prod.originalPrice }}
              </span>
            </div>
            <NTag size="tiny" :type="prod.support7dayReturn ? 'success' : 'warning'" :bordered="false">
              {{ prod.support7dayReturn ? '7天无理由' : '不支持7天退' }}
            </NTag>
          </div>
          <div class="pt-0.5 flex justify-end">
            <NButton
              size="tiny"
              type="primary"
              secondary
              @click="emit('consultProduct', prod.productUuid, prod.title)"
            >
              咨询该商品
            </NButton>
          </div>
        </div>
      </div>
    </div>

    <!-- CARD_ORDER -->
    <div
      v-else-if="message.msgType === 'CARD_ORDER'"
      class="bg-white text-gray-800 rounded-xl border border-gray-200 p-3 w-full max-w-[350px] shadow-sm space-y-2"
    >
      <div class="text-xs font-semibold text-indigo-700">
        {{ payload.title || '订单信息' }}
      </div>
      <div
        v-for="ord in payload.orders || []"
        :key="ord.orderNo"
        class="rounded-lg border border-gray-100 bg-slate-50/70 p-2.5 space-y-1.5"
      >
        <div class="flex items-center justify-between text-xs">
          <span class="font-mono font-semibold text-gray-800">{{ ord.orderNo }}</span>
          <NTag size="tiny" type="info">
            {{ ord.statusLabel || ord.status }}
          </NTag>
        </div>
        <div v-for="item in ord.items || []" :key="item.skuUuid || item.productTitle" class="flex items-center gap-2">
          <img
            v-if="item.imageUrl"
            :src="resolveCsMediaUrl(item.imageUrl)"
            class="w-10 h-10 rounded object-cover bg-gray-100 flex-shrink-0"
            alt="item"
          >
          <div class="min-w-0 flex-1">
            <div class="text-xs text-gray-700 truncate">
              {{ item.productTitle }}
            </div>
            <div class="text-[11px] text-gray-400">
              {{ item.skuName }} × {{ item.quantity }}
            </div>
          </div>
        </div>
        <div class="flex items-center justify-between text-xs pt-1 border-t border-gray-200/70">
          <span class="text-gray-500 truncate max-w-[180px]">{{ ord.receiverName }} {{ ord.receiverPhone }}</span>
          <span class="font-bold text-rose-600">¥{{ ord.payAmount }}</span>
        </div>
        <div class="flex flex-wrap gap-1.5 pt-1">
          <NButton
            size="tiny"
            secondary
            type="info"
            @click="emit('quickPrompt', `帮我查询订单 ${ord.orderNo} 的物流进度`, ord.orderNo)"
          >
            查物流
          </NButton>
          <NButton
            v-if="ord.canApplyAfterSale"
            size="tiny"
            secondary
            type="warning"
            @click="emit('quickPrompt', `我要对订单 ${ord.orderNo} 申请退货退款`, ord.orderNo)"
          >
            申请售后
          </NButton>
          <NButton
            v-if="ord.canChangeAddress"
            size="tiny"
            secondary
            @click="emit('quickPrompt', `我想修改订单 ${ord.orderNo} 的收货地址`, ord.orderNo)"
          >
            改地址
          </NButton>
          <NButton
            v-if="ord.canCancel"
            size="tiny"
            secondary
            type="error"
            @click="emit('quickPrompt', `帮我取消订单 ${ord.orderNo}`, ord.orderNo)"
          >
            取消订单
          </NButton>
        </div>
      </div>
    </div>

    <!-- CARD_LOGISTICS -->
    <div
      v-else-if="message.msgType === 'CARD_LOGISTICS'"
      class="bg-white text-gray-800 rounded-xl border p-3 w-full max-w-[350px] shadow-sm space-y-2"
      :class="payload.isException ? 'border-rose-300 bg-rose-50/30' : 'border-gray-200'"
    >
      <div class="flex items-center justify-between gap-2">
        <div class="text-xs font-semibold truncate">
          {{ payload.carrierName || '物流追踪' }} · {{ payload.trackingNo }}
        </div>
        <NTag size="tiny" :type="payload.isException ? 'error' : 'success'">
          {{ payload.statusLabel || payload.status }}
        </NTag>
      </div>
      <div v-if="payload.exceptionReason" class="text-xs text-rose-600 bg-rose-50 border border-rose-200 rounded px-2 py-1">
        异常告警：{{ payload.exceptionReason }}
      </div>
      <div class="space-y-1.5 max-h-44 overflow-y-auto pr-1">
        <div
          v-for="(trk, idx) in payload.tracks || []"
          :key="idx"
          class="text-[11px] border-l-2 pl-2.5"
          :class="idx === 0 ? 'border-blue-500 text-gray-800 font-medium' : 'border-gray-200 text-gray-500'"
        >
          <div class="text-[10px] text-gray-400">
            {{ trk.time }} · {{ trk.location }}
          </div>
          <div>{{ trk.description }}</div>
        </div>
      </div>
      <div v-if="payload.isException" class="pt-1 flex justify-end">
        <NButton
          size="tiny"
          type="error"
          secondary
          @click="emit('requestHandoff', 'AFTER_SALE', `物流异常催件：${payload.orderNo}`)"
        >
          转人工优先催件/核实
        </NButton>
      </div>
    </div>

    <!-- CARD_ACTION_CONFIRM -->
    <div
      v-else-if="message.msgType === 'CARD_ACTION_CONFIRM'"
      class="bg-white text-gray-800 rounded-xl border p-3.5 w-full max-w-[350px] shadow-sm space-y-2.5"
      :class="payload.riskLevel === 'HIGH' ? 'border-amber-400 bg-amber-50/40' : 'border-blue-300'"
    >
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs font-bold text-gray-800">{{ payload.title || '请确认业务操作' }}</span>
        <NTag
          size="tiny"
          :type="effectiveActionStatus === 'EXECUTED' ? 'success' : effectiveActionStatus === 'CANCELLED' ? 'default' : payload.riskLevel === 'HIGH' ? 'warning' : 'info'"
        >
          {{ effectiveActionStatus === 'EXECUTED' ? '已执行' : effectiveActionStatus === 'CANCELLED' ? '已取消' : '待您确认' }}
        </NTag>
      </div>
      <div class="text-xs text-gray-700 leading-relaxed">
        {{ payload.summary }}
      </div>
      <div
        v-if="payload.riskReasons?.length"
        class="rounded-lg bg-amber-50 border border-amber-200 px-2.5 py-1.5 text-[11px] text-amber-800 space-y-0.5"
      >
        <div class="font-semibold">
          风险与审核提示：
        </div>
        <div v-for="(r, idx) in payload.riskReasons" :key="idx">
          • {{ r }}
        </div>
      </div>
      <div v-if="actionResultText" class="text-xs text-emerald-700 bg-emerald-50 border border-emerald-200 rounded px-2 py-1">
        {{ actionResultText }}
      </div>
      <div v-if="effectiveActionStatus === 'PENDING'" class="flex justify-end gap-2 pt-1">
        <NButton size="small" :disabled="actionLoading" @click="handleActionDecision('CANCEL')">
          {{ payload.cancelButtonText || '取消操作' }}
        </NButton>
        <NButton
          size="small"
          :type="payload.riskLevel === 'HIGH' ? 'warning' : 'primary'"
          :loading="actionLoading"
          @click="handleActionDecision('CONFIRM')"
        >
          {{ payload.confirmButtonText || '确认提交' }}
        </NButton>
      </div>
    </div>

    <!-- CARD_CSAT -->
    <div
      v-else-if="message.msgType === 'CARD_CSAT'"
      class="bg-white text-gray-800 rounded-xl border border-emerald-200 p-3.5 w-full max-w-[330px] shadow-sm space-y-2.5"
    >
      <div class="text-xs font-bold text-emerald-800">
        {{ payload.title || '本次服务已结束，请为我们的服务评分' }}
      </div>
      <div class="text-[11px] text-gray-500">
        {{ payload.subtitle || '您的 1~5 星反馈将帮助我们持续提升服务体验' }}
      </div>
      <div class="flex items-center gap-2">
        <NRate v-model:value="csatScore" :readonly="csatSubmitted" />
        <span class="text-xs font-semibold text-amber-600">{{ csatScore }} 星</span>
      </div>
      <NInput
        v-if="!csatSubmitted"
        v-model:value="csatComment"
        type="textarea"
        :rows="2"
        size="small"
        placeholder="选填：欢迎留下您的宝贵建议..."
      />
      <div v-if="csatSubmitted" class="text-xs text-emerald-700 font-medium">
        已提交评价（{{ csatScore }} 星）{{ csatComment ? `：${csatComment}` : '' }}，感谢支持！
      </div>
      <div v-else class="flex justify-end">
        <NButton size="small" type="primary" :loading="csatSubmitting" @click="handleSubmitCsat">
          提交评价
        </NButton>
      </div>
    </div>

    <!-- SYSTEM_EVENT -->
    <div
      v-else-if="message.msgType === 'SYSTEM_EVENT'"
      class="inline-flex flex-col gap-1.5 rounded-xl px-3.5 py-2.5 text-xs max-w-[360px]"
      :class="['TICKET_CREATED', 'TICKET_STATUS_UPDATED', 'TICKET_DRAFT_CREATED'].includes(payload.eventType)
        ? 'bg-indigo-50/90 border border-indigo-200 text-indigo-900 items-start w-full'
        : 'bg-gray-100/90 text-gray-600 items-center'"
    >
      <template v-if="['TICKET_CREATED', 'TICKET_STATUS_UPDATED', 'TICKET_DRAFT_CREATED'].includes(payload.eventType)">
        <div class="w-full flex items-center justify-between gap-2">
          <span class="font-bold text-indigo-800">
            {{ payload.title || '工单处理进展' }}
          </span>
          <NTag v-if="payload.data?.statusLabel || payload.data?.status" size="tiny" type="info">
            {{ payload.data.statusLabel || payload.data.status }}
          </NTag>
        </div>
        <div class="text-xs text-slate-700 leading-relaxed">
          {{ message.content }}
        </div>
        <div v-if="payload.data?.ticketNo" class="text-[11px] text-indigo-700/80 flex flex-wrap gap-x-2 gap-y-0.5">
          <span class="font-mono">单号：{{ payload.data.ticketNo }}</span>
          <span v-if="payload.data.orderNo" class="font-mono">订单：{{ payload.data.orderNo }}</span>
          <span v-if="payload.data.assigneeName">专席：{{ payload.data.assigneeName }}</span>
        </div>
        <div v-if="payload.data?.resolution" class="text-[11px] text-emerald-700 bg-emerald-50 border border-emerald-200 rounded px-2 py-1 w-full">
          处理结论：{{ payload.data.resolution }}
        </div>
      </template>
      <template v-else>
        <span>{{ message.content || payload.title }}</span>
        <div v-if="(payload.handoffSuggested || payload.suggestTicket) && payload.eventType === 'HANDOFF_SUGGESTED'" class="flex flex-wrap gap-2">
          <NButton
            v-if="payload.handoffSuggested"
            size="tiny"
            type="primary"
            @click="emit('requestHandoff', payload.skillGroup || 'GENERAL', payload.reason || 'AI_SUGGESTED')"
          >
            转接人工客服
          </NButton>
          <NButton
            v-if="payload.suggestTicket"
            size="tiny"
            type="warning"
            secondary
            @click="emit('openTicket', {
              source: 'AI_ESCALATION',
              title: payload.data?.suggestedTicketTitle || '复杂售后专席跟进工单',
              category: payload.data?.suggestedTicketCategory || 'REFUND',
              priority: payload.data?.suggestedTicketPriority || 'P2',
              orderNo: payload.data?.orderNo || '',
              description: payload.data?.suggestedTicketDescription || '',
            })"
          >
            一键提交工单
          </NButton>
        </div>
      </template>
    </div>

    <!-- TEXT -->
    <div v-else class="text-sm whitespace-pre-wrap break-words leading-relaxed">
      {{ message.content }}
      <div v-if="attachedImages.length" class="flex flex-wrap gap-1.5 mt-2">
        <NImage
          v-for="(img, idx) in attachedImages"
          :key="idx"
          :src="resolveCsMediaUrl(img)"
          width="120"
          class="rounded border border-gray-200"
        />
      </div>
    </div>
  </div>
</template>
