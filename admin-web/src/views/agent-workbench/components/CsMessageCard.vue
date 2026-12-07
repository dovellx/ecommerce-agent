<template>
  <div class="cs-card-wrapper">
    <!-- IMAGE -->
    <div v-if="message.msgType === 'IMAGE'" class="space-y-1">
      <n-image
        v-if="imageSrc"
        :src="imageSrc"
        width="180"
        class="rounded border border-gray-200"
        object-fit="cover"
      />
      <div
        v-if="message.content && !message.content.startsWith('[图片]')"
        class="text-xs opacity-80"
      >
        {{ message.content }}
      </div>
    </div>

    <!-- AUDIO -->
    <div v-else-if="message.msgType === 'AUDIO'" class="space-y-1">
      <audio v-if="audioSrc" :src="audioSrc" controls class="h-8 max-w-[240px]"></audio>
      <div v-if="message.content" class="text-xs">{{ message.content }}</div>
    </div>

    <!-- CARD_PRODUCT -->
    <div
      v-else-if="message.msgType === 'CARD_PRODUCT'"
      class="bg-white text-gray-800 rounded-lg border border-gray-200 p-3 w-[320px] shadow-sm space-y-2"
    >
      <div class="text-xs font-semibold text-blue-700">
        {{ payload.title || '推荐商品' }}
      </div>
      <div
        v-for="prod in payload.products || []"
        :key="prod.productUuid"
        class="flex gap-2 border-t border-gray-100 pt-2 first:border-t-0 first:pt-0"
      >
        <img
          v-if="prod.imageUrl"
          :src="resolveCsMediaUrl(prod.imageUrl)"
          class="w-14 h-14 rounded object-cover flex-shrink-0 bg-gray-100"
          alt="product"
        />
        <div class="min-w-0 flex-1">
          <div class="text-xs font-medium truncate">{{ prod.title }}</div>
          <div class="text-[11px] text-gray-500">{{ prod.brand }} · {{ prod.spuCode }}</div>
          <div class="flex items-center justify-between mt-1">
            <span class="text-sm font-bold text-red-600">¥{{ prod.price }}</span>
            <n-tag size="tiny" :type="prod.support7dayReturn ? 'success' : 'warning'">
              {{ prod.support7dayReturn ? '7天无理由' : '不支持7天无理由' }}
            </n-tag>
          </div>
        </div>
      </div>
    </div>

    <!-- CARD_ORDER -->
    <div
      v-else-if="message.msgType === 'CARD_ORDER'"
      class="bg-white text-gray-800 rounded-lg border border-gray-200 p-3 w-[330px] shadow-sm space-y-2"
    >
      <div class="text-xs font-semibold text-indigo-700">{{ payload.title || '订单信息' }}</div>
      <div
        v-for="ord in payload.orders || []"
        :key="ord.orderNo"
        class="border border-gray-100 rounded p-2 space-y-1 bg-gray-50/60"
      >
        <div class="flex items-center justify-between text-xs">
          <span class="font-mono font-medium">{{ ord.orderNo }}</span>
          <n-tag size="tiny" type="info">{{ ord.statusLabel || ord.status }}</n-tag>
        </div>
        <div
          v-for="item in ord.items || []"
          :key="item.skuUuid || item.productTitle"
          class="text-[11px] text-gray-600 truncate"
        >
          {{ item.productTitle }} × {{ item.quantity }}
        </div>
        <div class="flex justify-between text-xs pt-1 border-t border-gray-100">
          <span class="text-gray-500">{{ ord.receiverName }} {{ ord.receiverPhone }}</span>
          <span class="font-semibold text-red-600">实付 ¥{{ ord.payAmount }}</span>
        </div>
      </div>
    </div>

    <!-- CARD_LOGISTICS -->
    <div
      v-else-if="message.msgType === 'CARD_LOGISTICS'"
      class="bg-white text-gray-800 rounded-lg border p-3 w-[330px] shadow-sm space-y-2"
      :class="payload.isException ? 'border-red-300 bg-red-50/40' : 'border-gray-200'"
    >
      <div class="flex items-center justify-between">
        <span class="text-xs font-semibold">
          {{ payload.carrierName || '物流信息' }} · {{ payload.trackingNo }}
        </span>
        <n-tag size="tiny" :type="payload.isException ? 'error' : 'success'">
          {{ payload.statusLabel || payload.status }}
        </n-tag>
      </div>
      <div v-if="payload.exceptionReason" class="text-xs text-red-600 font-medium">
        异常说明：{{ payload.exceptionReason }}
      </div>
      <div class="space-y-1 max-h-36 overflow-y-auto">
        <div
          v-for="(trk, idx) in (payload.tracks || []).slice(0, 4)"
          :key="idx"
          class="text-[11px] text-gray-600 border-l-2 border-blue-400 pl-2"
        >
          <div class="text-gray-400">{{ trk.time }} · {{ trk.location }}</div>
          <div>{{ trk.description }}</div>
        </div>
      </div>
    </div>

    <!-- CARD_ACTION_CONFIRM -->
    <div
      v-else-if="message.msgType === 'CARD_ACTION_CONFIRM'"
      class="bg-white text-gray-800 rounded-lg border p-3 w-[330px] shadow-sm space-y-2"
      :class="payload.riskLevel === 'HIGH' ? 'border-amber-400 bg-amber-50/40' : 'border-blue-200'"
    >
      <div class="flex items-center justify-between">
        <span class="text-xs font-semibold">{{ payload.title || '操作确认卡' }}</span>
        <n-tag size="tiny" :type="payload.riskLevel === 'HIGH' ? 'warning' : 'info'">
          {{ payload.status || 'PENDING' }}
        </n-tag>
      </div>
      <div class="text-xs text-gray-700">{{ payload.summary }}</div>
      <div v-if="payload.riskReasons?.length" class="text-[11px] text-amber-700 space-y-0.5">
        <div v-for="(r, i) in payload.riskReasons" :key="i">• {{ r }}</div>
      </div>
    </div>

    <!-- CARD_CSAT -->
    <div
      v-else-if="message.msgType === 'CARD_CSAT'"
      class="bg-emerald-50 text-emerald-900 rounded-lg border border-emerald-200 px-3 py-2 text-xs max-w-[320px]"
    >
      <div class="font-semibold">{{ payload.title || '满意度评价卡片已下发' }}</div>
      <div class="text-[11px] text-emerald-700 mt-0.5">
        {{
          payload.submitted
            ? `买家评分：${payload.score} 星 ${payload.comment || ''}`
            : '等待买家 1~5 星评分'
        }}
      </div>
    </div>

    <!-- SYSTEM_EVENT -->
    <div
      v-else-if="message.msgType === 'SYSTEM_EVENT'"
      class="inline-block bg-gray-100 text-gray-600 rounded-full px-3 py-1 text-xs"
    >
      <span>{{ message.content || payload.title }}</span>
    </div>

    <!-- TEXT (default) -->
    <div v-else class="text-sm whitespace-pre-wrap break-words leading-relaxed">
      {{ message.content }}
      <div v-if="attachedImages.length" class="flex flex-wrap gap-1.5 mt-2">
        <n-image
          v-for="(img, idx) in attachedImages"
          :key="idx"
          :src="resolveCsMediaUrl(img)"
          width="110"
          class="rounded border border-gray-200"
        />
      </div>
    </div>
  </div>
</template>

<script lang="ts" setup>
  import { computed } from 'vue'
  import { CsMessageDto, resolveCsMediaUrl } from '@/api/agentWorkbench'

  const props = defineProps<{
    message: CsMessageDto
  }>()

  const payload = computed<Record<string, any>>(() => props.message.payload || {})

  const imageSrc = computed(() => {
    const raw =
      payload.value.imageUrl ||
      payload.value.url ||
      (Array.isArray(payload.value.images) ? payload.value.images[0] : '') ||
      props.message.content
    return resolveCsMediaUrl(raw)
  })

  const audioSrc = computed(() => {
    const raw = payload.value.audioUrl || payload.value.url || ''
    return resolveCsMediaUrl(raw)
  })

  const attachedImages = computed<string[]>(() => {
    const imgs: string[] = []
    if (Array.isArray(payload.value.images)) {
      imgs.push(...payload.value.images.filter(Boolean))
    } else if (payload.value.imageUrl) {
      imgs.push(payload.value.imageUrl)
    }
    return imgs
  })
</script>
