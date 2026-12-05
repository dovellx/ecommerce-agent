<script lang="ts" setup>
  import { ref, watch } from 'vue'
  import {
    NButton,
    NDrawer,
    NDrawerContent,
    NEmpty,
    NPagination,
    NSpace,
    NSpin,
    NTag,
    useDialog,
  } from 'naive-ui'
  import workflowApi from '@/api/workflow'
  import MarkdownRender from '@/components/MarkdownRender/index.vue'
  import type { WfRuntime, WfRuntimeNode } from '../workflow-types'

  const props = defineProps<{
    show: boolean
    wfUuid: string
  }>()

  const emit = defineEmits<{
    (e: 'update:show', val: boolean): void
  }>()

  const dialog = useDialog()
  const loading = ref(false)
  const page = ref(1)
  const pageSize = 10
  const total = ref(0)
  const runtimes = ref<WfRuntime[]>([])

  const expandedRuntimeUuid = ref('')
  const nodesLoading = ref(false)
  const runtimeNodes = ref<WfRuntimeNode[]>([])

  async function loadRuntimes(p = 1) {
    if (!props.wfUuid) return
    loading.value = true
    try {
      const resp = await workflowApi.runtimePage(props.wfUuid, p, pageSize)
      if (resp.success && resp.data) {
        runtimes.value = resp.data.records || []
        total.value = resp.data.total || 0
        page.value = p
      }
    } finally {
      loading.value = false
    }
  }

  async function toggleExpand(rt: WfRuntime) {
    if (expandedRuntimeUuid.value === rt.uuid) {
      expandedRuntimeUuid.value = ''
      runtimeNodes.value = []
      return
    }
    expandedRuntimeUuid.value = rt.uuid
    nodesLoading.value = true
    try {
      const resp = await workflowApi.runtimeNodes(rt.uuid)
      runtimeNodes.value = resp.data || []
    } finally {
      nodesLoading.value = false
    }
  }

  function statusMeta(status: number) {
    if (status === 3) return { label: '成功', type: 'success' as const }
    if (status === 4) return { label: '失败', type: 'error' as const }
    if (status === 2) return { label: '等待输入', type: 'warning' as const }
    return { label: '运行中', type: 'info' as const }
  }

  async function deleteRuntime(uuid: string) {
    const resp = await workflowApi.runtimeDelete(uuid)
    if (resp.success) {
      window['$message'].success('已删除运行记录')
      if (expandedRuntimeUuid.value === uuid) {
        expandedRuntimeUuid.value = ''
        runtimeNodes.value = []
      }
      loadRuntimes(page.value)
    }
  }

  function confirmClearAll() {
    dialog.warning({
      title: '清空运行日志',
      content: '确定清空当前工作流的全部试运行记录？',
      positiveText: '确定',
      negativeText: '取消',
      onPositiveClick: async () => {
        const resp = await workflowApi.runtimeClear(props.wfUuid)
        if (resp.success) {
          window['$message'].success('运行日志已清空')
          expandedRuntimeUuid.value = ''
          runtimeNodes.value = []
          loadRuntimes(1)
        }
      },
    })
  }

  watch(
    () => [props.show, props.wfUuid],
    ([visible]) => {
      if (visible) {
        expandedRuntimeUuid.value = ''
        runtimeNodes.value = []
        loadRuntimes(1)
      }
    }
  )

  defineExpose({ reload: () => loadRuntimes(1) })
</script>

<template>
  <NDrawer
    :show="show"
    :width="640"
    placement="right"
    @update:show="(v: boolean) => emit('update:show', v)"
  >
    <NDrawerContent title="试运行日志与节点明细" closable>
      <template #header>
        <div class="flex items-center justify-between w-full pr-4">
          <span>试运行日志与节点明细</span>
          <NSpace>
            <NButton size="tiny" secondary @click="loadRuntimes(page)">刷新</NButton>
            <NButton
              v-if="runtimes.length > 0"
              size="tiny"
              type="error"
              ghost
              @click="confirmClearAll"
            >
              清空日志
            </NButton>
          </NSpace>
        </div>
      </template>

      <NSpin :show="loading">
        <NEmpty v-if="runtimes.length === 0" description="暂无试运行记录" class="my-12" />
        <div v-else class="space-y-3">
          <div
            v-for="rt in runtimes"
            :key="rt.uuid"
            class="border border-gray-200 rounded p-3 bg-white"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <NTag size="small" :type="statusMeta(rt.status).type">
                  {{ statusMeta(rt.status).label }}
                </NTag>
                <span class="text-xs text-gray-500">{{ rt.createTime }}</span>
              </div>
              <NSpace :size="6">
                <NTag v-if="rt.duration != null" size="tiny" type="info">
                  {{ rt.duration }} ms
                </NTag>
                <NTag v-if="rt.inputTokens != null || rt.outputTokens != null" size="tiny">
                  Tokens: {{ (rt.inputTokens || 0) + (rt.outputTokens || 0) }}
                </NTag>
                <NButton size="tiny" type="primary" text @click="toggleExpand(rt)">
                  {{ expandedRuntimeUuid === rt.uuid ? '收起节点' : '节点明细' }}
                </NButton>
                <NButton size="tiny" type="error" text @click="deleteRuntime(rt.uuid)">
                  删除
                </NButton>
              </NSpace>
            </div>
            <div v-if="rt.statusRemark" class="text-xs text-red-500 mt-1">
              {{ rt.statusRemark }}
            </div>

            <!-- Expanded runtime nodes -->
            <div v-if="expandedRuntimeUuid === rt.uuid" class="mt-3 pt-3 border-t border-gray-100">
              <NSpin :show="nodesLoading">
                <div
                  v-for="node in runtimeNodes"
                  :key="node.uuid"
                  class="bg-gray-50 rounded p-2.5 mb-2 text-xs"
                >
                  <div class="flex items-center justify-between font-medium mb-1">
                    <span>{{ node.nodeTitle || node.nodeUuid }}</span>
                    <span v-if="node.duration != null" class="text-gray-500">
                      {{ node.duration }} ms
                    </span>
                  </div>
                  <div v-if="Object.keys(node.input || {}).length > 0" class="mb-1">
                    <span class="text-gray-500">输入：</span>
                    <span>{{ JSON.stringify(node.input) }}</span>
                  </div>
                  <div v-if="Object.keys(node.output || {}).length > 0">
                    <div class="text-gray-500 mb-0.5">输出：</div>
                    <MarkdownRender
                      :text="
                        Object.entries(node.output)
                          .map(([k, v]: any) => `**${k}**: ${v?.value ?? JSON.stringify(v)}`)
                          .join('\n\n')
                      "
                    />
                  </div>
                </div>
              </NSpin>
            </div>
          </div>
        </div>

        <NPagination
          v-if="total > pageSize"
          class="mt-4 flex justify-end"
          :page="page"
          :page-size="pageSize"
          :item-count="total"
          @update:page="loadRuntimes"
        />
      </NSpin>
    </NDrawerContent>
  </NDrawer>
</template>
