<script lang="ts" setup>
  import { computed, onUnmounted, reactive, ref, watch } from 'vue'
  import {
    NAlert,
    NButton,
    NInput,
    NInputNumber,
    NModal,
    NSpace,
    NSwitch,
    NTag,
    NUpload,
  } from 'naive-ui'
  import type { UploadFileInfo } from 'naive-ui'
  import workflowApi from '@/api/workflow'
  import { useGlobSetting } from '@/hooks/setting'
  import { useUser } from '@/store/modules/user'
  import MarkdownRender from '@/components/MarkdownRender/index.vue'
  import SvgIcon from '@/components/SvgIcon/index.vue'
  import type { WfRuntimeNode, WorkflowInfo } from '../workflow-types'
  import { getColorByComponentName, getIconByComponentName } from '../workflow-util'

  const props = defineProps<{
    show: boolean
    workflow: WorkflowInfo
  }>()

  const emit = defineEmits<{
    (e: 'update:show', val: boolean): void
    (e: 'runDone'): void
  }>()

  const globSetting = useGlobSetting()
  const userStore = useUser()

  const startNode = computed(() =>
    props.workflow.nodes.find((n) => n.wfComponent?.name === 'Start')
  )

  interface InputField {
    uuid: string
    name: string
    title: string
    type: number
    required: boolean
    value: any
  }

  const inputFields = ref<InputField[]>([])
  const running = ref(false)
  const runtimeUuid = ref('')
  const runtimeNodes = reactive<WfRuntimeNode[]>([])
  const runtimeError = ref('')
  const runtimeSummary = ref<{
    inputTokens?: number
    outputTokens?: number
    duration?: number
  } | null>(null)
  const waitingFeedback = ref(false)
  const feedbackTip = ref('')
  const feedbackText = ref('')
  let abortController: AbortController | null = null

  function initInputs() {
    inputFields.value = (startNode.value?.inputConfig?.user_inputs || []).map((inp) => ({
      uuid: inp.uuid,
      name: inp.name,
      title: inp.title || inp.name,
      type: inp.type || 1,
      required: !!inp.required,
      value: inp.type === 5 ? false : inp.type === 4 ? [] : '',
    }))
  }

  watch(
    () => [props.show, props.workflow.uuid],
    ([visible]) => {
      if (visible) {
        initInputs()
      }
    },
    { immediate: true }
  )

  function onFileUploadFinish(
    field: InputField,
    { file, event }: { file: UploadFileInfo; event?: ProgressEvent }
  ) {
    try {
      const resp = JSON.parse((event?.target as XMLHttpRequest)?.response || '{}')
      if (resp.success && resp.data?.uuid) {
        if (!Array.isArray(field.value)) field.value = []
        field.value.push(resp.data.uuid)
      }
    } catch {
      // ignore
    }
    return file
  }

  function buildStreamHandlers(nodeMap: Map<string, WfRuntimeNode>) {
    return {
      startCallback: (jsonStr: string) => {
        try {
          const parsed = JSON.parse(jsonStr)
          runtimeUuid.value = parsed.uuid || ''
        } catch {
          // ignore
        }
      },
      messageReceived: (chunk: string, eventName: string) => {
        try {
          if (eventName.includes('[NODE_RUN_')) {
            const nodeUuid = eventName.replace('[NODE_RUN_', '').replace(']', '')
            const rtNode = JSON.parse(chunk) as WfRuntimeNode
            rtNode.input = rtNode.input || {}
            rtNode.output = rtNode.output || {}
            const wfNode = props.workflow.nodes.find((n) => n.uuid === nodeUuid)
            if (wfNode) {
              rtNode.nodeTitle = rtNode.nodeTitle || wfNode.title
              rtNode.wfComponent = rtNode.wfComponent || wfNode.wfComponent
            }
            nodeMap.set(nodeUuid, rtNode)
            runtimeNodes.push(rtNode)
          } else if (eventName.includes('[NODE_CHUNK_')) {
            const nodeUuid = eventName.replace('[NODE_CHUNK_', '').replace(']', '')
            const target = nodeMap.get(nodeUuid)
            if (target) {
              if (!target.output.output) {
                target.output.output = { type: 1, title: 'output', value: '' }
              }
              target.output.output.value = `${target.output.output.value || ''}${chunk}`
            }
          } else if (eventName.includes('[NODE_INPUT_')) {
            const nodeUuid = eventName.replace('[NODE_INPUT_', '').replace(']', '')
            const target = nodeMap.get(nodeUuid)
            if (target) {
              const obj = JSON.parse(chunk)
              target.input = { ...target.input, [obj.name]: obj.content }
            }
          } else if (eventName.includes('[NODE_OUTPUT_')) {
            const nodeUuid = eventName.replace('[NODE_OUTPUT_', '').replace(']', '')
            const target = nodeMap.get(nodeUuid)
            if (target) {
              const obj = JSON.parse(chunk)
              target.output = { ...target.output, [obj.name]: obj.content }
            }
          } else if (eventName.includes('[NODE_METRICS_')) {
            const nodeUuid = eventName.replace('[NODE_METRICS_', '').replace(']', '')
            const target = nodeMap.get(nodeUuid)
            if (target) {
              const metrics = JSON.parse(chunk)
              target.metadata = metrics
              target.duration = metrics.durationMs ?? target.duration
            }
          } else if (eventName.includes('[RUNTIME_METRICS]')) {
            runtimeSummary.value = JSON.parse(chunk)
          } else if (eventName.includes('[NODE_WAIT_FEEDBACK_BY_')) {
            waitingFeedback.value = true
            feedbackTip.value = chunk || '请输入人工反馈内容后继续执行'
            running.value = false
          }
        } catch {
          // ignore non-json chunks
        }
      },
      doneCallback: () => {
        running.value = false
        waitingFeedback.value = false
        window['$message'].success('工作流试运行完成')
        emit('runDone')
      },
      errorCallback: (err: string) => {
        running.value = false
        waitingFeedback.value = false
        runtimeError.value = err || '执行失败'
        window['$message'].error(runtimeError.value)
      },
    }
  }

  async function startRun() {
    if (running.value) return
    for (const f of inputFields.value) {
      if (
        f.required &&
        (f.value === null || f.value === '' || (Array.isArray(f.value) && f.value.length === 0))
      ) {
        window['$message'].warning(`请填写必填入参：${f.title}`)
        return
      }
    }
    running.value = true
    runtimeError.value = ''
    runtimeSummary.value = null
    waitingFeedback.value = false
    runtimeNodes.splice(0, runtimeNodes.length)
    abortController = new AbortController()
    const nodeMap = new Map<string, WfRuntimeNode>()

    const payloadInputs = inputFields.value.map((f) => ({
      name: f.name,
      content: { title: f.title, value: f.value, type: f.type },
    }))

    try {
      await workflowApi.runWorkflowSse(props.workflow.uuid, payloadInputs, {
        signal: abortController.signal,
        ...buildStreamHandlers(nodeMap),
      })
    } catch {
      running.value = false
    }
  }

  async function submitFeedback() {
    if (!runtimeUuid.value || running.value) return
    running.value = true
    waitingFeedback.value = false
    abortController = new AbortController()
    const nodeMap = new Map<string, WfRuntimeNode>()
    try {
      await workflowApi.resumeWorkflowSse(runtimeUuid.value, feedbackText.value, {
        signal: abortController.signal,
        ...buildStreamHandlers(nodeMap),
      })
    } catch {
      running.value = false
    }
  }

  function stopRun() {
    abortController?.abort()
    running.value = false
  }

  onUnmounted(() => {
    abortController?.abort()
  })
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    :title="`试运行工作流：${workflow.title}`"
    style="width: 820px; max-width: 95vw"
    :mask-closable="false"
    @update:show="(v: boolean) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <!-- Start Inputs -->
      <div class="bg-gray-50 p-3 rounded border border-gray-200 space-y-2.5">
        <div class="text-xs font-semibold text-gray-600">开始节点输入参数</div>
        <div v-if="inputFields.length === 0" class="text-xs text-gray-400">
          当前工作流无自定义入参，可直接点击「开始试运行」。
        </div>
        <div
          v-for="field in inputFields"
          :key="field.uuid || field.name"
          class="flex items-start gap-3"
        >
          <div class="w-44 text-xs pt-1.5 text-gray-700 shrink-0">
            <span v-if="field.required" class="text-red-500 mr-0.5">*</span>
            {{ field.title }}
            <span class="text-gray-400">({{ field.name }})</span>
          </div>
          <div class="flex-1">
            <NInput
              v-if="field.type === 1"
              v-model:value="field.value"
              type="textarea"
              size="small"
              :autosize="{ minRows: 1, maxRows: 4 }"
            />
            <NInputNumber v-else-if="field.type === 2" v-model:value="field.value" size="small" />
            <NSwitch v-else-if="field.type === 5" v-model:value="field.value" />
            <NUpload
              v-else-if="field.type === 4"
              :action="`${globSetting.apiUrl}/admin/file/upload`"
              :headers="{ Authorization: userStore.getToken }"
              multiple
              @finish="(opts) => onFileUploadFinish(field, opts)"
            >
              <NButton size="small">上传文件</NButton>
            </NUpload>
          </div>
        </div>
        <div class="flex justify-end gap-2 pt-1">
          <NButton v-if="running" size="small" type="warning" @click="stopRun">停止运行</NButton>
          <NButton type="primary" size="small" :loading="running" @click="startRun">
            开始试运行
          </NButton>
        </div>
      </div>

      <!-- Human Feedback -->
      <NAlert v-if="waitingFeedback" type="warning" title="流程暂停：等待人工反馈">
        <div class="text-xs mb-2">{{ feedbackTip }}</div>
        <div class="flex gap-2">
          <NInput
            v-model:value="feedbackText"
            type="textarea"
            size="small"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="请输入人工审核意见或补充信息..."
          />
          <NButton type="primary" size="small" @click="submitFeedback">提交并继续</NButton>
        </div>
      </NAlert>

      <!-- Runtime Error -->
      <NAlert v-if="runtimeError" type="error" title="运行错误">{{ runtimeError }}</NAlert>

      <!-- Summary Metrics -->
      <div v-if="runtimeSummary" class="flex flex-wrap gap-2 text-xs">
        <NTag v-if="runtimeSummary.duration != null" size="small" type="info">
          总耗时: {{ runtimeSummary.duration }} ms
        </NTag>
        <NTag v-if="runtimeSummary.inputTokens != null" size="small">
          Input Tokens: {{ runtimeSummary.inputTokens }}
        </NTag>
        <NTag v-if="runtimeSummary.outputTokens != null" size="small">
          Output Tokens: {{ runtimeSummary.outputTokens }}
        </NTag>
      </div>

      <!-- Step-by-step Node Execution Trace -->
      <div class="max-h-[420px] overflow-y-auto space-y-2.5">
        <div
          v-for="node in runtimeNodes"
          :key="node.uuid"
          class="border border-gray-200 rounded p-3 bg-white"
        >
          <div class="flex items-center justify-between mb-2 pb-1.5 border-b border-gray-100">
            <div class="flex items-center gap-1.5 font-medium text-sm">
              <SvgIcon
                v-if="node.wfComponent"
                :icon="getIconByComponentName(node.wfComponent.name)"
                :style="{ color: getColorByComponentName(node.wfComponent.name) }"
              />
              <span>{{ node.nodeTitle || node.uuid }}</span>
            </div>
            <NSpace :size="6">
              <NTag v-if="node.duration != null" size="tiny" type="info">
                {{ node.duration }} ms
              </NTag>
              <NTag v-if="node.metadata?.modelName" size="tiny" type="success">
                {{ node.metadata.modelName }}
              </NTag>
            </NSpace>
          </div>
          <div class="grid grid-cols-1 gap-2 text-xs">
            <div v-if="Object.keys(node.input || {}).length > 0">
              <div class="font-semibold text-gray-500 mb-1">输入 (Input)</div>
              <div
                v-for="(val, key) in node.input"
                :key="String(key)"
                class="bg-gray-50 rounded px-2 py-1 mb-1"
              >
                <span class="font-medium text-gray-700">{{ key }}: </span>
                <span class="whitespace-pre-wrap">{{ val?.value ?? val }}</span>
              </div>
            </div>
            <div v-if="Object.keys(node.output || {}).length > 0">
              <div class="font-semibold text-gray-500 mb-1">输出 (Output)</div>
              <div
                v-for="(val, key) in node.output"
                :key="String(key)"
                class="bg-blue-50/40 rounded px-2 py-1.5"
              >
                <div class="font-medium text-gray-700 mb-0.5">{{ key }}</div>
                <MarkdownRender :text="String(val?.value ?? val ?? '')" />
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </NModal>
</template>
