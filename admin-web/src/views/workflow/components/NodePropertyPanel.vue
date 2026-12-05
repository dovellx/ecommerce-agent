<script lang="ts" setup>
  import { computed, onMounted, reactive, ref } from 'vue'
  import {
    NButton,
    NCollapse,
    NCollapseItem,
    NDivider,
    NForm,
    NFormItem,
    NInput,
    NInputNumber,
    NModal,
    NSelect,
    NSpace,
    NSwitch,
    NTag,
  } from 'naive-ui'
  import SvgIcon from '@/components/SvgIcon/index.vue'
  import csBotApi, { CsSelectableModel } from '@/api/csBot'
  import kbApi from '@/api/knowledgeBase'
  import { GOOGLE_COUNTRY_OPTIONS, GOOGLE_LANGUAGE_OPTIONS } from '@/utils/csConstants'
  import type {
    NodeIODefinition,
    OperatorItem,
    UIWorkflow,
    WorkflowInfo,
    WorkflowNode,
  } from '../workflow-types'
  import {
    createNewEdge,
    deleteEdgesBySourceHandle,
    getColorByComponentName,
    getIconByComponentName,
    getNameByInputType,
    shortUuid,
    upsertEdgeBySourceHandle,
  } from '../workflow-util'

  const props = defineProps<{
    workflow: WorkflowInfo
    uiWorkflow: UIWorkflow
    wfNode: WorkflowNode
    operators: OperatorItem[]
    models: CsSelectableModel[]
  }>()

  const emit = defineEmits<{
    (e: 'close'): void
  }>()

  // Panel is keyed by selectedNode.uuid in designer.vue, so binding to local alias mutates the reactive workflow node directly
  const currentNode = props.wfNode
  const nodeCfg = currentNode.nodeConfig
  const inputCfg = currentNode.inputConfig

  const compName = computed(() => currentNode.wfComponent?.name || '')
  const headerColor = computed(() => getColorByComponentName(compName.value))

  // Available selectable nodes for Switcher / Classifier target
  const targetNodeOptions = computed(() =>
    props.workflow.nodes
      .filter((n) => n.uuid !== currentNode.uuid && n.wfComponent?.name !== 'Start')
      .map((n) => ({ label: n.title || n.wfComponent?.name || n.uuid, value: n.uuid }))
  )

  // Available reference variables (Start user_inputs + other nodes' output)
  const variableOptions = computed(() => {
    const opts: { label: string; value: string }[] = []
    for (const node of props.workflow.nodes) {
      if (node.uuid === currentNode.uuid) continue
      if (node.wfComponent?.name === 'Start') {
        for (const inp of node.inputConfig?.user_inputs || []) {
          opts.push({
            label: `${node.title} · ${inp.title || inp.name} (${inp.name})`,
            value: `${node.uuid}::${inp.name}`,
          })
        }
      } else {
        opts.push({
          label: `${node.title} · 输出 (output)`,
          value: `${node.uuid}::output`,
        })
      }
    }
    return opts
  })

  const fileVariableOptions = computed(() => {
    const opts: { label: string; value: string }[] = []
    const startNode = props.workflow.nodes.find((n) => n.wfComponent?.name === 'Start')
    if (startNode) {
      for (const inp of startNode.inputConfig?.user_inputs || []) {
        if (inp.type === 4) {
          opts.push({
            label: `${startNode.title} · ${inp.title || inp.name}`,
            value: `${startNode.uuid}::${inp.name}`,
          })
        }
      }
    }
    return opts
  })

  const operatorOptions = computed(() =>
    props.operators.map((op) => ({ label: `${op.desc} (${op.name})`, value: op.name }))
  )

  const llmOptions = computed(() =>
    props.models.map((m) => ({
      label: `${m.title || m.name} (${m.platform})`,
      value: `${m.platform}::${m.name}`,
    }))
  )

  function getSelectedModelKey(): string | null {
    if (!nodeCfg?.model_name) return null
    if (nodeCfg.model_platform) return `${nodeCfg.model_platform}::${nodeCfg.model_name}`
    const matched = props.models.find((m) => m.name === nodeCfg.model_name)
    return matched ? `${matched.platform}::${matched.name}` : null
  }

  function onSelectModel(val: string | null) {
    if (!val) {
      nodeCfg.model_platform = ''
      nodeCfg.model_name = ''
      return
    }
    const [platform, ...rest] = val.split('::')
    nodeCfg.model_platform = platform
    nodeCfg.model_name = rest.join('::')
  }

  // Knowledge base options for KnowledgeRetrieval node
  const kbOptions = ref<{ label: string; value: string }[]>([])
  async function loadKbOptions(keyword = '') {
    try {
      const resp = await kbApi.search({ title: keyword }, { current: 1, size: 100 })
      kbOptions.value = (resp?.data?.records || []).map((kb: any) => ({
        label: `${kb.title} [${kb.bizCategory || 'FAQ'}]`,
        value: kb.uuid,
      }))
    } catch {
      // ignore
    }
  }

  function onSelectKb(val: string | null) {
    nodeCfg.knowledge_base_uuid = val || ''
    const opt = kbOptions.value.find((o) => o.value === val)
    nodeCfg.knowledge_base_name = opt?.label || ''
  }

  // Start node input CRUD
  const showInputModal = ref(false)
  const tmpInput = reactive<NodeIODefinition>({
    uuid: '',
    type: 1,
    name: '',
    title: '',
    required: false,
    limit: 5,
    multiple: false,
  })
  const inputTypeOptions = [
    { label: '文本 (Text)', value: 1 },
    { label: '数字 (Number)', value: 2 },
    { label: '文件列表 (Files)', value: 4 },
    { label: '布尔值 (Boolean)', value: 5 },
  ]

  function openAddStartInput() {
    Object.assign(tmpInput, {
      uuid: shortUuid(),
      type: 1,
      name: '',
      title: '',
      required: false,
      limit: 5,
      multiple: false,
    })
    showInputModal.value = true
  }

  function openEditStartInput(item: NodeIODefinition) {
    Object.assign(tmpInput, { ...item })
    showInputModal.value = true
  }

  function saveStartInput() {
    if (!tmpInput.name.trim() || !tmpInput.title.trim()) {
      window['$message'].warning('请填写变量名与显示标题')
      return
    }
    if (!inputCfg.user_inputs) {
      inputCfg.user_inputs = []
    }
    const idx = inputCfg.user_inputs.findIndex((i) => i.uuid === tmpInput.uuid)
    if (idx > -1) {
      Object.assign(inputCfg.user_inputs[idx], { ...tmpInput })
    } else {
      inputCfg.user_inputs.push({ ...tmpInput })
    }
    showInputModal.value = false
  }

  function deleteStartInput(uuid: string) {
    const idx = inputCfg.user_inputs.findIndex((i) => i.uuid === uuid)
    if (idx > -1) inputCfg.user_inputs.splice(idx, 1)
  }

  // Reference input helpers (for Template / Answer / End / HttpRequest / MailSend / DocumentExtractor / etc.)
  function addRefInput(onlyFile = false) {
    if (!inputCfg.ref_inputs) {
      inputCfg.ref_inputs = []
    }
    const candidates = onlyFile ? fileVariableOptions.value : variableOptions.value
    const first = candidates[0]?.value || ''
    const [nodeUuid, paramName] = first ? first.split('::') : ['', 'output']
    inputCfg.ref_inputs.push({
      uuid: shortUuid(),
      name: `var_${inputCfg.ref_inputs.length + 1}`,
      node_uuid: nodeUuid,
      node_param_name: paramName || 'output',
    })
  }

  function removeRefInput(idx: number) {
    inputCfg.ref_inputs.splice(idx, 1)
  }

  function onRefVarChange(refItem: any, val: string) {
    const [nodeUuid, paramName] = (val || '').split('::')
    refItem.node_uuid = nodeUuid || ''
    refItem.node_param_name = paramName || 'output'
  }

  // Switcher case helpers
  function addSwitcherCase() {
    const caseUuid = shortUuid()
    const startNode = props.workflow.nodes.find((n) => n.wfComponent?.name === 'Start')
    const firstParam = startNode?.inputConfig?.user_inputs?.[0]?.name || ''
    if (!Array.isArray(nodeCfg.cases)) {
      nodeCfg.cases = []
    }
    nodeCfg.cases.push({
      uuid: caseUuid,
      operator: 'and',
      target_node_uuid: '',
      conditions: [
        {
          uuid: shortUuid(),
          node_uuid: startNode?.uuid || '',
          node_param_name: firstParam,
          operator: '=',
          value: '',
        },
      ],
    })
    createNewEdge({
      workflow: props.workflow,
      uiWorkflow: props.uiWorkflow,
      source: currentNode.uuid,
      sourceHandle: caseUuid,
      target: '',
    })
  }

  function deleteSwitcherCase(caseUuid: string) {
    const cases = nodeCfg.cases || []
    if (cases.length <= 1) {
      window['$message'].warning('至少保留一个条件分支')
      return
    }
    const idx = cases.findIndex((c: any) => c.uuid === caseUuid)
    if (idx > -1) {
      cases.splice(idx, 1)
      deleteEdgesBySourceHandle(props.workflow, props.uiWorkflow, currentNode.uuid, caseUuid)
    }
  }

  function addSwitcherCondition(wfCase: any) {
    const startNode = props.workflow.nodes.find((n) => n.wfComponent?.name === 'Start')
    wfCase.conditions.push({
      uuid: shortUuid(),
      node_uuid: startNode?.uuid || '',
      node_param_name: startNode?.inputConfig?.user_inputs?.[0]?.name || '',
      operator: '=',
      value: '',
    })
  }

  function onSwitcherTargetChange(sourceHandle: string, targetUuid: string | null) {
    const target = targetUuid || ''
    if (sourceHandle === 'default_handle') {
      nodeCfg.default_target_node_uuid = target
    } else {
      const targetCase = (nodeCfg.cases || []).find((c: any) => c.uuid === sourceHandle)
      if (targetCase) targetCase.target_node_uuid = target
    }
    upsertEdgeBySourceHandle({
      workflow: props.workflow,
      uiWorkflow: props.uiWorkflow,
      source: currentNode.uuid,
      sourceHandle,
      target,
    })
  }

  // Classifier category helpers
  function addClassifierCategory() {
    const catUuid = shortUuid()
    if (!Array.isArray(nodeCfg.categories)) {
      nodeCfg.categories = []
    }
    nodeCfg.categories.push({
      category_uuid: catUuid,
      category_name: `分类_${nodeCfg.categories.length + 1}`,
      target_node_uuid: '',
    })
  }

  function deleteClassifierCategory(catUuid: string) {
    const cats = nodeCfg.categories || []
    if (cats.length <= 2) {
      window['$message'].warning('至少保留两个分类')
      return
    }
    const idx = cats.findIndex((c: any) => c.category_uuid === catUuid)
    if (idx > -1) {
      cats.splice(idx, 1)
      deleteEdgesBySourceHandle(props.workflow, props.uiWorkflow, currentNode.uuid, catUuid)
    }
  }

  function onClassifierTargetChange(cat: any, targetUuid: string | null) {
    cat.target_node_uuid = targetUuid || ''
    upsertEdgeBySourceHandle({
      workflow: props.workflow,
      uiWorkflow: props.uiWorkflow,
      source: currentNode.uuid,
      sourceHandle: cat.category_uuid,
      target: targetUuid || '',
    })
  }

  // HTTP key-value helpers
  function addHttpKv(field: 'headers' | 'params' | 'form_data_body' | 'form_urlencoded_body') {
    if (!Array.isArray(nodeCfg[field])) {
      nodeCfg[field] = []
    }
    nodeCfg[field].push({ name: '', value: '' })
  }

  const httpJsonText = computed({
    get: () => {
      try {
        return JSON.stringify(nodeCfg.json_body || {}, null, 2)
      } catch {
        return '{}'
      }
    },
    set: (val: string) => {
      try {
        nodeCfg.json_body = JSON.parse(val || '{}')
      } catch {
        // ignore invalid intermediate json while typing
      }
    },
  })

  // Guard for Agent / general models if needed
  const fallbackModels = ref<CsSelectableModel[]>([])
  onMounted(async () => {
    loadKbOptions('')
    if (props.models.length === 0) {
      const resp = await csBotApi.listSelectableModels('chat', true)
      if (resp.success && Array.isArray(resp.data)) {
        fallbackModels.value = resp.data
      }
    }
  })

  const showRefInputSection = computed(() =>
    [
      'Answer',
      'Template',
      'End',
      'KnowledgeRetrieval',
      'KeywordExtractor',
      'FaqExtractor',
      'Google',
      'MailSend',
      'HttpRequest',
      'Agent',
      'DocumentExtractor',
    ].includes(compName.value)
  )
</script>

<template>
  <div class="wf-prop-panel">
    <div class="wf-prop-head">
      <div class="flex items-center gap-2 flex-1 min-w-0">
        <SvgIcon
          :icon="getIconByComponentName(compName)"
          :style="{ color: headerColor, fontSize: '20px', flexShrink: 0 }"
        />
        <NInput v-model:value="currentNode.title" size="small" placeholder="节点名称" />
      </div>
      <NButton size="tiny" quaternary @click="emit('close')">关闭</NButton>
    </div>
    <div class="text-xs text-gray-500 px-4 py-2 border-b border-gray-100 bg-gray-50">
      组件类型：<b>{{ compName }}</b>
      <span v-if="currentNode.wfComponent?.remark"> · {{ currentNode.wfComponent.remark }}</span>
    </div>

    <div class="wf-prop-body">
      <!-- Reference Inputs Section -->
      <div v-if="showRefInputSection" class="mb-4">
        <div class="flex items-center justify-between mb-2">
          <span class="text-xs font-semibold text-gray-700">引用上游变量 (ref_inputs)</span>
          <NButton
            size="tiny"
            dashed
            type="primary"
            @click="addRefInput(compName === 'DocumentExtractor')"
          >
            + 新增变量
          </NButton>
        </div>
        <div
          v-for="(refItem, idx) in inputCfg.ref_inputs || []"
          :key="refItem.uuid || idx"
          class="flex items-center gap-1.5 mb-2"
        >
          <NInput
            v-if="compName !== 'DocumentExtractor'"
            v-model:value="refItem.name"
            size="small"
            style="width: 120px"
            placeholder="变量名"
          />
          <NSelect
            size="small"
            class="flex-1"
            :value="refItem.node_uuid ? `${refItem.node_uuid}::${refItem.node_param_name}` : null"
            :options="compName === 'DocumentExtractor' ? fileVariableOptions : variableOptions"
            placeholder="选择上游输出"
            @update:value="(v: string) => onRefVarChange(refItem, v)"
          />
          <NButton size="tiny" type="error" quaternary @click="removeRefInput(idx)">删</NButton>
        </div>
      </div>

      <!-- 1. Start Node -->
      <template v-if="compName === 'Start'">
        <div class="flex items-center justify-between mb-2">
          <span class="text-sm font-semibold">流程入参定义 (user_inputs)</span>
          <NButton size="tiny" type="primary" @click="openAddStartInput">+ 新增入参</NButton>
        </div>
        <div
          v-for="inp in inputCfg.user_inputs || []"
          :key="inp.uuid || inp.name"
          class="flex items-center justify-between border border-gray-200 rounded p-2 mb-2 text-xs"
        >
          <div class="min-w-0">
            <div class="font-medium">
              {{ inp.title }} <NTag size="tiny" class="ml-1">{{ inp.name }}</NTag>
            </div>
            <div class="text-gray-500 mt-0.5">
              类型：{{ getNameByInputType(inp.type) }} · {{ inp.required ? '必填' : '选填' }}
            </div>
          </div>
          <NSpace :size="4">
            <NButton size="tiny" quaternary type="primary" @click="openEditStartInput(inp)">
              编辑
            </NButton>
            <NButton size="tiny" quaternary type="error" @click="deleteStartInput(inp.uuid)">
              删除
            </NButton>
          </NSpace>
        </div>
      </template>

      <!-- 2. Switcher Node -->
      <template v-else-if="compName === 'Switcher'">
        <div class="flex items-center justify-between mb-2">
          <span class="text-sm font-semibold">条件分支规则</span>
          <NButton size="tiny" type="primary" dashed @click="addSwitcherCase">+ 新增分支</NButton>
        </div>
        <NCollapse :default-expanded-names="['0']">
          <NCollapseItem
            v-for="(wfCase, idx) in nodeCfg.cases || []"
            :key="wfCase.uuid"
            :name="String(idx)"
            :title="`分支 ${Number(idx) + 1}`"
          >
            <template #header-extra>
              <NButton
                v-if="(nodeCfg.cases || []).length > 1"
                size="tiny"
                type="error"
                quaternary
                @click.stop="deleteSwitcherCase(wfCase.uuid)"
              >
                删除分支
              </NButton>
            </template>
            <div class="bg-gray-50 p-2 rounded space-y-2">
              <div class="flex items-center justify-between text-xs">
                <span>组合逻辑：</span>
                <NTag
                  size="small"
                  type="info"
                  style="cursor: pointer"
                  @click="wfCase.operator = wfCase.operator === 'and' ? 'or' : 'and'"
                >
                  {{ wfCase.operator === 'and' ? '且 (AND)' : '或 (OR)' }}（点击切换）
                </NTag>
              </div>
              <div
                v-for="(cond, cidx) in wfCase.conditions || []"
                :key="cond.uuid || cidx"
                class="flex flex-col gap-1 border border-gray-200 bg-white p-2 rounded"
              >
                <NSelect
                  size="small"
                  :value="cond.node_uuid ? `${cond.node_uuid}::${cond.node_param_name}` : null"
                  :options="variableOptions"
                  placeholder="条件变量"
                  @update:value="(v: string) => onRefVarChange(cond, v)"
                />
                <div class="flex gap-1.5">
                  <NSelect
                    v-model:value="cond.operator"
                    size="small"
                    style="width: 130px"
                    :options="operatorOptions"
                  />
                  <NInput
                    v-if="cond.operator !== 'empty' && cond.operator !== 'not empty'"
                    v-model:value="cond.value"
                    size="small"
                    placeholder="对比值"
                  />
                  <NButton
                    v-if="wfCase.conditions.length > 1"
                    size="tiny"
                    type="error"
                    quaternary
                    @click="wfCase.conditions.splice(cidx, 1)"
                  >
                    删
                  </NButton>
                </div>
              </div>
              <NButton size="tiny" dashed block @click="addSwitcherCondition(wfCase)">
                + 添加条件
              </NButton>
              <NFormItem label="命中后跳转到" size="small" :show-feedback="false">
                <NSelect
                  :value="wfCase.target_node_uuid || null"
                  :options="targetNodeOptions"
                  clearable
                  placeholder="选择目标节点"
                  @update:value="(v: string | null) => onSwitcherTargetChange(wfCase.uuid, v)"
                />
              </NFormItem>
            </div>
          </NCollapseItem>
        </NCollapse>
        <NDivider style="margin: 12px 0">保底分支 (Else)</NDivider>
        <NFormItem label="默认跳转到" size="small">
          <NSelect
            :value="nodeCfg.default_target_node_uuid || null"
            :options="targetNodeOptions"
            clearable
            placeholder="以上分支均不满足时的默认节点"
            @update:value="(v: string | null) => onSwitcherTargetChange('default_handle', v)"
          />
        </NFormItem>
      </template>

      <!-- 3. Classifier Node -->
      <template v-else-if="compName === 'Classifier'">
        <NForm label-placement="top" size="small">
          <NFormItem label="分类模型">
            <NSelect
              :value="getSelectedModelKey()"
              :options="llmOptions"
              filterable
              clearable
              placeholder="选择模型"
              @update:value="onSelectModel"
            />
          </NFormItem>
        </NForm>
        <div class="flex items-center justify-between mb-2">
          <span class="text-sm font-semibold">分类类目</span>
          <NButton size="tiny" type="primary" dashed @click="addClassifierCategory">
            + 新增分类
          </NButton>
        </div>
        <div
          v-for="(cat, idx) in nodeCfg.categories || []"
          :key="cat.category_uuid"
          class="border border-gray-200 rounded p-2 mb-2 space-y-2 bg-gray-50"
        >
          <div class="flex items-center justify-between text-xs font-medium">
            <span>分类 {{ Number(idx) + 1 }}</span>
            <NButton
              v-if="(nodeCfg.categories || []).length > 2"
              size="tiny"
              type="error"
              quaternary
              @click="deleteClassifierCategory(cat.category_uuid)"
            >
              删除
            </NButton>
          </div>
          <NInput v-model:value="cat.category_name" size="small" placeholder="分类名称与判定说明" />
          <NSelect
            size="small"
            :value="cat.target_node_uuid || null"
            :options="targetNodeOptions"
            clearable
            placeholder="下一步目标节点"
            @update:value="(v: string | null) => onClassifierTargetChange(cat, v)"
          />
        </div>
      </template>

      <!-- 4. Template Node -->
      <template v-else-if="compName === 'Template'">
        <NForm label-placement="top" size="small">
          <NFormItem label="内容模板（使用 {变量名} 引用上方 ref_inputs 变量）">
            <NInput
              v-model:value="nodeCfg.template"
              type="textarea"
              :autosize="{ minRows: 6, maxRows: 14 }"
              placeholder="例如：订单 {order_no} 已通过核验..."
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 5. End Node -->
      <template v-else-if="compName === 'End'">
        <NForm label-placement="top" size="small">
          <NFormItem label="最终输出模板（可使用 {变量名} 引用上游变量）">
            <NInput
              v-model:value="nodeCfg.result"
              type="textarea"
              :autosize="{ minRows: 5, maxRows: 12 }"
              placeholder="例如：{output}"
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 6. Answer Node -->
      <template v-else-if="compName === 'Answer'">
        <NForm label-placement="top" size="small">
          <NFormItem label="对话模型">
            <NSelect
              :value="getSelectedModelKey()"
              :options="llmOptions"
              filterable
              clearable
              @update:value="onSelectModel"
            />
          </NFormItem>
          <NFormItem label="提示词 (Prompt)">
            <NInput
              v-model:value="nodeCfg.prompt"
              type="textarea"
              :autosize="{ minRows: 5, maxRows: 12 }"
              placeholder="使用 {变量名} 注入输入变量..."
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 7. KnowledgeRetrieval Node -->
      <template v-else-if="compName === 'KnowledgeRetrieval'">
        <NForm label-placement="top" size="small">
          <NFormItem label="检索知识库">
            <NSelect
              :value="nodeCfg.knowledge_base_uuid || null"
              :options="kbOptions"
              filterable
              clearable
              placeholder="选择知识库"
              @update:value="onSelectKb"
            />
          </NFormItem>
          <NFormItem label="召回数量 (top_n)">
            <NInputNumber v-model:value="nodeCfg.top_n" :min="1" :max="30" />
          </NFormItem>
          <NFormItem label="最低相似度分数 (score)">
            <NInputNumber
              v-model:value="nodeCfg.score"
              :min="0.1"
              :max="1"
              :step="0.05"
              :precision="2"
            />
          </NFormItem>
          <NFormItem label="严格模式 (is_strict)">
            <NSwitch v-model:value="nodeCfg.is_strict" />
          </NFormItem>
          <NFormItem label="无命中默认回复">
            <NInput
              v-model:value="nodeCfg.default_response"
              type="textarea"
              :autosize="{ minRows: 2, maxRows: 5 }"
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 8. KeywordExtractor / FaqExtractor -->
      <template v-else-if="compName === 'KeywordExtractor' || compName === 'FaqExtractor'">
        <NForm label-placement="top" size="small">
          <NFormItem label="抽取模型">
            <NSelect
              :value="getSelectedModelKey()"
              :options="llmOptions"
              filterable
              clearable
              @update:value="onSelectModel"
            />
          </NFormItem>
          <NFormItem label="提取数量 (top_n)">
            <NInputNumber v-model:value="nodeCfg.top_n" :min="1" :max="30" />
          </NFormItem>
        </NForm>
      </template>

      <!-- 9. HumanFeedback -->
      <template v-else-if="compName === 'HumanFeedback'">
        <NForm label-placement="top" size="small">
          <NFormItem label="暂停等待人工输入时的提示文案">
            <NInput
              v-model:value="nodeCfg.tip"
              type="textarea"
              :autosize="{ minRows: 3, maxRows: 6 }"
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 10. HttpRequest -->
      <template v-else-if="compName === 'HttpRequest'">
        <NForm label-placement="top" size="small">
          <NFormItem label="请求方式 & URL">
            <div class="flex gap-2 w-full">
              <NSelect
                v-model:value="nodeCfg.method"
                style="width: 100px"
                :options="[
                  { label: 'GET', value: 'GET' },
                  { label: 'POST', value: 'POST' },
                ]"
              />
              <NInput v-model:value="nodeCfg.url" placeholder="https://..." />
            </div>
          </NFormItem>
          <NFormItem label="Content-Type">
            <NSelect
              v-model:value="nodeCfg.content_type"
              :options="[
                { label: 'application/json', value: 'application/json' },
                { label: 'text/plain', value: 'text/plain' },
                {
                  label: 'application/x-www-form-urlencoded',
                  value: 'application/x-www-form-urlencoded',
                },
                { label: 'multipart/form-data', value: 'multipart/form-data' },
              ]"
            />
          </NFormItem>
          <NFormItem label="Headers">
            <div class="w-full space-y-1.5">
              <div v-for="(h, idx) in nodeCfg.headers || []" :key="idx" class="flex gap-1.5">
                <NInput v-model:value="h.name" placeholder="Header Key" />
                <NInput v-model:value="h.value" placeholder="Value" />
                <NButton
                  size="tiny"
                  type="error"
                  quaternary
                  @click="nodeCfg.headers.splice(idx, 1)"
                >
                  删
                </NButton>
              </div>
              <NButton size="tiny" dashed @click="addHttpKv('headers')">+ Header</NButton>
            </div>
          </NFormItem>
          <NFormItem v-if="nodeCfg.content_type === 'application/json'" label="JSON Body">
            <NInput
              v-model:value="httpJsonText"
              type="textarea"
              :autosize="{ minRows: 4, maxRows: 10 }"
            />
          </NFormItem>
          <NFormItem v-else-if="nodeCfg.content_type === 'text/plain'" label="Text Body">
            <NInput
              v-model:value="nodeCfg.text_body"
              type="textarea"
              :autosize="{ minRows: 3, maxRows: 8 }"
            />
          </NFormItem>
          <div class="grid grid-cols-2 gap-2">
            <NFormItem label="超时时间(秒)">
              <NInputNumber v-model:value="nodeCfg.timeout" :min="1" :max="120" />
            </NFormItem>
            <NFormItem label="重试次数">
              <NInputNumber v-model:value="nodeCfg.retry_times" :min="0" :max="5" />
            </NFormItem>
          </div>
          <NFormItem label="清理返回 HTML 标签">
            <NSwitch v-model:value="nodeCfg.clear_html" />
          </NFormItem>
        </NForm>
      </template>

      <!-- 11. Google Search -->
      <template v-else-if="compName === 'Google'">
        <NForm label-placement="top" size="small">
          <NFormItem label="搜索查询模板">
            <NInput v-model:value="nodeCfg.query" placeholder="{input}" />
          </NFormItem>
          <NFormItem label="国家/地区">
            <NSelect v-model:value="nodeCfg.country" :options="GOOGLE_COUNTRY_OPTIONS" />
          </NFormItem>
          <NFormItem label="语言">
            <NSelect v-model:value="nodeCfg.language" :options="GOOGLE_LANGUAGE_OPTIONS" />
          </NFormItem>
          <NFormItem label="返回条数 (top_n)">
            <NInputNumber v-model:value="nodeCfg.top_n" :min="1" :max="20" />
          </NFormItem>
        </NForm>
      </template>

      <!-- 12. MailSend -->
      <template v-else-if="compName === 'MailSend'">
        <NForm label-placement="top" size="small">
          <NFormItem label="收件人邮箱 (逗号分隔)">
            <NInput v-model:value="nodeCfg.to_mails" />
          </NFormItem>
          <NFormItem label="抄送邮箱">
            <NInput v-model:value="nodeCfg.cc_mails" />
          </NFormItem>
          <NFormItem label="邮件主题">
            <NInput v-model:value="nodeCfg.subject" />
          </NFormItem>
          <NFormItem label="邮件正文">
            <NInput
              v-model:value="nodeCfg.content"
              type="textarea"
              :autosize="{ minRows: 4, maxRows: 8 }"
            />
          </NFormItem>
        </NForm>
      </template>

      <!-- 13. Agent -->
      <template v-else-if="compName === 'Agent'">
        <NForm label-placement="top" size="small">
          <NFormItem label="覆盖模型（可选）">
            <NSelect
              :value="getSelectedModelKey()"
              :options="llmOptions"
              filterable
              clearable
              @update:value="onSelectModel"
            />
          </NFormItem>
          <NFormItem label="角色 UUID">
            <NInput v-model:value="nodeCfg.character_uuid" placeholder="绑定角色 UUID" />
          </NFormItem>
          <NFormItem label="任务提示词">
            <NInput
              v-model:value="nodeCfg.prompt"
              type="textarea"
              :autosize="{ minRows: 4, maxRows: 8 }"
            />
          </NFormItem>
          <NSpace>
            <NFormItem label="启用 RAG">
              <NSwitch v-model:value="nodeCfg.enable_rag" />
            </NFormItem>
            <NFormItem label="启用 MCP">
              <NSwitch v-model:value="nodeCfg.enable_mcp" />
            </NFormItem>
            <NFormItem label="联网搜索">
              <NSwitch v-model:value="nodeCfg.enable_web_search" />
            </NFormItem>
          </NSpace>
        </NForm>
      </template>
    </div>

    <!-- Start Input Modal -->
    <NModal v-model:show="showInputModal" preset="dialog" title="配置开始节点入参">
      <NForm label-placement="left" :label-width="90" class="py-3">
        <NFormItem label="变量类型">
          <NSelect v-model:value="tmpInput.type" :options="inputTypeOptions" />
        </NFormItem>
        <NFormItem label="变量标识">
          <NInput v-model:value="tmpInput.name" placeholder="英文标识，如 order_no" />
        </NFormItem>
        <NFormItem label="显示标题">
          <NInput v-model:value="tmpInput.title" placeholder="如 订单号" />
        </NFormItem>
        <NFormItem label="是否必填">
          <NSwitch v-model:value="tmpInput.required" />
        </NFormItem>
        <NFormItem v-if="tmpInput.type === 4" label="最大文件数">
          <NInputNumber v-model:value="tmpInput.limit" :min="1" :max="20" />
        </NFormItem>
      </NForm>
      <template #action>
        <NSpace>
          <NButton @click="showInputModal = false">取消</NButton>
          <NButton type="primary" @click="saveStartInput">确定</NButton>
        </NSpace>
      </template>
    </NModal>
  </div>
</template>

<style scoped>
  .wf-prop-panel {
    width: 390px;
    height: 100%;
    background: #ffffff;
    border-left: 1px solid #e5e7eb;
    display: flex;
    flex-direction: column;
    flex-shrink: 0;
  }
  .wf-prop-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 12px 14px;
    border-bottom: 1px solid #e5e7eb;
  }
  .wf-prop-body {
    flex: 1;
    overflow-y: auto;
    padding: 14px;
  }
</style>
