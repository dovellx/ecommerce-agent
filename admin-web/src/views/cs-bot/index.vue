<template>
  <div class="cs-bot-center flex gap-4">
    <!-- Left Bot List Panel -->
    <n-card :bordered="false" class="w-72 shrink-0" content-style="padding: 14px;">
      <div class="flex items-center justify-between mb-3">
        <span class="font-semibold text-base">客服机器人列表</span>
        <n-button size="small" type="primary" @click="startCreateBot">
          + {{ t('common.create') }}
        </n-button>
      </div>
      <n-spin :show="botsLoading">
        <div class="space-y-2">
          <div
            v-for="bot in bots"
            :key="bot.uuid"
            class="p-3 rounded-lg border cursor-pointer transition-all"
            :class="
              selectedBotUuid === bot.uuid && !isCreating
                ? 'border-blue-500 bg-blue-50/50 shadow-sm'
                : 'border-gray-200 hover:border-blue-300 bg-white'
            "
            @click="selectBot(bot)"
          >
            <div class="flex items-center gap-2.5">
              <n-avatar
                round
                :size="36"
                :src="bot.avatar || undefined"
                style="background-color: #2080f0; color: #fff; flex-shrink: 0"
              >
                {{ (bot.name || 'AI').slice(0, 2) }}
              </n-avatar>
              <div class="min-w-0 flex-1">
                <div class="font-medium text-sm truncate">{{ bot.name }}</div>
                <div class="flex items-center gap-1 mt-1">
                  <n-tag v-if="bot.isDefault" size="tiny" type="primary">
                    {{ t('csBot.defaultBadge') }}
                  </n-tag>
                  <n-tag size="tiny" :type="bot.isEnable ? 'success' : 'default'">
                    {{ bot.isEnable ? t('csBot.enabledBadge') : t('csBot.disabledBadge') }}
                  </n-tag>
                  <span class="text-xs text-gray-400 ml-auto">
                    口径 {{ bot.instructionCount || 0 }}
                  </span>
                </div>
              </div>
            </div>
          </div>
          <n-empty v-if="!botsLoading && bots.length === 0" description="暂无客服机器人" />
        </div>
      </n-spin>
    </n-card>

    <!-- Right Configuration Workspace -->
    <n-card :bordered="false" class="flex-1 min-w-0">
      <div
        class="flex flex-wrap items-center justify-between gap-3 mb-4 pb-3 border-b border-gray-200"
      >
        <div class="flex items-center gap-2">
          <span class="text-lg font-semibold">
            {{ isCreating ? t('csBot.createBot') : form.name || t('csBot.pageTitle') }}
          </span>
          <n-tag v-if="!isCreating && form.isDefault" size="small" type="primary">
            {{ t('csBot.defaultBadge') }}
          </n-tag>
          <n-tag v-if="!isCreating" size="small" :type="form.isEnable ? 'success' : 'warning'">
            {{ form.isEnable ? t('csBot.enabledBadge') : t('csBot.disabledBadge') }}
          </n-tag>
        </div>
        <n-space>
          <n-button
            v-if="!isCreating && !form.isDefault"
            size="small"
            secondary
            type="info"
            @click="handleSetDefault"
          >
            {{ t('csBot.setAsDefault') }}
          </n-button>
          <n-button
            v-if="!isCreating && !form.isDefault"
            size="small"
            secondary
            type="error"
            @click="confirmDeleteBot"
          >
            {{ t('common.delete') }}
          </n-button>
          <n-button type="primary" :loading="saving" @click="handleSaveBot">
            {{ t('csBot.saveConfig') }}
          </n-button>
        </n-space>
      </div>

      <n-tabs v-model:value="activeTab" type="line" animated>
        <!-- Tab 1: Basic Persona & Greeting -->
        <n-tab-pane name="basic" :tab="t('csBot.tabBasic')">
          <n-form
            ref="formRef"
            :model="form"
            :rules="formRules"
            label-placement="left"
            :label-width="150"
            class="max-w-3xl pt-2"
          >
            <n-form-item :label="t('csBot.botName')" path="name">
              <n-input v-model:value="form.name" maxlength="120" show-count />
            </n-form-item>

            <n-form-item :label="t('csBot.botAvatar')" path="avatar">
              <div class="flex items-center gap-3 w-full">
                <n-avatar
                  round
                  :size="44"
                  :src="form.avatar || undefined"
                  style="background-color: #2080f0; color: #fff; flex-shrink: 0"
                >
                  {{ (form.name || 'AI').slice(0, 2) }}
                </n-avatar>
                <n-input
                  v-model:value="form.avatar"
                  placeholder="头像图片 URL 或点击右侧上传"
                  class="flex-1"
                />
                <n-upload
                  :show-file-list="false"
                  accept="image/*"
                  :custom-request="handleAvatarUpload"
                >
                  <n-button size="small" secondary :loading="avatarUploading">
                    {{ t('csBot.uploadAvatar') }}
                  </n-button>
                </n-upload>
              </div>
            </n-form-item>

            <n-form-item :label="t('common.isEnable')">
              <n-switch v-model:value="form.isEnable" />
            </n-form-item>

            <n-form-item :label="t('csBot.welcomeMessage')" path="welcomeMessage">
              <n-input
                v-model:value="form.welcomeMessage"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 6 }"
                placeholder="访客进入客服会话后展示的首条欢迎语..."
              />
            </n-form-item>

            <n-form-item :label="t('csBot.quickQuestions')">
              <div class="w-full space-y-2">
                <div
                  v-for="(_q, idx) in form.quickQuestions"
                  :key="idx"
                  class="flex items-center gap-2"
                >
                  <n-input
                    v-model:value="form.quickQuestions[idx]"
                    :placeholder="`快捷问题 ${idx + 1}，例如：查询我的近期订单与物流进度`"
                  />
                  <n-button
                    size="small"
                    type="error"
                    quaternary
                    @click="form.quickQuestions.splice(idx, 1)"
                  >
                    {{ t('common.delete') }}
                  </n-button>
                </div>
                <n-button size="small" dashed type="primary" @click="form.quickQuestions.push('')">
                  + {{ t('csBot.addQuickQuestion') }}
                </n-button>
              </div>
            </n-form-item>

            <n-form-item :label="t('csBot.systemPrompt')" path="systemPrompt">
              <n-input
                v-model:value="form.systemPrompt"
                type="textarea"
                :autosize="{ minRows: 5, maxRows: 12 }"
                placeholder="定义客服机器人的核心角色、回复语气、依据约束与安全红线..."
              />
            </n-form-item>
          </n-form>
        </n-tab-pane>

        <!-- Tab 2: Models & Capabilities Binding -->
        <n-tab-pane name="binding" :tab="t('csBot.tabBinding')">
          <n-form label-placement="left" :label-width="155" class="max-w-4xl pt-2">
            <n-form-item :label="t('csBot.chatModel')">
              <n-select
                v-model:value="form.chatModelId"
                :options="chatModelOptions"
                filterable
                placeholder="选择主力对话模型"
              />
            </n-form-item>

            <n-form-item :label="t('csBot.fastModel')">
              <n-select
                v-model:value="form.fastModelId"
                :options="fastModelOptions"
                filterable
                placeholder="选择轻量路由/摘要模型"
              />
            </n-form-item>

            <n-form-item :label="t('csBot.boundKnowledgeBases')">
              <div class="w-full space-y-2">
                <n-select
                  v-model:value="form.kbUuids"
                  :options="kbOptions"
                  multiple
                  filterable
                  clearable
                  placeholder="选择一个或多个知识库（按业务分类标签自动路由）"
                />
                <div class="flex justify-between text-xs text-gray-500">
                  <span>售前导购优先检索 PRODUCT/PROMOTION，政策问答优先检索 POLICY/FAQ</span>
                  <n-button
                    text
                    size="tiny"
                    type="primary"
                    @click="router.push({ name: 'KnowledgeBaseList' })"
                  >
                    去知识库管理 →
                  </n-button>
                </div>
              </div>
            </n-form-item>

            <n-form-item :label="t('csBot.boundWorkflow')">
              <div class="flex items-center gap-2 w-full">
                <n-select
                  v-model:value="form.afterSaleWorkflowUuid"
                  :options="workflowOptions"
                  filterable
                  clearable
                  class="flex-1"
                  :placeholder="t('csBot.noWorkflowBound')"
                />
                <n-button
                  v-if="form.afterSaleWorkflowUuid"
                  size="small"
                  secondary
                  type="primary"
                  @click="
                    router.push({
                      name: 'WorkflowDesigner',
                      params: { uuid: form.afterSaleWorkflowUuid },
                    })
                  "
                >
                  {{ t('csBot.openWorkflowDesigner') }}
                </n-button>
              </div>
            </n-form-item>

            <n-form-item :label="t('csBot.boundTools')">
              <div class="w-full">
                <div class="flex items-center justify-between mb-2">
                  <span class="text-xs text-gray-500">
                    已选 {{ form.toolCodes.length }} / {{ systemTools.length }} 个系统级电商工具
                  </span>
                  <n-space :size="8">
                    <n-button size="tiny" quaternary type="primary" @click="selectAllTools">
                      全选
                    </n-button>
                    <n-button size="tiny" quaternary @click="selectReadOnlyTools"
                      >仅只读工具</n-button
                    >
                  </n-space>
                </div>
                <n-checkbox-group v-model:value="form.toolCodes">
                  <div class="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                    <div
                      v-for="tool in systemTools"
                      :key="tool.toolCode"
                      class="border border-gray-200 rounded p-2.5 bg-gray-50/50"
                    >
                      <n-checkbox :value="tool.toolCode">
                        <span class="font-medium text-sm">{{ tool.name }}</span>
                        <code class="text-xs text-gray-500 ml-1">({{ tool.toolCode }})</code>
                      </n-checkbox>
                      <div class="text-xs text-gray-500 mt-1 pl-6">{{ tool.description }}</div>
                      <div class="flex gap-1.5 mt-1.5 pl-6">
                        <n-tag
                          size="tiny"
                          :type="tool.readOnly ? 'success' : 'warning'"
                          :bordered="false"
                        >
                          {{ tool.readOnly ? '只读' : '二次确认写操作' }}
                        </n-tag>
                        <n-tag
                          v-if="tool.requiresBuyerBinding"
                          size="tiny"
                          type="info"
                          :bordered="false"
                        >
                          服务端注入 buyerId
                        </n-tag>
                      </div>
                    </div>
                  </div>
                </n-checkbox-group>
              </div>
            </n-form-item>
          </n-form>
        </n-tab-pane>

        <!-- Tab 3: Handoff Policy & Safety Guardrails -->
        <n-tab-pane name="policy" :tab="t('csBot.tabPolicy')">
          <div class="max-w-3xl pt-2 space-y-6">
            <div>
              <div class="text-sm font-semibold mb-3 text-gray-800">
                {{ t('csBot.handoffPolicyTitle') }}
              </div>
              <n-form label-placement="left" :label-width="210">
                <n-form-item :label="t('csBot.lowScoreThreshold')">
                  <n-input-number
                    v-model:value="form.handoffPolicy.lowScoreThreshold"
                    :min="0.05"
                    :max="1"
                    :step="0.05"
                    :precision="2"
                  />
                  <span class="text-xs text-gray-400 ml-3">
                    RAG 最高召回分低于此值时后置引导转人工（默认 0.55）
                  </span>
                </n-form-item>

                <n-form-item :label="t('csBot.faqFastThreshold')">
                  <n-input-number
                    v-model:value="form.handoffPolicy.faqFastThreshold"
                    :min="0.5"
                    :max="1"
                    :step="0.02"
                    :precision="2"
                  />
                  <span class="text-xs text-gray-400 ml-3">
                    L2 精准 FAQ 快筛直出标准答案的最低相似度（默认 0.88）
                  </span>
                </n-form-item>

                <n-form-item :label="t('csBot.maxConsecutiveDislikes')">
                  <n-input-number
                    v-model:value="form.handoffPolicy.maxConsecutiveDislikes"
                    :min="1"
                    :max="10"
                  />
                  <span class="text-xs text-gray-400 ml-3">
                    同一会话买家连续点踩达到该次数后引导转人工
                  </span>
                </n-form-item>

                <n-form-item :label="t('csBot.enableSentimentHandoff')">
                  <n-switch v-model:value="form.handoffPolicy.enableSentimentHandoff" />
                  <span class="text-xs text-gray-400 ml-3">
                    识别强烈愤怒、投诉升级情绪时立即切换 QUEUING 排队转人工
                  </span>
                </n-form-item>

                <n-form-item :label="t('csBot.highValueRefundThreshold')">
                  <n-input-number
                    v-model:value="form.handoffPolicy.highValueRefundThreshold"
                    :min="1"
                    :step="50"
                  />
                  <span class="text-xs text-gray-400 ml-3">
                    退款金额超过该门槛时自动标记高风险，强制走人工复核/建工单
                  </span>
                </n-form-item>

                <n-form-item :label="t('csBot.explicitKeywords')">
                  <n-dynamic-tags v-model:value="form.handoffPolicy.explicitKeywords" />
                </n-form-item>
              </n-form>
            </div>

            <n-divider />

            <div>
              <div class="text-sm font-semibold mb-3 text-gray-800">
                {{ t('csBot.guardrailTitle') }}
              </div>
              <n-form label-placement="left" :label-width="210">
                <n-form-item :label="t('csBot.enableSensitiveFilter')">
                  <n-switch v-model:value="form.guardrailConfig.enableSensitiveFilter" />
                </n-form-item>

                <n-form-item :label="t('csBot.strictPolicyGrounding')">
                  <n-switch v-model:value="form.guardrailConfig.strictPolicyGrounding" />
                </n-form-item>

                <n-form-item :label="t('csBot.sensitiveWords')">
                  <n-dynamic-tags v-model:value="form.guardrailConfig.sensitiveWords" />
                </n-form-item>

                <n-form-item :label="t('csBot.forbiddenPromises')">
                  <n-dynamic-tags v-model:value="form.guardrailConfig.forbiddenPromises" />
                </n-form-item>
              </n-form>
            </div>
          </div>
        </n-tab-pane>

        <!-- Tab 4: Global Bot Script Instructions (Instruction Memory) -->
        <n-tab-pane name="instructions" :tab="t('csBot.tabInstructions')">
          <div v-if="isCreating" class="py-10 text-center text-gray-400">
            请先保存新建的客服机器人，再配置其专属全局口径指令。
          </div>
          <div v-else class="space-y-4 pt-1">
            <n-alert type="info" :show-icon="true">
              {{ t('csBot.instructionsTip') }}
            </n-alert>

            <div class="flex gap-2">
              <n-input
                v-model:value="newInstructionText"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 4 }"
                :placeholder="t('csBot.instructionPlaceholder')"
              />
              <n-button
                type="primary"
                :loading="instructionSubmitting"
                @click="handleAddInstruction"
              >
                {{ t('csBot.addInstruction') }}
              </n-button>
            </div>

            <n-spin :show="instructionsLoading">
              <n-empty
                v-if="instructions.length === 0"
                :description="t('csBot.noInstructions')"
                class="my-8"
              />
              <div v-else class="space-y-2.5">
                <div
                  v-for="(item, idx) in instructions"
                  :key="item.uuid"
                  class="border border-gray-200 rounded-lg p-3 bg-white flex items-start justify-between gap-3"
                >
                  <div class="flex-1 min-w-0">
                    <div class="flex items-center gap-2 mb-1">
                      <n-tag size="tiny" type="info">#{{ idx + 1 }}</n-tag>
                      <span class="text-xs text-gray-400">
                        更新于 {{ item.updateTime || item.createTime }}
                      </span>
                    </div>
                    <div class="text-sm whitespace-pre-wrap text-gray-800">
                      {{ item.content }}
                    </div>
                  </div>
                  <n-space :size="6" class="shrink-0">
                    <n-button size="tiny" type="primary" text @click="openEditInstruction(item)">
                      {{ t('common.edit') }}
                    </n-button>
                    <n-button size="tiny" type="error" text @click="confirmDeleteInstruction(item)">
                      {{ t('common.delete') }}
                    </n-button>
                  </n-space>
                </div>
              </div>
            </n-spin>
          </div>
        </n-tab-pane>
      </n-tabs>
    </n-card>

    <!-- Edit Instruction Modal -->
    <n-modal
      v-model:show="showEditInstrModal"
      preset="dialog"
      :title="t('csBot.editInstruction')"
      style="width: 580px"
    >
      <div class="py-3">
        <n-input
          v-model:value="editInstrForm.content"
          type="textarea"
          :autosize="{ minRows: 3, maxRows: 8 }"
          :placeholder="t('csBot.instructionPlaceholder')"
        />
      </div>
      <template #action>
        <n-space>
          <n-button @click="showEditInstrModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="instructionSubmitting" @click="confirmEditInstruction">
            {{ t('common.save') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<script lang="ts" setup>
  import { computed, onMounted, reactive, ref } from 'vue'
  import { useRouter } from 'vue-router'
  import type { FormRules, UploadCustomRequestOptions } from 'naive-ui'
  import { useDialog } from 'naive-ui'
  import csBotApi, {
    CsBotAdminDto,
    CsBotInstruction,
    CsSelectableModel,
    CsToolDescriptor,
  } from '@/api/csBot'
  import kbApi from '@/api/knowledgeBase'
  import workflowApi from '@/api/workflow'
  import { t } from '@/locales'
  import { getKbBizCategoryLabel } from '@/utils/csConstants'

  const router = useRouter()
  const dialog = useDialog()

  const activeTab = ref('basic')
  const botsLoading = ref(false)
  const saving = ref(false)
  const avatarUploading = ref(false)
  const bots = ref<CsBotAdminDto[]>([])
  const selectedBotUuid = ref('')
  const isCreating = ref(false)

  const selectableModels = ref<CsSelectableModel[]>([])
  const kbList = ref<any[]>([])
  const workflowList = ref<any[]>([])
  const systemTools = ref<CsToolDescriptor[]>([])

  const formRef: any = ref(null)
  const formRules: FormRules = {
    name: { required: true, trigger: ['blur', 'input'], message: '请输入客服机器人名称' },
  }

  function createEmptyForm() {
    return {
      uuid: '',
      name: '',
      avatar: '',
      welcomeMessage:
        '您好！欢迎光临，我是您的专属智能客服，可以帮您挑选商品、查订单物流、办理售后退换或解答服务政策。',
      quickQuestions: [
        '查询我的近期订单与物流进度',
        '7天无理由退换货政策是什么？',
        '帮我转人工客服',
      ],
      systemPrompt:
        '你是商城官方智能客服，请始终保持专业礼貌，严格以工具返回结果和官方知识库为依据，禁止编造信息。',
      chatModelId: 0,
      fastModelId: 0,
      kbUuids: [] as string[],
      toolCodes: [] as string[],
      afterSaleWorkflowUuid: '',
      handoffPolicy: {
        lowScoreThreshold: 0.55,
        faqFastThreshold: 0.88,
        maxConsecutiveDislikes: 2,
        enableSentimentHandoff: true,
        highValueRefundThreshold: 500,
        explicitKeywords: ['转人工', '人工客服', '找人工', '投诉'],
      },
      guardrailConfig: {
        enableSensitiveFilter: true,
        strictPolicyGrounding: true,
        sensitiveWords: [] as string[],
        forbiddenPromises: ['无条件全额赔付', '私下转账'],
      },
      isDefault: false,
      isEnable: true,
    }
  }

  const form = reactive(createEmptyForm())

  const chatModelOptions = computed(() => [
    { label: t('csBot.followSystemDefault'), value: 0 },
    ...selectableModels.value.map((m) => ({
      label: `${m.title || m.name} (${m.platform})${m.supportsVision ? ' [Vision]' : ''}`,
      value: m.id,
    })),
  ])

  const fastModelOptions = computed(() => [
    { label: t('csBot.followChatModel'), value: 0 },
    ...selectableModels.value.map((m) => ({
      label: `${m.title || m.name} (${m.platform})`,
      value: m.id,
    })),
  ])

  const kbOptions = computed(() =>
    kbList.value.map((kb) => ({
      label: `[${getKbBizCategoryLabel(kb.bizCategory)}] ${kb.title} (${kb.itemCount || 0} 文档)`,
      value: kb.uuid,
    }))
  )

  const workflowOptions = computed(() =>
    workflowList.value.map((wf) => ({
      label: `${wf.title}${wf.uuid === '019b8500080070008000000000000001' ? ' [预置售后SOP]' : ''}${
        wf.isEnable ? '' : ' (已禁用)'
      }`,
      value: wf.uuid,
    }))
  )

  // Instructions state
  const instructions = ref<CsBotInstruction[]>([])
  const instructionsLoading = ref(false)
  const instructionSubmitting = ref(false)
  const newInstructionText = ref('')
  const showEditInstrModal = ref(false)
  const editInstrForm = reactive({ uuid: '', content: '' })

  function applyBotToForm(bot: CsBotAdminDto) {
    Object.assign(form, {
      uuid: bot.uuid,
      name: bot.name || '',
      avatar: bot.avatar || '',
      welcomeMessage: bot.welcomeMessage || '',
      quickQuestions: [...(bot.quickQuestions || [])],
      systemPrompt: bot.systemPrompt || '',
      chatModelId: bot.chatModelId || 0,
      fastModelId: bot.fastModelId || 0,
      kbUuids: [...(bot.kbUuids || [])],
      toolCodes:
        bot.toolCodes && bot.toolCodes.length > 0
          ? [...bot.toolCodes]
          : systemTools.value.map((item) => item.toolCode),
      afterSaleWorkflowUuid: bot.afterSaleWorkflowUuid || '',
      handoffPolicy: {
        lowScoreThreshold: bot.handoffPolicy?.lowScoreThreshold ?? 0.55,
        faqFastThreshold: bot.handoffPolicy?.faqFastThreshold ?? 0.88,
        maxConsecutiveDislikes: bot.handoffPolicy?.maxConsecutiveDislikes ?? 2,
        enableSentimentHandoff: bot.handoffPolicy?.enableSentimentHandoff ?? true,
        highValueRefundThreshold: Number(bot.handoffPolicy?.highValueRefundThreshold ?? 500),
        explicitKeywords: [...(bot.handoffPolicy?.explicitKeywords || [])],
      },
      guardrailConfig: {
        enableSensitiveFilter: bot.guardrailConfig?.enableSensitiveFilter ?? true,
        strictPolicyGrounding: bot.guardrailConfig?.strictPolicyGrounding ?? true,
        sensitiveWords: [...(bot.guardrailConfig?.sensitiveWords || [])],
        forbiddenPromises: [...(bot.guardrailConfig?.forbiddenPromises || [])],
      },
      isDefault: !!bot.isDefault,
      isEnable: bot.isEnable !== false,
    })
  }

  async function selectBot(bot: CsBotAdminDto) {
    isCreating.value = false
    selectedBotUuid.value = bot.uuid
    applyBotToForm(bot)
    await loadInstructions(bot.uuid)
  }

  function startCreateBot() {
    isCreating.value = true
    selectedBotUuid.value = ''
    Object.assign(form, createEmptyForm(), {
      toolCodes: systemTools.value.map((item) => item.toolCode),
    })
    instructions.value = []
    activeTab.value = 'basic'
  }

  async function loadDependencies() {
    const [modelsResp, kbsResp, wfsResp, toolsResp] = await Promise.all([
      csBotApi.listSelectableModels('chat', true),
      kbApi.search({}, { current: 1, size: 100 }),
      workflowApi.search({}, { current: 1, size: 100 }),
      csBotApi.listSystemTools(),
    ])
    if (modelsResp.success && Array.isArray(modelsResp.data)) {
      selectableModels.value = modelsResp.data
    }
    if (kbsResp.success && Array.isArray(kbsResp.data?.records)) {
      kbList.value = kbsResp.data.records
    }
    if (wfsResp.success && Array.isArray(wfsResp.data?.records)) {
      workflowList.value = wfsResp.data.records
    }
    if (toolsResp.success && Array.isArray(toolsResp.data)) {
      systemTools.value = toolsResp.data
    }
  }

  async function loadBots(preferredUuid?: string) {
    botsLoading.value = true
    try {
      const resp = await csBotApi.listBots()
      if (resp.success && Array.isArray(resp.data)) {
        bots.value = resp.data
        const target =
          bots.value.find((b) => b.uuid === (preferredUuid || selectedBotUuid.value)) ||
          bots.value.find((b) => b.isDefault) ||
          bots.value[0]
        if (target) {
          await selectBot(target)
        }
      }
    } finally {
      botsLoading.value = false
    }
  }

  async function handleSaveBot() {
    if (formRef.value) {
      try {
        await formRef.value.validate()
      } catch {
        activeTab.value = 'basic'
        return
      }
    }
    saving.value = true
    try {
      const resp = await csBotApi.saveBot({
        uuid: isCreating.value ? undefined : form.uuid,
        name: form.name,
        avatar: form.avatar,
        welcomeMessage: form.welcomeMessage,
        quickQuestions: form.quickQuestions.map((q) => q.trim()).filter(Boolean),
        systemPrompt: form.systemPrompt,
        chatModelId: form.chatModelId || 0,
        fastModelId: form.fastModelId || 0,
        kbUuids: form.kbUuids,
        toolCodes: form.toolCodes,
        afterSaleWorkflowUuid: form.afterSaleWorkflowUuid || '',
        handoffPolicy: { ...form.handoffPolicy },
        guardrailConfig: { ...form.guardrailConfig },
        isDefault: form.isDefault,
        isEnable: form.isEnable,
      })
      if (resp.success && resp.data) {
        window['$message'].success(t('csBot.saveSuccess'))
        isCreating.value = false
        await loadBots(resp.data.uuid)
      }
    } finally {
      saving.value = false
    }
  }

  async function handleSetDefault() {
    if (!form.uuid) return
    const resp = await csBotApi.setDefaultBot(form.uuid)
    if (resp.success) {
      window['$message'].success('已设为默认客服机器人')
      await loadBots(form.uuid)
    }
  }

  function confirmDeleteBot() {
    if (!form.uuid) return
    dialog.warning({
      title: t('common.tip'),
      content: `确定要删除客服机器人「${form.name}」吗？`,
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await csBotApi.deleteBot(form.uuid)
        if (resp.success) {
          window['$message'].success(t('common.deleteSuccess'))
          selectedBotUuid.value = ''
          await loadBots()
        }
      },
    })
  }

  async function handleAvatarUpload({ file, onFinish, onError }: UploadCustomRequestOptions) {
    if (!file.file) return
    avatarUploading.value = true
    try {
      const resp = await csBotApi.uploadImage(file.file)
      if (resp.success && resp.data?.url) {
        form.avatar = resp.data.url
        window['$message'].success('头像上传成功')
        onFinish()
      } else {
        onError()
      }
    } catch {
      onError()
    } finally {
      avatarUploading.value = false
    }
  }

  function selectAllTools() {
    form.toolCodes = systemTools.value.map((item) => item.toolCode)
  }

  function selectReadOnlyTools() {
    form.toolCodes = systemTools.value.filter((item) => item.readOnly).map((item) => item.toolCode)
  }

  // Instruction Memory CRUD
  async function loadInstructions(botUuid: string) {
    if (!botUuid) return
    instructionsLoading.value = true
    try {
      const resp = await csBotApi.listBotInstructions(botUuid)
      if (resp.success && Array.isArray(resp.data)) {
        instructions.value = resp.data
      }
    } finally {
      instructionsLoading.value = false
    }
  }

  async function handleAddInstruction() {
    if (!selectedBotUuid.value || !newInstructionText.value.trim()) {
      window['$message'].warning('请输入口径指令内容')
      return
    }
    instructionSubmitting.value = true
    try {
      const resp = await csBotApi.addBotInstruction(
        selectedBotUuid.value,
        newInstructionText.value.trim()
      )
      if (resp.success) {
        window['$message'].success('口径指令已添加并立即生效')
        newInstructionText.value = ''
        await loadInstructions(selectedBotUuid.value)
        const target = bots.value.find((b) => b.uuid === selectedBotUuid.value)
        if (target) target.instructionCount = instructions.value.length
      }
    } finally {
      instructionSubmitting.value = false
    }
  }

  function openEditInstruction(item: CsBotInstruction) {
    editInstrForm.uuid = item.uuid
    editInstrForm.content = item.content
    showEditInstrModal.value = true
  }

  async function confirmEditInstruction() {
    if (!selectedBotUuid.value || !editInstrForm.content.trim()) return
    instructionSubmitting.value = true
    try {
      const resp = await csBotApi.updateBotInstruction(
        selectedBotUuid.value,
        editInstrForm.uuid,
        editInstrForm.content.trim()
      )
      if (resp.success) {
        window['$message'].success(t('common.updateSuccess'))
        showEditInstrModal.value = false
        await loadInstructions(selectedBotUuid.value)
      }
    } finally {
      instructionSubmitting.value = false
    }
  }

  function confirmDeleteInstruction(item: CsBotInstruction) {
    dialog.warning({
      title: t('common.tip'),
      content: '删除后该口径指令将不再注入客服系统提示词，确定删除？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await csBotApi.deleteBotInstruction(selectedBotUuid.value, item.uuid)
        if (resp.success) {
          window['$message'].success(t('common.deleteSuccess'))
          await loadInstructions(selectedBotUuid.value)
          const target = bots.value.find((b) => b.uuid === selectedBotUuid.value)
          if (target) target.instructionCount = instructions.value.length
        }
      },
    })
  }

  onMounted(async () => {
    await loadDependencies()
    await loadBots()
  })
</script>

<style scoped>
  .cs-bot-center {
    min-height: calc(100vh - 130px);
    align-items: flex-start;
  }
</style>
