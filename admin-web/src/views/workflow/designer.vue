<script lang="ts" setup>
  import '@vue-flow/core/dist/style.css'
  import '@vue-flow/core/dist/theme-default.css'
  import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
  import { useRoute, useRouter } from 'vue-router'
  import { NButton, NSpin, NSpace, NTag } from 'naive-ui'
  import { VueFlow, useVueFlow } from '@vue-flow/core'
  import { Background } from '@vue-flow/background'
  import workflowApi from '@/api/workflow'
  import csBotApi, { CsSelectableModel } from '@/api/csBot'
  import SvgIcon from '@/components/SvgIcon/index.vue'
  import { t } from '@/locales'
  import type {
    OperatorItem,
    UIWorkflow,
    WorkflowComponent,
    WorkflowInfo,
    WorkflowNode,
  } from './workflow-types'
  import {
    buildUiWorkflow,
    createNewEdge,
    createNewNode,
    deleteEdgeByUuid,
    deleteNodeByUuid,
    getColorByComponentName,
    getComponentLabel,
    getIconByComponentName,
  } from './workflow-util'
  import WorkflowNodeCard from './components/WorkflowNodeCard.vue'
  import SpecialEdge from './components/SpecialEdge.vue'
  import NodePropertyPanel from './components/NodePropertyPanel.vue'
  import RunDetailModal from './components/RunDetailModal.vue'
  import RuntimeLogsDrawer from './components/RuntimeLogsDrawer.vue'

  const route = useRoute()
  const router = useRouter()

  const wfUuid = computed(() => (route.params.uuid as string) || '')
  const loading = ref(false)
  const saving = ref(false)
  const components = ref<WorkflowComponent[]>([])
  const operators = ref<OperatorItem[]>([])
  const models = ref<CsSelectableModel[]>([])

  const workflow = reactive<WorkflowInfo>({
    uuid: '',
    title: '',
    remark: '',
    isPublic: false,
    isEnable: true,
    nodes: [],
    edges: [],
    deleteNodes: [],
    deleteEdges: [],
  })

  const uiWorkflow = reactive<UIWorkflow>({
    nodes: [],
    edges: [],
  })

  const selectedNodeUuid = ref('')
  const selectedNode = computed<WorkflowNode | undefined>(() =>
    workflow.nodes.find((n) => n.uuid === selectedNodeUuid.value)
  )

  const showRunModal = ref(false)
  const showLogsDrawer = ref(false)
  const logsDrawerRef = ref<InstanceType<typeof RuntimeLogsDrawer> | null>(null)
  const flowWrapperRef = ref<HTMLElement | null>(null)

  const { onConnect, onNodeClick, onPaneClick, onNodeDragStop, fitView, screenToFlowCoordinate } =
    useVueFlow()

  const defaultModelRef = computed(() => {
    const first = models.value[0]
    return first ? { platform: first.platform, name: first.name } : undefined
  })

  async function loadMetadata() {
    const [compResp, opResp, modelResp] = await Promise.all([
      workflowApi.listAvailableComponents(),
      workflowApi.listOperators(),
      csBotApi.listSelectableModels('chat', true),
    ])
    if (compResp.success && Array.isArray(compResp.data)) {
      components.value = compResp.data.filter((c: WorkflowComponent) => c.isEnable)
    }
    if (opResp.success && Array.isArray(opResp.data)) {
      operators.value = opResp.data
    }
    if (modelResp.success && Array.isArray(modelResp.data)) {
      models.value = modelResp.data
    }
  }

  async function loadWorkflow(uuid: string) {
    if (!uuid) return
    loading.value = true
    selectedNodeUuid.value = ''
    try {
      const resp = await workflowApi.getInfo(uuid)
      if (resp.success && resp.data) {
        const data = resp.data
        Object.assign(workflow, {
          id: data.id,
          uuid: data.uuid,
          title: data.title || '',
          remark: data.remark || '',
          isPublic: !!data.isPublic,
          isEnable: data.isEnable !== false,
          nodes: (data.nodes || []).map((n: any) => ({
            ...n,
            inputConfig: {
              user_inputs: n.inputConfig?.user_inputs || [],
              ref_inputs: n.inputConfig?.ref_inputs || [],
            },
            nodeConfig: n.nodeConfig || {},
          })),
          edges: data.edges || [],
          userId: data.userId,
          userUuid: data.userUuid,
          userName: data.userName,
          createTime: data.createTime,
          deleteNodes: [],
          deleteEdges: [],
        })
        const built = buildUiWorkflow(workflow)
        uiWorkflow.nodes.splice(0, uiWorkflow.nodes.length, ...built.nodes)
        uiWorkflow.edges.splice(0, uiWorkflow.edges.length, ...built.edges)
        nextTick(() => {
          setTimeout(() => fitView({ padding: 0.2 }), 80)
        })
      }
    } finally {
      loading.value = false
    }
  }

  onConnect((connection) => {
    if (!connection.source || !connection.target) return
    createNewEdge({
      workflow,
      uiWorkflow,
      source: connection.source,
      sourceHandle: connection.sourceHandle || '',
      target: connection.target,
    })
  })

  onNodeClick(({ node }) => {
    selectedNodeUuid.value = node.id
  })

  onPaneClick(() => {
    selectedNodeUuid.value = ''
  })

  onNodeDragStop(({ node }) => {
    if (!node) return
    const target = workflow.nodes.find((n) => n.uuid === node.id)
    if (target) {
      target.positionX = Math.round(node.position.x)
      target.positionY = Math.round(node.position.y)
    }
  })

  function onDragStart(event: DragEvent, compName: string) {
    if (event.dataTransfer) {
      event.dataTransfer.setData('application/vueflow', compName)
      event.dataTransfer.effectAllowed = 'move'
    }
  }

  function onDragOver(event: DragEvent) {
    event.preventDefault()
    if (event.dataTransfer) {
      event.dataTransfer.dropEffect = 'move'
    }
  }

  function onDrop(event: DragEvent) {
    const compName = event.dataTransfer?.getData('application/vueflow')
    if (!compName) return
    if (compName === 'Start') {
      window['$message'].warning('开始节点只能存在一个')
      return
    }
    const comp = components.value.find((c) => c.name === compName)
    if (!comp) return
    const pos = screenToFlowCoordinate({ x: event.clientX, y: event.clientY })
    const created = createNewNode(workflow, uiWorkflow, comp, pos, defaultModelRef.value)
    selectedNodeUuid.value = created.uuid
  }

  function handleDeleteNode(nodeUuid: string) {
    if (selectedNodeUuid.value === nodeUuid) {
      selectedNodeUuid.value = ''
    }
    deleteNodeByUuid(workflow, uiWorkflow, nodeUuid)
  }

  function handleDeleteEdge(edgeUuid: string) {
    deleteEdgeByUuid(workflow, uiWorkflow, edgeUuid)
  }

  async function handleSave() {
    if (saving.value || !workflow.uuid) return
    saving.value = true
    try {
      const resp = await workflowApi.updateGraph({
        uuid: workflow.uuid,
        nodes: workflow.nodes,
        edges: workflow.edges,
        deleteNodes: workflow.deleteNodes,
        deleteEdges: workflow.deleteEdges,
      })
      if (resp.success && resp.data) {
        window['$message'].success(t('workflow.saveSuccess'))
        await loadWorkflow(workflow.uuid)
      }
    } finally {
      saving.value = false
    }
  }

  function onRunDone() {
    logsDrawerRef.value?.reload()
  }

  watch(wfUuid, (val) => {
    if (val) loadWorkflow(val)
  })

  onMounted(async () => {
    await loadMetadata()
    if (wfUuid.value) {
      await loadWorkflow(wfUuid.value)
    }
  })
</script>

<template>
  <div class="wf-designer-page">
    <!-- Top Action Bar -->
    <div class="wf-toolbar">
      <div class="flex items-center gap-3 min-w-0">
        <NButton size="small" quaternary @click="router.push({ name: 'Workflows' })">
          ← {{ t('common.back') }}
        </NButton>
        <span class="text-base font-semibold truncate">{{ workflow.title || '工作流编排' }}</span>
        <NTag
          v-if="workflow.uuid === '019b8500080070008000000000000001'"
          size="small"
          type="success"
        >
          {{ t('workflow.afterSaleSopBadge') }}
        </NTag>
        <NTag size="small" :type="workflow.isEnable ? 'info' : 'default'" :bordered="false">
          {{ workflow.isEnable ? t('common.enable') : t('common.disable') }}
        </NTag>
      </div>
      <NSpace>
        <NButton size="small" secondary @click="fitView({ padding: 0.2 })">自适应画布</NButton>
        <NButton size="small" secondary @click="showLogsDrawer = true">
          {{ t('workflow.runtimeLogs') }}
        </NButton>
        <NButton size="small" type="success" secondary @click="showRunModal = true">
          {{ t('workflow.trialRun') }}
        </NButton>
        <NButton size="small" type="primary" :loading="saving" @click="handleSave">
          {{ t('workflow.saveGraph') }}
        </NButton>
      </NSpace>
    </div>

    <!-- Main Designer Workspace -->
    <NSpin :show="loading" class="wf-workspace-spin">
      <div class="wf-workspace">
        <!-- Left Node Palette -->
        <aside class="wf-palette">
          <div class="text-xs font-semibold text-gray-500 mb-2">
            {{ t('workflow.nodePalette') }}（拖拽到画布）
          </div>
          <div class="space-y-1.5">
            <div
              v-for="comp in components"
              :key="comp.uuid"
              class="wf-palette-item"
              :draggable="comp.name !== 'Start'"
              @dragstart="(e) => onDragStart(e, comp.name)"
            >
              <SvgIcon
                :icon="getIconByComponentName(comp.name)"
                :style="{ color: getColorByComponentName(comp.name), fontSize: '16px' }"
              />
              <span class="truncate">{{ getComponentLabel(comp.name, comp.title) }}</span>
            </div>
          </div>
        </aside>

        <!-- Center Vue Flow Canvas -->
        <div ref="flowWrapperRef" class="wf-canvas" @drop="onDrop" @dragover="onDragOver">
          <VueFlow
            :nodes="uiWorkflow.nodes"
            :edges="uiWorkflow.edges"
            fit-view-on-init
            :min-zoom="0.25"
            :max-zoom="2"
          >
            <Background pattern-color="#d1d5db" :gap="18" />

            <template #node-wfnode="nodeProps">
              <WorkflowNodeCard
                v-bind="nodeProps"
                :workflow="workflow"
                :operators="operators"
                @delete-node="handleDeleteNode"
              />
            </template>

            <template #edge-special="edgeProps">
              <SpecialEdge v-bind="edgeProps" @delete-edge="handleDeleteEdge" />
            </template>
          </VueFlow>

          <div
            v-if="!selectedNode"
            class="absolute bottom-3 left-3 bg-white/90 text-xs text-gray-500 px-3 py-1.5 rounded shadow-sm border border-gray-200 pointer-events-none"
          >
            {{ t('workflow.selectNodeTip') }}
          </div>
        </div>

        <!-- Right Property Panel -->
        <NodePropertyPanel
          v-if="selectedNode"
          :key="selectedNode.uuid"
          :workflow="workflow"
          :ui-workflow="uiWorkflow"
          :wf-node="selectedNode"
          :operators="operators"
          :models="models"
          @close="selectedNodeUuid = ''"
        />
      </div>
    </NSpin>

    <!-- Trial Run Modal -->
    <RunDetailModal v-model:show="showRunModal" :workflow="workflow" @run-done="onRunDone" />

    <!-- Runtime Logs Drawer -->
    <RuntimeLogsDrawer ref="logsDrawerRef" v-model:show="showLogsDrawer" :wf-uuid="workflow.uuid" />
  </div>
</template>

<style scoped>
  .wf-designer-page {
    display: flex;
    flex-direction: column;
    height: calc(100vh - 122px);
    min-height: 540px;
    background: #ffffff;
    border-radius: 6px;
    overflow: hidden;
    border: 1px solid #e5e7eb;
  }
  .wf-toolbar {
    height: 52px;
    padding: 0 16px;
    border-bottom: 1px solid #e5e7eb;
    display: flex;
    align-items: center;
    justify-content: space-between;
    background: #ffffff;
    flex-shrink: 0;
  }
  .wf-workspace-spin {
    flex: 1;
    min-height: 0;
  }
  .wf-workspace-spin :deep(.n-spin-content) {
    height: 100%;
  }
  .wf-workspace {
    display: flex;
    height: 100%;
    width: 100%;
    overflow: hidden;
  }
  .wf-palette {
    width: 210px;
    border-right: 1px solid #e5e7eb;
    background: #fafafa;
    padding: 12px;
    overflow-y: auto;
    flex-shrink: 0;
  }
  .wf-palette-item {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 8px 10px;
    background: #ffffff;
    border: 1px solid #e5e7eb;
    border-radius: 8px;
    font-size: 13px;
    cursor: grab;
    transition: border-color 0.15s, box-shadow 0.15s;
  }
  .wf-palette-item:hover {
    border-color: #2080f0;
    box-shadow: 0 1px 4px rgba(32, 128, 240, 0.12);
  }
  .wf-canvas {
    flex: 1;
    height: 100%;
    position: relative;
    background: #f8fafc;
  }
  .wf-canvas :deep(.vue-flow__node.selected .wf-card) {
    border-color: #2080f0;
    box-shadow: 0 0 0 2px rgba(32, 128, 240, 0.22);
  }
  .wf-canvas :deep(.vue-flow__handle) {
    width: 9px;
    height: 16px;
    border-radius: 4px;
    background: #475569;
  }
  .wf-canvas :deep(.vue-flow__node.selected .vue-flow__handle) {
    background: #2080f0;
  }
  .wf-canvas :deep(.vue-flow__edge.selected .vue-flow__edge-path) {
    stroke: #2080f0;
    stroke-width: 2;
  }
</style>
