<template>
  <div class="agent-workbench-page flex gap-3 h-[calc(100vh-112px)] min-h-[600px] p-2">
    <!-- ==================== 左栏：坐席状态 + 接待中会话 + 排队池抢单 ==================== -->
    <div
      class="w-[290px] flex-shrink-0 flex flex-col bg-white rounded-lg border border-gray-200 overflow-hidden"
    >
      <!-- 坐席状态控制卡 -->
      <div class="p-3 border-b border-gray-100 bg-slate-50/70 space-y-2.5">
        <div class="flex items-center justify-between">
          <div class="flex items-center gap-2 min-w-0">
            <n-avatar round size="small" class="bg-blue-600 text-white font-semibold">
              {{ (profile?.displayName || '坐').slice(0, 1) }}
            </n-avatar>
            <div class="min-w-0">
              <div class="text-sm font-semibold truncate">
                {{ profile?.displayName || '人工坐席' }}
              </div>
              <div class="flex items-center gap-1.5 text-[11px] text-gray-500">
                <span
                  class="inline-block w-2 h-2 rounded-full"
                  :class="wsConnected ? 'bg-emerald-500' : 'bg-red-400'"
                ></span>
                <span>{{ wsConnected ? '实时通道已连接' : '重连中...' }}</span>
              </div>
            </div>
          </div>
          <n-tag size="small" :type="workStatusTagType(profile?.workStatus)">
            {{ workStatusLabel(profile?.workStatus) }}
          </n-tag>
        </div>

        <n-select
          size="small"
          :value="profile?.workStatus || 'OFFLINE'"
          :options="workStatusOptions"
          :loading="statusLoading"
          @update:value="handleWorkStatusChange"
        />

        <div class="flex items-center justify-between text-xs text-gray-500">
          <span>并发负载：{{ profile?.currentLoad ?? 0 }} / {{ profile?.maxConcurrent ?? 5 }}</span>
          <div class="flex gap-1">
            <n-tag
              v-for="sg in (profile?.skillGroups || []).slice(0, 3)"
              :key="sg"
              size="tiny"
              :bordered="false"
            >
              {{ sg }}
            </n-tag>
          </div>
        </div>
      </div>

      <!-- 会话列表 Tab：接待中 / 排队池 -->
      <n-tabs
        v-model:value="leftTab"
        type="segment"
        size="small"
        class="px-2 pt-2"
        @update:value="refreshLeftLists"
      >
        <n-tab name="active"> 接待中 ({{ activeSessions.length }}) </n-tab>
        <n-tab name="queue"> 排队池 ({{ queuedSessions.length }}) </n-tab>
      </n-tabs>

      <!-- 列表主体 -->
      <div class="flex-1 overflow-y-auto p-2 space-y-1.5">
        <template v-if="leftTab === 'active'">
          <div v-if="activeSessions.length === 0" class="py-12 text-center text-xs text-gray-400">
            暂无接待中会话，可切换到「在线」自动接入或前往排队池抢单
          </div>
          <div
            v-for="item in activeSessions"
            :key="item.uuid"
            class="p-2.5 rounded-lg border cursor-pointer transition-all"
            :class="
              selectedSessionUuid === item.uuid
                ? 'border-blue-500 bg-blue-50/70 shadow-xs'
                : 'border-gray-100 hover:border-gray-300 bg-white'
            "
            @click="selectSession(item.uuid)"
          >
            <div class="flex items-center justify-between gap-1">
              <div class="flex items-center gap-1.5 min-w-0">
                <span class="text-sm font-medium truncate">{{
                  item.customerNickname || '匿名访客'
                }}</span>
                <n-tag
                  v-if="item.vipLevel && item.vipLevel !== 'NORMAL'"
                  size="tiny"
                  type="warning"
                >
                  {{ item.vipLevel }}
                </n-tag>
              </div>
              <n-badge v-if="unreadCounts[item.uuid]" :value="unreadCounts[item.uuid]" />
            </div>
            <div class="text-xs text-gray-500 truncate mt-1">
              {{ item.lastMessagePreview || item.title || '新接入会话' }}
            </div>
            <div class="flex items-center justify-between text-[11px] text-gray-400 mt-1.5">
              <span>{{ item.skillGroup }}</span>
              <span>{{ formatShortTime(item.lastMessageTime) }}</span>
            </div>
          </div>
        </template>

        <template v-else>
          <div class="flex justify-between items-center px-1 pb-1">
            <span class="text-[11px] text-gray-400">按 VIP 优先级与等待时长排序</span>
            <n-button text size="tiny" type="primary" @click="refreshLeftLists">刷新</n-button>
          </div>
          <div v-if="queuedSessions.length === 0" class="py-12 text-center text-xs text-gray-400">
            当前排队池为空
          </div>
          <div
            v-for="item in queuedSessions"
            :key="item.uuid"
            class="p-2.5 rounded-lg border border-amber-200/80 bg-amber-50/30 space-y-1.5"
          >
            <div class="flex items-center justify-between">
              <div class="flex items-center gap-1.5 min-w-0">
                <n-tag size="tiny" type="error">#{{ item.queuePosition || 1 }}</n-tag>
                <span class="text-sm font-medium truncate">{{
                  item.customerNickname || '匿名访客'
                }}</span>
                <n-tag
                  v-if="item.vipLevel === 'VIP' || item.vipLevel === 'GOLD'"
                  size="tiny"
                  type="warning"
                >
                  {{ item.vipLevel }}
                </n-tag>
              </div>
              <n-tag size="tiny" type="info">{{ item.skillGroup }}</n-tag>
            </div>
            <div class="text-xs text-gray-600 line-clamp-2">
              原因：{{ item.handoffReason || '请求人工客服' }}
            </div>
            <div class="flex items-center justify-between pt-1">
              <span class="text-[11px] text-gray-400">已等待 {{ item.waitingSeconds }}s</span>
              <div class="flex gap-1.5">
                <n-button size="tiny" secondary @click="selectSession(item.uuid)">预览</n-button>
                <n-button
                  size="tiny"
                  type="primary"
                  :loading="claimingUuid === item.uuid"
                  @click="handleClaimSession(item.uuid)"
                >
                  抢单接入
                </n-button>
              </div>
            </div>
          </div>
        </template>
      </div>
    </div>

    <!-- ==================== 中栏：WebSocket 实时图文与卡片消息流 + 快捷短语 + 会话操作 ==================== -->
    <div
      class="flex-1 min-w-0 flex flex-col bg-white rounded-lg border border-gray-200 overflow-hidden"
    >
      <template v-if="selectedSessionUuid && currentSession">
        <!-- 顶部会话工具栏 -->
        <div
          class="px-4 py-2.5 border-b border-gray-100 flex items-center justify-between bg-slate-50/50 gap-2"
        >
          <div class="flex items-center gap-2 min-w-0">
            <span class="font-semibold text-sm truncate">
              {{ sessionDetail?.customer?.nickname || currentSession.customerNickname || '买家' }}
            </span>
            <n-tag size="small" :type="sessionStatusTagType(currentSession.status)">
              {{ sessionStatusLabel(currentSession.status) }}
            </n-tag>
            <n-tag
              v-if="sessionDetail?.customer?.externalBuyerId"
              size="small"
              :bordered="false"
              type="info"
            >
              {{ sessionDetail.customer.externalBuyerId }}
            </n-tag>
            <span v-if="customerTyping" class="text-xs text-blue-600 animate-pulse"
              >对方正在输入...</span
            >
          </div>

          <div class="flex items-center gap-1.5 flex-shrink-0">
            <n-button
              v-if="currentSession.status === 'QUEUING'"
              size="small"
              type="primary"
              :loading="claimingUuid === selectedSessionUuid"
              @click="handleClaimSession(selectedSessionUuid)"
            >
              立即抢单
            </n-button>
            <n-button
              v-if="currentSession.status === 'AGENT_SERVING'"
              size="small"
              secondary
              @click="openTransferModal"
            >
              转接
            </n-button>
            <n-button
              v-if="currentSession.status === 'AGENT_SERVING'"
              size="small"
              secondary
              type="info"
              @click="handleReleaseToAi"
            >
              释放回 AI
            </n-button>
            <n-button size="small" secondary type="warning" @click="openTicketModal">
              一键建工单
            </n-button>
            <n-button
              v-if="currentSession.status !== 'CLOSED'"
              size="small"
              type="error"
              secondary
              @click="handleCloseSession"
            >
              结束会话
            </n-button>
          </div>
        </div>

        <!-- 消息流区域 -->
        <div ref="msgScrollRef" class="flex-1 overflow-y-auto p-4 space-y-3 bg-slate-50/30">
          <div v-if="loadingMessages" class="py-10 text-center text-xs text-gray-400">
            加载消息中...
          </div>
          <template v-for="msg in messages" :key="msg.uuid">
            <!-- 系统事件居中 -->
            <div v-if="msg.senderType === 'SYSTEM'" class="flex justify-center">
              <CsMessageCard :message="msg" />
            </div>

            <!-- 买家消息（左侧） -->
            <div
              v-else-if="msg.senderType === 'CUSTOMER'"
              class="flex items-start gap-2 max-w-[82%]"
            >
              <n-avatar round size="small" class="bg-amber-500 text-white flex-shrink-0"
                >买</n-avatar
              >
              <div class="space-y-1">
                <div class="text-[11px] text-gray-400">
                  买家 · {{ formatShortTime(msg.createTime) }}
                </div>
                <div class="rounded-lg bg-white border border-gray-200 px-3 py-2 shadow-2xs">
                  <CsMessageCard :message="msg" />
                </div>
              </div>
            </div>

            <!-- AI / 坐席消息（右侧） -->
            <div v-else class="flex items-start justify-end gap-2">
              <div class="space-y-1 max-w-[82%] flex flex-col items-end">
                <div class="text-[11px] text-gray-400 flex items-center gap-1.5">
                  <n-tag
                    size="tiny"
                    :type="msg.senderType === 'AGENT' ? 'success' : 'info'"
                    :bordered="false"
                  >
                    {{ msg.senderType === 'AGENT' ? '人工坐席' : 'AI 客服' }}
                  </n-tag>
                  <span>{{ formatShortTime(msg.createTime) }}</span>
                  <n-button
                    v-if="msg.senderType === 'AGENT' && msg.msgType === 'TEXT'"
                    size="tiny"
                    text
                    type="primary"
                    @click="promoteAgentReplyToFaq(msg)"
                  >
                    沉淀 FAQ
                  </n-button>
                </div>
                <div
                  class="rounded-lg px-3 py-2 shadow-2xs"
                  :class="
                    msg.msgType === 'TEXT'
                      ? msg.senderType === 'AGENT'
                        ? 'bg-blue-600 text-white'
                        : 'bg-indigo-50 text-gray-800 border border-indigo-100'
                      : 'bg-transparent p-0'
                  "
                >
                  <CsMessageCard :message="msg" />
                </div>
              </div>
              <n-avatar
                round
                size="small"
                class="flex-shrink-0 text-white"
                :class="msg.senderType === 'AGENT' ? 'bg-blue-600' : 'bg-indigo-500'"
              >
                {{ msg.senderType === 'AGENT' ? '坐' : 'AI' }}
              </n-avatar>
            </div>
          </template>
        </div>

        <!-- 底部输入与快捷短语栏 -->
        <div class="border-t border-gray-200 bg-white p-3 space-y-2">
          <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 flex-wrap">
              <n-popover trigger="click" placement="top-start" :width="380">
                <template #trigger>
                  <n-button size="tiny" secondary type="primary">快捷短语 (/)</n-button>
                </template>
                <div class="space-y-2">
                  <div class="flex items-center justify-between gap-2">
                    <n-input
                      v-model:value="quickReplyKeyword"
                      size="tiny"
                      placeholder="按快捷键 /fh 或关键词搜索..."
                      clearable
                    />
                    <n-button size="tiny" type="primary" @click="openQuickReplyManager"
                      >管理</n-button
                    >
                  </div>
                  <div class="max-h-60 overflow-y-auto space-y-1.5">
                    <div
                      v-for="qr in filteredQuickReplies"
                      :key="qr.uuid"
                      class="p-2 rounded border border-gray-100 hover:bg-blue-50 cursor-pointer"
                      @click="applyQuickReply(qr)"
                    >
                      <div class="flex items-center justify-between text-xs">
                        <span class="font-medium">{{ qr.title }}</span>
                        <div class="flex items-center gap-1">
                          <n-tag v-if="qr.shortcut" size="tiny" type="info">{{
                            qr.shortcut
                          }}</n-tag>
                          <n-tag size="tiny" :bordered="false">{{
                            qr.scope === 'GLOBAL' ? '全局' : '个人'
                          }}</n-tag>
                        </div>
                      </div>
                      <div class="text-[11px] text-gray-500 line-clamp-2 mt-0.5">
                        {{ qr.content }}
                      </div>
                    </div>
                  </div>
                </div>
              </n-popover>

              <label class="inline-flex">
                <input
                  type="file"
                  accept="image/*"
                  class="hidden"
                  :disabled="!canSendAgentMsg || uploadingImage"
                  @change="handleAgentImageSelect"
                />
                <n-button
                  tag="span"
                  size="tiny"
                  secondary
                  :loading="uploadingImage"
                  :disabled="!canSendAgentMsg"
                >
                  发送图片
                </n-button>
              </label>

              <n-button size="tiny" quaternary @click="openQuickReplyManager">维护短语库</n-button>
            </div>
            <span class="text-[11px] text-gray-400"
              >消息将同步写入 AI 短期记忆，退回 AI 后上下文无缝衔接</span
            >
          </div>

          <!-- "/" 快捷键自动提示 -->
          <div
            v-if="slashMatches.length > 0"
            class="bg-blue-50/70 border border-blue-200 rounded p-1.5 flex flex-wrap gap-1.5"
          >
            <n-tag
              v-for="qr in slashMatches"
              :key="qr.uuid"
              size="small"
              type="info"
              class="cursor-pointer"
              @click="applyQuickReply(qr)"
            >
              {{ qr.shortcut }} {{ qr.title }}
            </n-tag>
          </div>

          <div class="flex gap-2 items-end">
            <n-input
              v-model:value="draftText"
              type="textarea"
              :autosize="{ minRows: 2, maxRows: 4 }"
              :disabled="!canSendAgentMsg"
              :placeholder="
                canSendAgentMsg
                  ? '输入回复内容，支持输入 / 触发快捷短语，Enter 发送 / Shift+Enter 换行...'
                  : '请先从排队池抢单接入后再发送人工回复'
              "
              @keydown="handleEditorKeydown"
              @input="notifyAgentTyping"
            />
            <n-button
              type="primary"
              class="h-14 px-5"
              :disabled="!canSendAgentMsg || !draftText.trim()"
              :loading="sendingMsg"
              @click="handleSendText"
            >
              发送
            </n-button>
          </div>
        </div>
      </template>

      <div v-else class="flex-1 flex flex-col items-center justify-center text-gray-400 space-y-2">
        <div class="text-base font-medium text-gray-500">人工坐席工作台已就绪</div>
        <div class="text-xs">请在左栏切换状态为「在线」自动接入，或选择接待中会话 / 排队池抢单</div>
      </div>
    </div>

    <!-- ==================== 右栏：AI Copilot 摘要与候选回复 + 买家画像/记忆 + 买家订单 ==================== -->
    <div
      class="w-[340px] flex-shrink-0 flex flex-col bg-white rounded-lg border border-gray-200 overflow-hidden"
    >
      <n-tabs
        v-model:value="rightTab"
        type="line"
        justify-content="space-evenly"
        size="small"
        class="px-2"
      >
        <n-tab name="copilot">AI Copilot</n-tab>
        <n-tab name="profile">画像与记忆</n-tab>
        <n-tab name="orders">订单与售后</n-tab>
      </n-tabs>

      <div class="flex-1 overflow-y-auto p-3 space-y-3">
        <div v-if="!selectedSessionUuid" class="py-12 text-center text-xs text-gray-400">
          选择会话后将自动加载 AI 摘要、实时候选回复、买家画像与订单
        </div>

        <!-- Tab 1: AI Copilot -->
        <template v-else-if="rightTab === 'copilot'">
          <div class="rounded-lg border border-indigo-200 bg-indigo-50/40 p-3 space-y-2">
            <div class="flex items-center justify-between">
              <span class="text-xs font-semibold text-indigo-800">AI 会话接管摘要</span>
              <n-button
                text
                size="tiny"
                type="primary"
                :loading="copilotLoading"
                @click="refreshCopilotSummary"
              >
                刷新摘要
              </n-button>
            </div>
            <div class="text-xs text-gray-700 whitespace-pre-wrap leading-relaxed">
              {{ copilotSummary || sessionDetail?.aiSummary || '正在由轻量模型生成接管摘要...' }}
            </div>
          </div>

          <div class="space-y-2">
            <div class="flex items-center justify-between">
              <span class="text-xs font-semibold text-gray-700">实时候选回复推荐 (1~3 条)</span>
              <n-button
                text
                size="tiny"
                type="primary"
                :loading="copilotLoading"
                @click="refreshCopilotSuggestions"
              >
                重新推荐
              </n-button>
            </div>

            <div
              v-if="copilotSuggestions.length === 0"
              class="text-xs text-gray-400 py-4 text-center"
            >
              买家发送新消息时将自动异步推送推荐回复与知识引用
            </div>

            <div
              v-for="(sug, idx) in copilotSuggestions"
              :key="idx"
              class="rounded-lg border border-gray-200 p-2.5 space-y-2 hover:border-blue-300 transition-colors"
            >
              <div class="flex items-center justify-between">
                <n-tag size="tiny" type="info">{{ sug.tag || '推荐回复' }}</n-tag>
                <span class="text-[11px] text-gray-400">
                  置信度 {{ Math.round((sug.confidence || 0.85) * 100) }}%
                </span>
              </div>
              <div class="text-xs text-gray-800 leading-relaxed">{{ sug.reply }}</div>
              <div v-if="sug.refSources?.length" class="bg-gray-50 rounded p-1.5 space-y-1">
                <div class="text-[10px] font-medium text-gray-500">引用知识出处：</div>
                <div
                  v-for="(srcRef, rIdx) in sug.refSources.slice(0, 2)"
                  :key="rIdx"
                  class="text-[11px] text-gray-600 line-clamp-2"
                >
                  • {{ srcRef.snippet || srcRef.matchedQuestion || srcRef.segmentUuid }}
                </div>
              </div>
              <div class="flex justify-end gap-1.5">
                <n-button size="tiny" secondary @click="adoptSuggestion(sug.reply, false)">
                  填入编辑
                </n-button>
                <n-button
                  size="tiny"
                  type="primary"
                  :disabled="!canSendAgentMsg"
                  @click="adoptSuggestion(sug.reply, true)"
                >
                  一键采纳发送
                </n-button>
              </div>
            </div>
          </div>
        </template>

        <!-- Tab 2: 买家画像与长期记忆 -->
        <template v-else-if="rightTab === 'profile'">
          <div
            v-if="sessionDetail?.customer"
            class="rounded-lg border border-gray-200 p-3 space-y-1.5 text-xs"
          >
            <div class="flex items-center justify-between">
              <span class="font-semibold text-sm">{{ sessionDetail.customer.nickname }}</span>
              <n-tag size="tiny" type="warning">{{ sessionDetail.customer.vipLevel }}</n-tag>
            </div>
            <div class="text-gray-500">
              买家 ID：{{ sessionDetail.customer.externalBuyerId || '匿名访客' }}
            </div>
            <div class="text-gray-500">手机号：{{ sessionDetail.customer.phoneMasked || '-' }}</div>
            <div class="text-gray-500">接入渠道：{{ sessionDetail.customer.channel }}</div>
            <div v-if="sessionDetail.customer.tags?.length" class="flex flex-wrap gap-1 pt-1">
              <n-tag
                v-for="tg in sessionDetail.customer.tags"
                :key="tg"
                size="tiny"
                :bordered="false"
              >
                {{ tg }}
              </n-tag>
            </div>
          </div>

          <div class="rounded-lg border border-gray-200 p-3 space-y-1.5">
            <div class="text-xs font-semibold text-gray-700">长期语义画像</div>
            <div v-if="!sessionDetail?.buyerSemanticFacts?.length" class="text-xs text-gray-400">
              暂无沉淀的买家画像事实
            </div>
            <div
              v-for="(fact, idx) in sessionDetail?.buyerSemanticFacts || []"
              :key="idx"
              class="text-xs text-gray-700 bg-slate-50 rounded px-2 py-1"
            >
              • {{ fact }}
            </div>
          </div>

          <div class="rounded-lg border border-gray-200 p-3 space-y-1.5">
            <div class="text-xs font-semibold text-gray-700">历史情景事件</div>
            <div v-if="!sessionDetail?.buyerEpisodicEvents?.length" class="text-xs text-gray-400">
              暂无历史情景记忆
            </div>
            <div
              v-for="(ev, idx) in sessionDetail?.buyerEpisodicEvents || []"
              :key="idx"
              class="text-xs text-gray-600 border-l-2 border-indigo-400 pl-2"
            >
              {{ ev }}
            </div>
          </div>

          <div
            v-if="sessionDetail?.transferLogs?.length"
            class="rounded-lg border border-gray-200 p-3 space-y-1.5"
          >
            <div class="text-xs font-semibold text-gray-700">会话转接轨迹</div>
            <div
              v-for="lg in sessionDetail.transferLogs"
              :key="lg.uuid"
              class="text-[11px] text-gray-600 border-b border-gray-100 pb-1 last:border-b-0"
            >
              <div>{{ lg.fromType }} → {{ lg.toType }} ({{ lg.toSkillGroup }})</div>
              <div class="text-gray-400">
                {{ lg.reason }} · {{ formatShortTime(lg.createTime) }}
              </div>
            </div>
          </div>
        </template>

        <!-- Tab 3: 买家订单与售后 -->
        <template v-else>
          <div class="space-y-2">
            <div class="text-xs font-semibold text-gray-700">
              近期订单 ({{ sessionDetail?.orders?.length || 0 }})
            </div>
            <div v-if="!sessionDetail?.orders?.length" class="text-xs text-gray-400 py-3">
              当前访客未绑定电商买家或暂无订单
            </div>
            <div
              v-for="ord in sessionDetail?.orders || []"
              :key="ord.orderNo"
              class="rounded-lg border border-gray-200 p-2.5 text-xs space-y-1"
            >
              <div class="flex items-center justify-between">
                <span class="font-mono font-medium">{{ ord.orderNo }}</span>
                <n-tag size="tiny" type="info">{{ ord.status }}</n-tag>
              </div>
              <div
                v-for="it in ord.items || []"
                :key="it.skuUuid || it.productTitle"
                class="text-[11px] text-gray-600 truncate"
              >
                {{ it.productTitle }} × {{ it.quantity }}
              </div>
              <div class="flex justify-between text-[11px] text-gray-500 pt-1">
                <span>{{ ord.receiverName }}</span>
                <span class="font-semibold text-red-600">¥{{ ord.payAmount }}</span>
              </div>
            </div>
          </div>

          <div v-if="sessionDetail?.afterSales?.length" class="space-y-2 pt-2">
            <div class="text-xs font-semibold text-gray-700">
              售后单记录 ({{ sessionDetail.afterSales.length }})
            </div>
            <div
              v-for="asItem in sessionDetail.afterSales"
              :key="asItem.afterSaleNo"
              class="rounded-lg border border-amber-200 bg-amber-50/40 p-2.5 text-xs space-y-1"
            >
              <div class="flex justify-between">
                <span class="font-mono">{{ asItem.afterSaleNo }}</span>
                <n-tag size="tiny" type="warning">{{ asItem.status }}</n-tag>
              </div>
              <div class="text-[11px] text-gray-600">
                订单：{{ asItem.orderNo }} · {{ asItem.type }}
              </div>
              <div class="text-[11px] text-gray-500">原因：{{ asItem.reason }}</div>
            </div>
          </div>
        </template>
      </div>
    </div>

    <!-- ==================== 弹窗：转接坐席 / 技能组 ==================== -->
    <n-modal v-model:show="showTransferModal" preset="dialog" title="转接会话">
      <n-form label-placement="top" class="mt-2">
        <n-form-item label="转接至指定在线坐席（可选）">
          <n-select
            v-model:value="transferForm.targetAgentUuid"
            clearable
            placeholder="留空则按下方技能组进入队列分配"
            :options="onlineAgentOptions"
          />
        </n-form-item>
        <n-form-item label="目标技能组">
          <n-select v-model:value="transferForm.targetSkillGroup" :options="skillGroupOptions" />
        </n-form-item>
        <n-form-item label="转接说明">
          <n-input
            v-model:value="transferForm.reason"
            placeholder="例如：高额破损理赔需 VIP 专席核实"
          />
        </n-form-item>
      </n-form>
      <template #action>
        <n-button @click="showTransferModal = false">取消</n-button>
        <n-button type="primary" :loading="transferSubmitting" @click="submitTransfer"
          >确认转接</n-button
        >
      </template>
    </n-modal>

    <!-- ==================== 弹窗：一键建工单 ==================== -->
    <n-modal v-model:show="showTicketModal" preset="dialog" title="一键创建售后/跟进工单">
      <n-form label-placement="top" class="mt-2">
        <n-form-item label="工单标题">
          <n-input v-model:value="ticketForm.title" placeholder="例如：物流滞留超48小时催件核实" />
        </n-form-item>
        <div class="grid grid-cols-2 gap-3">
          <n-form-item label="工单分类">
            <n-select v-model:value="ticketForm.category" :options="ticketCategoryOptions" />
          </n-form-item>
          <n-form-item label="优先级">
            <n-select v-model:value="ticketForm.priority" :options="ticketPriorityOptions" />
          </n-form-item>
        </div>
        <n-form-item label="关联订单号（可选）">
          <n-input v-model:value="ticketForm.orderNo" placeholder="如 ORD202612020011" />
        </n-form-item>
        <n-form-item label="详细说明">
          <n-input v-model:value="ticketForm.description" type="textarea" :rows="3" />
        </n-form-item>
      </n-form>
      <template #action>
        <n-button @click="showTicketModal = false">取消</n-button>
        <n-button type="primary" :loading="ticketSubmitting" @click="submitTicketDraft"
          >创建并推送买家</n-button
        >
      </template>
    </n-modal>

    <!-- ==================== 弹窗：快捷短语库 CRUD 管理 ==================== -->
    <n-modal
      v-model:show="showQuickReplyModal"
      preset="card"
      title="快捷短语库管理"
      style="width: 680px"
    >
      <div class="space-y-3">
        <div class="grid grid-cols-3 gap-2">
          <n-input v-model:value="qrForm.title" size="small" placeholder="短语标题（必填）" />
          <n-input v-model:value="qrForm.shortcut" size="small" placeholder="快捷键，如 /fh" />
          <n-input v-model:value="qrForm.category" size="small" placeholder="分类，如 物流/售后" />
        </div>
        <n-input
          v-model:value="qrForm.content"
          type="textarea"
          :rows="2"
          size="small"
          placeholder="快捷回复正文内容（必填）"
        />
        <div class="flex items-center justify-between">
          <n-radio-group v-model:value="qrForm.scope" size="small">
            <n-radio value="PERSONAL">个人短语</n-radio>
            <n-radio v-if="canManageGlobalQuickReply" value="GLOBAL">全局短语</n-radio>
          </n-radio-group>
          <div class="flex gap-2">
            <n-button v-if="qrForm.uuid" size="small" @click="resetQrForm">取消编辑</n-button>
            <n-button size="small" type="primary" :loading="qrSaving" @click="saveQuickReply">
              {{ qrForm.uuid ? '保存修改' : '新增短语' }}
            </n-button>
          </div>
        </div>

        <div class="max-h-72 overflow-y-auto divide-y divide-gray-100 border rounded">
          <div
            v-for="qr in quickReplies"
            :key="qr.uuid"
            class="p-2.5 flex items-start justify-between gap-2"
          >
            <div class="min-w-0 flex-1">
              <div class="flex items-center gap-1.5 text-xs">
                <span class="font-semibold">{{ qr.title }}</span>
                <n-tag v-if="qr.shortcut" size="tiny" type="info">{{ qr.shortcut }}</n-tag>
                <n-tag size="tiny" :bordered="false">{{
                  qr.scope === 'GLOBAL' ? '全局' : '个人'
                }}</n-tag>
                <span class="text-gray-400">使用 {{ qr.useCount }} 次</span>
              </div>
              <div class="text-xs text-gray-600 mt-0.5">{{ qr.content }}</div>
            </div>
            <div class="flex gap-1 flex-shrink-0">
              <n-button size="tiny" secondary @click="editQuickReply(qr)">编辑</n-button>
              <n-button size="tiny" type="error" secondary @click="removeQuickReply(qr.uuid)"
                >删除</n-button
              >
            </div>
          </div>
        </div>
      </div>
    </n-modal>
  </div>
</template>

<script lang="ts" setup>
  import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
  import { useMessage } from 'naive-ui'
  import agentApi, {
    buildAgentWsUrl,
    CsAgentProfileDto,
    CsAgentSessionDetailDto,
    CsAgentSessionItemDto,
    CsCopilotSuggestionItem,
    CsMessageDto,
    CsQuickReplyDto,
  } from '@/api/agentWorkbench'
  import { promoteQuestionToFaq } from '@/api/csAnalytics'
  import { useUserStore } from '@/store/modules/user'
  import { RoleEnum } from '@/enums/roleEnum'
  import CsMessageCard from './components/CsMessageCard.vue'

  const message = useMessage()
  const userStore = useUserStore()

  const profile = ref<CsAgentProfileDto | null>(null)
  const statusLoading = ref(false)
  const wsConnected = ref(false)
  const leftTab = ref<'active' | 'queue'>('active')
  const rightTab = ref<'copilot' | 'profile' | 'orders'>('copilot')

  const activeSessions = ref<CsAgentSessionItemDto[]>([])
  const queuedSessions = ref<CsAgentSessionItemDto[]>([])
  const unreadCounts = reactive<Record<string, number>>({})
  const selectedSessionUuid = ref('')
  const sessionDetail = ref<CsAgentSessionDetailDto | null>(null)
  const messages = ref<CsMessageDto[]>([])
  const loadingMessages = ref(false)
  const msgScrollRef = ref<HTMLElement | null>(null)

  const claimingUuid = ref('')
  const draftText = ref('')
  const sendingMsg = ref(false)
  const uploadingImage = ref(false)
  const customerTyping = ref(false)
  let customerTypingTimer: ReturnType<typeof setTimeout> | null = null
  let lastAgentTypingSent = 0

  // Copilot state
  const copilotLoading = ref(false)
  const copilotSummary = ref('')
  const copilotSuggestions = ref<CsCopilotSuggestionItem[]>([])

  // Quick Replies
  const quickReplies = ref<CsQuickReplyDto[]>([])
  const quickReplyKeyword = ref('')
  const showQuickReplyModal = ref(false)
  const qrSaving = ref(false)
  const qrForm = reactive({
    uuid: '',
    category: '售后',
    shortcut: '',
    title: '',
    content: '',
    scope: 'PERSONAL' as 'GLOBAL' | 'PERSONAL',
  })

  // Transfer modal
  const showTransferModal = ref(false)
  const transferSubmitting = ref(false)
  const onlineAgents = ref<CsAgentProfileDto[]>([])
  const transferForm = reactive({
    targetAgentUuid: null as string | null,
    targetSkillGroup: 'AFTER_SALE',
    reason: '',
  })

  // Ticket modal
  const showTicketModal = ref(false)
  const ticketSubmitting = ref(false)
  const ticketForm = reactive({
    category: 'REFUND',
    priority: 'P2',
    title: '',
    orderNo: '',
    description: '',
  })

  // WebSocket lifecycle
  let ws: WebSocket | null = null
  let heartbeatTimer: ReturnType<typeof setInterval> | null = null
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null
  let unmounted = false

  const workStatusOptions = [
    { label: '在线（自动接单）', value: 'ONLINE' },
    { label: '忙碌（暂停派单）', value: 'BUSY' },
    { label: '小休（暂离）', value: 'BREAK' },
    { label: '离线', value: 'OFFLINE' },
  ]

  const skillGroupOptions = [
    { label: '综合组 (GENERAL)', value: 'GENERAL' },
    { label: '售前导购 (PRE_SALE)', value: 'PRE_SALE' },
    { label: '售后维权 (AFTER_SALE)', value: 'AFTER_SALE' },
    { label: 'VIP 专席 (VIP)', value: 'VIP' },
  ]

  const ticketCategoryOptions = [
    { label: '退款争议 (REFUND)', value: 'REFUND' },
    { label: '退换货 (EXCHANGE)', value: 'EXCHANGE' },
    { label: '物流异常 (LOGISTICS)', value: 'LOGISTICS' },
    { label: '投诉升级 (COMPLAINT)', value: 'COMPLAINT' },
    { label: '发票/其他 (OTHER)', value: 'OTHER' },
  ]

  const ticketPriorityOptions = [
    { label: 'P1 紧急', value: 'P1' },
    { label: 'P2 高', value: 'P2' },
    { label: 'P3 普通', value: 'P3' },
    { label: 'P4 低', value: 'P4' },
  ]

  const canManageGlobalQuickReply = computed(() =>
    [RoleEnum.ADMIN, RoleEnum.OPERATOR].includes(userStore.getRole as RoleEnum)
  )

  const currentSession = computed<CsAgentSessionItemDto | null>(() => {
    const foundActive = activeSessions.value.find((s) => s.uuid === selectedSessionUuid.value)
    if (foundActive) return foundActive
    const foundQueued = queuedSessions.value.find((s) => s.uuid === selectedSessionUuid.value)
    if (foundQueued) return foundQueued
    if (sessionDetail.value?.session?.uuid === selectedSessionUuid.value) {
      return {
        uuid: sessionDetail.value.session.uuid,
        title: sessionDetail.value.session.title,
        status: sessionDetail.value.session.status,
        skillGroup: sessionDetail.value.session.skillGroup,
        assignedAgentUuid: sessionDetail.value.session.assignedAgentUuid,
        assignedAgentName: '',
        customerUuid: sessionDetail.value.session.customerUuid,
        customerNickname: sessionDetail.value.customer?.nickname || '买家',
        externalBuyerId: sessionDetail.value.customer?.externalBuyerId || '',
        vipLevel: sessionDetail.value.customer?.vipLevel || 'NORMAL',
        channel: sessionDetail.value.customer?.channel || 'WEB',
        intentCategory: sessionDetail.value.session.intentCategory || '',
        handoffReason: sessionDetail.value.session.handoffReason || '',
        aiSummary: sessionDetail.value.aiSummary || '',
        contextProductUuid: sessionDetail.value.session.contextProductUuid || '',
        contextOrderNo: sessionDetail.value.session.contextOrderNo || '',
        lastMessagePreview: '',
        waitingSeconds: 0,
        queuePosition: 0,
      }
    }
    return null
  })

  const canSendAgentMsg = computed(() => currentSession.value?.status === 'AGENT_SERVING')

  const onlineAgentOptions = computed(() =>
    onlineAgents.value.map((a) => ({
      label: `${a.displayName} (${a.workStatus}, 负载 ${a.currentLoad}/${a.maxConcurrent})`,
      value: a.userUuid,
    }))
  )

  const filteredQuickReplies = computed(() => {
    const kw = quickReplyKeyword.value.trim().toLowerCase()
    if (!kw) return quickReplies.value
    return quickReplies.value.filter(
      (q) =>
        (q.shortcut || '').toLowerCase().includes(kw) ||
        (q.title || '').toLowerCase().includes(kw) ||
        (q.content || '').toLowerCase().includes(kw)
    )
  })

  const slashMatches = computed(() => {
    const val = draftText.value.trim()
    if (!val.startsWith('/') || val.includes(' ')) return []
    const lower = val.toLowerCase()
    return quickReplies.value
      .filter((q) => q.shortcut && q.shortcut.toLowerCase().startsWith(lower))
      .slice(0, 6)
  })

  function workStatusLabel(status?: string) {
    switch (status) {
      case 'ONLINE':
        return '在线'
      case 'BUSY':
        return '忙碌'
      case 'BREAK':
        return '小休'
      default:
        return '离线'
    }
  }

  function workStatusTagType(status?: string): 'success' | 'warning' | 'info' | 'default' {
    switch (status) {
      case 'ONLINE':
        return 'success'
      case 'BUSY':
        return 'warning'
      case 'BREAK':
        return 'info'
      default:
        return 'default'
    }
  }

  function sessionStatusLabel(status?: string) {
    switch (status) {
      case 'AGENT_SERVING':
        return '人工接待中'
      case 'QUEUING':
        return '排队中'
      case 'AI_SERVING':
        return 'AI 接待中'
      case 'CLOSED':
        return '已结束'
      default:
        return status || '-'
    }
  }

  function sessionStatusTagType(status?: string): 'success' | 'warning' | 'info' | 'default' {
    switch (status) {
      case 'AGENT_SERVING':
        return 'success'
      case 'QUEUING':
        return 'warning'
      case 'AI_SERVING':
        return 'info'
      default:
        return 'default'
    }
  }

  function formatShortTime(val?: string) {
    if (!val) return ''
    return val.length >= 16 ? val.slice(11, 16) : val
  }

  function scrollToBottom() {
    nextTick(() => {
      if (msgScrollRef.value) {
        msgScrollRef.value.scrollTop = msgScrollRef.value.scrollHeight
      }
    })
  }

  async function loadProfile() {
    const res = await agentApi.getProfile()
    if (res?.success) {
      profile.value = res.data
    }
  }

  async function refreshLeftLists() {
    const isAdmin = userStore.getRole === RoleEnum.ADMIN
    const [activeRes, queueRes] = await Promise.all([
      agentApi.listActiveSessions(isAdmin),
      agentApi.listQueuedSessions(),
    ])
    if (activeRes?.success) {
      activeSessions.value = activeRes.data || []
    }
    if (queueRes?.success) {
      queuedSessions.value = queueRes.data || []
    }
    if (!selectedSessionUuid.value && activeSessions.value.length > 0) {
      selectSession(activeSessions.value[0].uuid)
    }
  }

  async function loadQuickReplies() {
    const res = await agentApi.listQuickReplies()
    if (res?.success) {
      quickReplies.value = res.data || []
    }
  }

  async function selectSession(sessionUuid: string) {
    selectedSessionUuid.value = sessionUuid
    unreadCounts[sessionUuid] = 0
    loadingMessages.value = true
    copilotSummary.value = ''
    copilotSuggestions.value = []
    try {
      const [detailRes, msgRes] = await Promise.all([
        agentApi.getSessionDetail(sessionUuid),
        agentApi.listSessionMessages(sessionUuid, 1, 100),
      ])
      if (detailRes?.success) {
        sessionDetail.value = detailRes.data
        copilotSummary.value = detailRes.data?.aiSummary || ''
      }
      if (msgRes?.success) {
        messages.value = msgRes.data?.records || []
        scrollToBottom()
      }
      if (!copilotSummary.value && currentSession.value?.status === 'AGENT_SERVING') {
        refreshCopilotSummary()
      }
    } finally {
      loadingMessages.value = false
    }
  }

  async function handleWorkStatusChange(nextStatus: string) {
    statusLoading.value = true
    try {
      const res = await agentApi.updateStatus({ workStatus: nextStatus })
      if (res?.success) {
        profile.value = res.data
        message.success(`坐席状态已切换为：${workStatusLabel(nextStatus)}`)
        await refreshLeftLists()
      } else {
        message.error(res?.message || '状态更新失败')
      }
    } finally {
      statusLoading.value = false
    }
  }

  async function handleClaimSession(sessionUuid: string) {
    claimingUuid.value = sessionUuid
    try {
      const res = await agentApi.claimSession(sessionUuid)
      if (res?.success) {
        message.success('抢单成功，已接入该会话')
        leftTab.value = 'active'
        await Promise.all([loadProfile(), refreshLeftLists()])
        await selectSession(sessionUuid)
      } else {
        message.error(res?.message || '抢单失败')
      }
    } finally {
      claimingUuid.value = ''
    }
  }

  async function handleSendText() {
    const text = draftText.value.trim()
    if (!text || !selectedSessionUuid.value || !canSendAgentMsg.value) return
    sendingMsg.value = true
    try {
      const res = await agentApi.sendAgentMessage(selectedSessionUuid.value, {
        msgType: 'TEXT',
        content: text,
      })
      if (res?.success && res.data) {
        draftText.value = ''
        appendMessageUnique(res.data)
      } else {
        message.error(res?.message || '发送失败')
      }
    } finally {
      sendingMsg.value = false
    }
  }

  async function handleAgentImageSelect(e: Event) {
    const input = e.target as HTMLInputElement
    const file = input.files?.[0]
    input.value = ''
    if (!file || !selectedSessionUuid.value) return
    uploadingImage.value = true
    try {
      const up = await agentApi.uploadChatImage(file)
      if (up?.success && up.data?.url) {
        const sendRes = await agentApi.sendAgentMessage(selectedSessionUuid.value, {
          msgType: 'IMAGE',
          content: '[图片]',
          payload: { imageUrl: up.data.url, fileUuid: up.data.uuid },
        })
        if (sendRes?.success && sendRes.data) {
          appendMessageUnique(sendRes.data)
        }
      } else {
        message.error(up?.message || '图片上传失败')
      }
    } finally {
      uploadingImage.value = false
    }
  }

  function handleEditorKeydown(e: KeyboardEvent) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      handleSendText()
    }
  }

  function notifyAgentTyping() {
    if (
      !ws ||
      ws.readyState !== WebSocket.OPEN ||
      !selectedSessionUuid.value ||
      !canSendAgentMsg.value
    ) {
      return
    }
    const now = Date.now()
    if (now - lastAgentTypingSent < 1800) return
    lastAgentTypingSent = now
    ws.send(
      JSON.stringify({
        event: 'TYPING',
        sessionUuid: selectedSessionUuid.value,
        data: { isTyping: true },
      })
    )
  }

  async function openTransferModal() {
    const res = await agentApi.listOnlineAgents()
    if (res?.success) {
      onlineAgents.value = res.data || []
    }
    transferForm.targetAgentUuid = null
    transferForm.targetSkillGroup = currentSession.value?.skillGroup || 'AFTER_SALE'
    transferForm.reason = ''
    showTransferModal.value = true
  }

  async function submitTransfer() {
    if (!selectedSessionUuid.value) return
    transferSubmitting.value = true
    try {
      const res = await agentApi.transferSession(selectedSessionUuid.value, {
        targetAgentUuid: transferForm.targetAgentUuid || undefined,
        targetSkillGroup: transferForm.targetSkillGroup,
        reason: transferForm.reason,
      })
      if (res?.success) {
        message.success('会话转接成功')
        showTransferModal.value = false
        selectedSessionUuid.value = ''
        sessionDetail.value = null
        messages.value = []
        await Promise.all([loadProfile(), refreshLeftLists()])
      } else {
        message.error(res?.message || '转接失败')
      }
    } finally {
      transferSubmitting.value = false
    }
  }

  async function handleReleaseToAi() {
    if (!selectedSessionUuid.value) return
    const res = await agentApi.releaseToAi(
      selectedSessionUuid.value,
      '人工处理完成，释放回 AI 继续托管'
    )
    if (res?.success) {
      message.success('已释放回 AI 托管，人工消息已同步至短期记忆')
      selectedSessionUuid.value = ''
      sessionDetail.value = null
      messages.value = []
      await Promise.all([loadProfile(), refreshLeftLists()])
    } else {
      message.error(res?.message || '释放失败')
    }
  }

  async function handleCloseSession() {
    if (!selectedSessionUuid.value) return
    const res = await agentApi.closeSession(selectedSessionUuid.value)
    if (res?.success) {
      message.success('会话已结束，已向买家推送 1~5 星满意度评价卡')
      await Promise.all([loadProfile(), refreshLeftLists()])
      await selectSession(selectedSessionUuid.value)
    } else {
      message.error(res?.message || '关闭失败')
    }
  }

  function openTicketModal() {
    ticketForm.title = currentSession.value?.handoffReason
      ? `跟进处理：${currentSession.value.handoffReason}`
      : '电商售后跟进工单'
    ticketForm.orderNo = sessionDetail.value?.session?.contextOrderNo || ''
    ticketForm.description = copilotSummary.value || ''
    showTicketModal.value = true
  }

  async function submitTicketDraft() {
    if (!selectedSessionUuid.value || !ticketForm.title.trim()) {
      message.warning('请填写工单标题')
      return
    }
    ticketSubmitting.value = true
    try {
      const res = await agentApi.createTicketDraft(selectedSessionUuid.value, { ...ticketForm })
      if (res?.success && res.data) {
        appendMessageUnique(res.data)
        message.success('已正式创建工单（自动带入会话附件）并通知买家')
        showTicketModal.value = false
      } else {
        message.error(res?.message || '建单失败')
      }
    } finally {
      ticketSubmitting.value = false
    }
  }

  async function promoteAgentReplyToFaq(agentMsg: CsMessageDto) {
    const idx = messages.value.findIndex((m) => m.uuid === agentMsg.uuid)
    let question = ''
    for (let i = idx - 1; i >= 0; i--) {
      const prev = messages.value[i]
      if (prev?.senderType === 'CUSTOMER' && prev?.msgType === 'TEXT' && prev?.content) {
        question = prev.content
        break
      }
    }
    if (!question) {
      message.warning('未找到对应的买家文本提问，请前往「会话质检与知识飞轮」手动沉淀')
      return
    }
    try {
      const res: any = await promoteQuestionToFaq({
        question,
        answer: agentMsg.content,
        sourceSessionUuid: selectedSessionUuid.value || undefined,
        sourceMessageUuid: agentMsg.uuid,
      })
      if (res?.data) {
        message.success(res.data.message || '已一键沉淀至 FAQ 知识库并触发向量索引')
      }
    } catch {
      message.error('沉淀 FAQ 失败')
    }
  }

  async function refreshCopilotSummary() {
    if (!selectedSessionUuid.value) return
    copilotLoading.value = true
    try {
      const res = await agentApi.generateCopilotSummary(selectedSessionUuid.value)
      if (res?.success && res.data) {
        copilotSummary.value = res.data.summary || ''
        if (Array.isArray(res.data.suggestions) && res.data.suggestions.length > 0) {
          copilotSuggestions.value = res.data.suggestions
        }
      }
    } finally {
      copilotLoading.value = false
    }
  }

  async function refreshCopilotSuggestions() {
    if (!selectedSessionUuid.value) return
    copilotLoading.value = true
    try {
      const res = await agentApi.generateCopilotSuggestions(selectedSessionUuid.value)
      if (res?.success && res.data) {
        copilotSuggestions.value = res.data.suggestions || []
      }
    } finally {
      copilotLoading.value = false
    }
  }

  async function adoptSuggestion(reply: string, sendImmediately: boolean) {
    draftText.value = reply
    if (sendImmediately && canSendAgentMsg.value) {
      await handleSendText()
    }
  }

  async function applyQuickReply(qr: CsQuickReplyDto) {
    draftText.value = qr.content
    try {
      await agentApi.useQuickReply(qr.uuid)
      qr.useCount = (qr.useCount || 0) + 1
    } catch {
      // ignore
    }
  }

  function openQuickReplyManager() {
    resetQrForm()
    showQuickReplyModal.value = true
  }

  function resetQrForm() {
    qrForm.uuid = ''
    qrForm.category = '售后'
    qrForm.shortcut = ''
    qrForm.title = ''
    qrForm.content = ''
    qrForm.scope = 'PERSONAL'
  }

  function editQuickReply(qr: CsQuickReplyDto) {
    qrForm.uuid = qr.uuid
    qrForm.category = qr.category
    qrForm.shortcut = qr.shortcut
    qrForm.title = qr.title
    qrForm.content = qr.content
    qrForm.scope = qr.scope
  }

  async function saveQuickReply() {
    if (!qrForm.title.trim() || !qrForm.content.trim()) {
      message.warning('标题与内容不能为空')
      return
    }
    qrSaving.value = true
    try {
      const res = await agentApi.saveQuickReply({
        uuid: qrForm.uuid || undefined,
        category: qrForm.category,
        shortcut: qrForm.shortcut,
        title: qrForm.title,
        content: qrForm.content,
        scope: qrForm.scope,
      })
      if (res?.success) {
        message.success('快捷短语已保存')
        resetQrForm()
        await loadQuickReplies()
      } else {
        message.error(res?.message || '保存失败')
      }
    } finally {
      qrSaving.value = false
    }
  }

  async function removeQuickReply(uuid: string) {
    const res = await agentApi.deleteQuickReply(uuid)
    if (res?.success) {
      message.success('已删除快捷短语')
      await loadQuickReplies()
    } else {
      message.error(res?.message || '删除失败')
    }
  }

  function appendMessageUnique(msg: CsMessageDto) {
    if (!msg?.uuid) return
    if (!messages.value.some((m) => m.uuid === msg.uuid)) {
      messages.value.push(msg)
      scrollToBottom()
    }
  }

  function connectAgentWebSocket() {
    const token = userStore.getToken
    if (!token || unmounted) return
    const url = buildAgentWsUrl(token)
    try {
      ws = new WebSocket(url)
    } catch {
      scheduleReconnect()
      return
    }
    ws.onopen = () => {
      wsConnected.value = true
      if (heartbeatTimer) clearInterval(heartbeatTimer)
      heartbeatTimer = setInterval(() => {
        if (ws && ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ event: 'PING', timestamp: Date.now() }))
        }
      }, 25000)
    }
    ws.onmessage = (evt) => {
      try {
        const frame = JSON.parse(evt.data)
        handleWsFrame(frame)
      } catch {
        // ignore
      }
    }
    ws.onclose = () => {
      wsConnected.value = false
      if (heartbeatTimer) {
        clearInterval(heartbeatTimer)
        heartbeatTimer = null
      }
      if (!unmounted) scheduleReconnect()
    }
    ws.onerror = () => {
      wsConnected.value = false
    }
  }

  function scheduleReconnect() {
    if (reconnectTimer || unmounted) return
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null
      connectAgentWebSocket()
    }, 3000)
  }

  function handleWsFrame(frame: any) {
    const event = frame?.event
    const sessUuid = frame?.sessionUuid
    const data = frame?.data || {}

    switch (event) {
      case 'MSG_NEW': {
        const msg: CsMessageDto | undefined = data.message
        if (msg) {
          if (sessUuid === selectedSessionUuid.value) {
            appendMessageUnique(msg)
          } else if (sessUuid && msg.senderType === 'CUSTOMER') {
            unreadCounts[sessUuid] = (unreadCounts[sessUuid] || 0) + 1
          }
          refreshLeftLists()
        }
        break
      }
      case 'COPILOT_SUGGESTION': {
        if (sessUuid === selectedSessionUuid.value) {
          if (data.summary) copilotSummary.value = data.summary
          if (Array.isArray(data.suggestions) && data.suggestions.length > 0) {
            copilotSuggestions.value = data.suggestions
          }
        }
        break
      }
      case 'TICKET_SLA_ALERT': {
        message.warning(data.message || '收到一条工单 SLA 预警，请前往工单管理中心及时处理')
        break
      }
      case 'SESSION_ASSIGNED':
      case 'SESSION_RELEASED':
      case 'SESSION_CLOSED':
      case 'QUEUE_UPDATED': {
        loadProfile()
        refreshLeftLists()
        if (sessUuid && sessUuid === selectedSessionUuid.value) {
          selectSession(sessUuid)
        }
        break
      }
      case 'AGENT_STATUS_UPDATED': {
        if (data?.uuid) {
          profile.value = data
        }
        break
      }
      case 'TYPING': {
        if (sessUuid === selectedSessionUuid.value && data.senderType === 'CUSTOMER') {
          customerTyping.value = Boolean(data.isTyping)
          if (customerTypingTimer) clearTimeout(customerTypingTimer)
          customerTypingTimer = setTimeout(() => {
            customerTyping.value = false
          }, 3000)
        }
        break
      }
      default:
        break
    }
  }

  onMounted(async () => {
    await Promise.all([loadProfile(), refreshLeftLists(), loadQuickReplies()])
    connectAgentWebSocket()
  })

  onBeforeUnmount(() => {
    unmounted = true
    if (heartbeatTimer) clearInterval(heartbeatTimer)
    if (reconnectTimer) clearTimeout(reconnectTimer)
    if (customerTypingTimer) clearTimeout(customerTypingTimer)
    if (ws) {
      ws.close()
      ws = null
    }
  })
</script>
