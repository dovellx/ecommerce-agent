<template>
  <n-card :bordered="false" class="proCard">
    <div
      class="flex flex-wrap items-center justify-between gap-3 mb-4 pb-3 border-b border-gray-200"
    >
      <div class="flex items-center gap-3">
        <n-button size="small" quaternary @click="goBack"> ← {{ t('common.back') }} </n-button>
        <span class="text-base font-semibold">{{ curDoc.title || '文档知识图谱' }}</span>
        <n-tag size="small" :type="graphicalStatusType">
          {{ graphicalStatusLabel }}
        </n-tag>
        <span
          v-if="curDoc.graphicalStatus === 'FAIL' && curDoc.failReason"
          class="text-xs text-red-500"
        >
          {{ curDoc.failReason }}
        </span>
      </div>
      <n-space>
        <n-button size="small" secondary @click="goDocDetail">
          {{ t('knowledgeBase.documentDetail') }}
        </n-button>
        <n-button size="small" type="primary" secondary @click="triggerGraphRebuild">
          {{ t('knowledgeBase.reindexGraph') }}
        </n-button>
      </n-space>
    </div>

    <DocumentGraphCanvas
      v-if="graphEmpty !== true && curDocUuid"
      :doc-uuid="curDocUuid"
      :height="canvasHeight"
      @loaded="onGraphLoaded"
    />
    <div
      v-else
      class="flex flex-col items-center justify-center border border-dashed border-gray-200 rounded"
      :style="{ height: `${canvasHeight}px` }"
    >
      <n-empty
        :description="
          curDoc.graphicalStatus === 'DOING'
            ? '知识图谱抽取中，请稍候刷新查看...'
            : '该文档尚未生成知识图谱，可点击右上角「重建图谱」抽取实体关系'
        "
      />
    </div>
  </n-card>
</template>

<script lang="ts" setup>
  import { computed, onMounted, reactive, ref, watch } from 'vue'
  import { useRoute, useRouter } from 'vue-router'
  import documentApi from '@/api/document'
  import { t } from '@/locales'
  import DocumentGraphCanvas from './components/DocumentGraphCanvas.vue'

  const route = useRoute()
  const router = useRouter()

  const curDocUuid = computed(() => (route.params.docUuid as string) || '')
  const curKbUuid = computed(() => (route.query.kbUuid as string) || curDoc.kbUuid || '')
  const canvasHeight = ref(520)
  const graphEmpty = ref<boolean | null>(null)

  const curDoc = reactive<any>({
    uuid: '',
    kbUuid: '',
    title: '',
    graphicalStatus: 'NONE',
    failReason: '',
  })

  const graphicalStatusLabel = computed(() => {
    switch (curDoc.graphicalStatus) {
      case 'DOING':
        return '图谱抽取中'
      case 'DONE':
        return '已图谱化'
      case 'FAIL':
        return '抽取失败'
      default:
        return '未图谱化'
    }
  })

  const graphicalStatusType = computed<'success' | 'warning' | 'error' | 'default'>(() => {
    if (curDoc.graphicalStatus === 'DONE') return 'success'
    if (curDoc.graphicalStatus === 'DOING') return 'warning'
    if (curDoc.graphicalStatus === 'FAIL') return 'error'
    return 'default'
  })

  function onGraphLoaded(isEmpty: boolean) {
    graphEmpty.value = isEmpty
  }

  async function loadDocInfo(uuid: string) {
    const resp = await documentApi.info(uuid)
    if (resp.success && resp.data) {
      Object.assign(curDoc, resp.data)
    }
  }

  async function triggerGraphRebuild() {
    if (!curDocUuid.value) return
    const resp = await documentApi.rebuild(curDocUuid.value, 'graphical')
    if (resp.success) {
      window['$message'].success(t('knowledgeBase.reindexSubmitted'))
      loadDocInfo(curDocUuid.value)
    }
  }

  function goBack() {
    if (curKbUuid.value) {
      router.push({ name: 'KnowledgeBaseDetail', params: { kbUuid: curKbUuid.value } })
    } else {
      router.push({ name: 'KnowledgeBaseDocuments' })
    }
  }

  function goDocDetail() {
    router.push({
      name: 'KnowledgeBaseDocumentDetail',
      params: { docUuid: curDocUuid.value },
      query: { kbUuid: curKbUuid.value },
    })
  }

  watch(
    curDocUuid,
    (uuid) => {
      graphEmpty.value = null
      if (uuid) loadDocInfo(uuid)
    },
    { immediate: true }
  )

  onMounted(() => {
    canvasHeight.value = Math.max(460, window.innerHeight - 280)
  })
</script>
