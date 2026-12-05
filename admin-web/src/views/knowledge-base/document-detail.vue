<template>
  <n-card :bordered="false" class="proCard">
    <div
      class="flex flex-wrap items-center justify-between gap-3 mb-4 pb-3 border-b border-gray-200"
    >
      <div class="flex flex-wrap items-center gap-2">
        <n-button size="small" quaternary @click="goBackToDocs">
          ← {{ t('common.back') }}
        </n-button>
        <span class="text-base font-semibold">{{ curDoc.title || '文档分段详情' }}</span>
        <n-tag size="small" :type="segmentMode === 'qa' ? 'success' : 'info'" :bordered="false">
          {{ segmentModeLabel }}
        </n-tag>
        <n-tag size="small" :type="statusTagType(curDoc.embeddingStatus)">
          向量：{{ statusLabel(curDoc.embeddingStatus) }}
        </n-tag>
        <n-tag size="small" :type="statusTagType(curDoc.graphicalStatus)">
          图谱：{{
            curDoc.graphicalStatus === 'DONE' ? '已图谱化' : statusLabel(curDoc.graphicalStatus)
          }}
        </n-tag>
        <span class="text-xs text-gray-500">字数：{{ curDoc.wordCount || 0 }}</span>
      </div>

      <n-space>
        <n-button size="small" secondary @click="showRawContent = true">查看正文</n-button>
        <n-button v-if="curDoc.sourceFileUuid" size="small" secondary @click="openAttachment">
          {{ t('knowledgeBase.viewAttachment') }}
        </n-button>
        <n-button size="small" secondary @click="goGraph">
          {{ t('knowledgeBase.documentGraph') }}
        </n-button>
        <n-button
          size="small"
          secondary
          :disabled="indexInProgress"
          @click="confirmRebuild('embedding')"
        >
          {{ t('knowledgeBase.reindexEmbedding') }}
        </n-button>
        <n-button
          size="small"
          secondary
          :disabled="indexInProgress"
          @click="confirmRebuild('graphical')"
        >
          {{ t('knowledgeBase.reindexGraph') }}
        </n-button>
      </n-space>
    </div>

    <!-- Index status / failure alerts -->
    <n-alert v-if="indexInProgress" type="info" class="mb-3">
      正在执行后台向量化/QA生成或图谱抽取任务，页面将每 3 秒自动刷新进度...
    </n-alert>
    <n-alert
      v-else-if="curDoc.embeddingStatus === 'FAIL' || curDoc.graphicalStatus === 'FAIL'"
      type="error"
      class="mb-3"
    >
      <div class="flex items-center justify-between gap-2">
        <div>
          <div class="font-medium">索引处理异常</div>
          <div v-for="(item, idx) in indexFailures" :key="idx" class="text-xs mt-1">
            [{{ item.taskType }}] {{ item.userMsg || item.failReason }}
          </div>
          <div v-if="indexFailures.length === 0 && curDoc.failReason" class="text-xs mt-1">
            {{ curDoc.failReason }}
          </div>
        </div>
        <n-button size="small" type="error" secondary @click="retryDocIndex">
          {{ t('knowledgeBase.retryIndex') }}
        </n-button>
      </div>
    </n-alert>

    <!-- QA Mode Toolbar -->
    <div v-if="segmentMode === 'qa'" class="flex flex-wrap items-center gap-2 mb-3">
      <n-button type="primary" size="small" @click="openAddQaPair"> + 新增 QA 问答对 </n-button>
      <n-button type="success" secondary size="small" @click="openQaImportModal">
        {{ t('knowledgeBase.importQa') }}
      </n-button>
      <n-button
        type="warning"
        secondary
        size="small"
        :disabled="indexInProgress"
        @click="confirmGenerateQa"
      >
        {{ t('knowledgeBase.autoGenerateQa') }}
      </n-button>
      <n-button size="small" quaternary @click="downloadQaTemplate">
        {{ t('knowledgeBase.downloadQaTemplate') }}
      </n-button>
    </div>

    <!-- Segment views by mode -->
    <QaSegmentList
      v-if="segmentMode === 'qa'"
      :segments="segments"
      :page="pagination.page"
      :page-size="pagination.pageSize"
      :item-count="pagination.itemCount"
      :loading="loading"
      :max-height="tableMaxHeight"
      @edit-pair="openEditQaPair"
      @toggle-status="(seg) => confirmToggleStatus(seg, seg.isEnabled === false)"
      @delete-segment="(uuid) => confirmDelete('segment', uuid)"
      @retry="(seg) => confirmToggleStatus(seg, true)"
      @repair="confirmRepairVector"
      @update:page="loadList"
    />

    <ParentChildSegmentList
      v-else-if="segmentMode === 'parent_child'"
      :segments="segments"
      :page="pagination.page"
      :page-size="pagination.pageSize"
      :item-count="pagination.itemCount"
      :loading="loading"
      @edit-segment="(seg) => openEdit('segment', seg)"
      @edit-child="(child) => openEdit('child', child)"
      @add-child="openAddChild"
      @delete-child="(uuid) => confirmDelete('child', uuid)"
      @delete-segment="(uuid) => confirmDelete('segment', uuid)"
      @toggle-status="(seg) => confirmToggleStatus(seg, seg.isEnabled === false)"
      @rechunk="confirmRegenerateChildren"
      @retry="(seg) => confirmToggleStatus(seg, true)"
      @repair="confirmRepairVector"
      @update:page="loadList"
    />

    <n-data-table
      v-else
      remote
      :loading="loading"
      :max-height="tableMaxHeight"
      :columns="textColumns"
      :data="segments"
      :row-key="(row: KbSegment) => row.uuid"
      :pagination="{
        page: pagination.page,
        pageSize: pagination.pageSize,
        itemCount: pagination.itemCount,
        prefix: () => t('table.totalCount', { count: pagination.itemCount }),
      }"
      :single-line="false"
      :bordered="true"
      @update:page="loadList"
    />

    <!-- Raw content modal -->
    <n-modal v-model:show="showRawContent" preset="card" title="文档正文" style="width: 760px">
      <div class="whitespace-pre-wrap text-sm max-h-[60vh] overflow-y-auto">
        {{ curDoc.remark || '暂无正文内容' }}
      </div>
    </n-modal>

    <!-- QA Append Import Modal -->
    <n-modal
      v-model:show="showQaImportModal"
      preset="card"
      :title="t('knowledgeBase.importQa')"
      style="width: 580px"
    >
      <n-space vertical :size="12">
        <n-alert type="info" :show-icon="true">
          向当前 QA 文档追加导入 Excel (.xlsx/.xls) 或 CSV 文件（首行表头
          <code>question,answer</code>）。相同标准答案会自动合并并去重问法，导入后立即触发向量化。
        </n-alert>
        <n-upload
          v-model:file-list="qaImportFileList"
          :action="`${globSetting.apiUrl}/admin/document/importQa/${curDocUuid}`"
          :headers="{ Authorization: userStore.getToken }"
          :max="1"
          accept=".xlsx,.xls,.csv"
          @before-upload="onQaImportBefore"
          @finish="onQaImportFinish"
          @error="onQaImportError"
        >
          <n-upload-dragger>
            <div class="text-sm font-medium">点击或拖拽 QA Excel / CSV 文件到此处立即导入</div>
          </n-upload-dragger>
        </n-upload>
      </n-space>
      <template #footer>
        <n-space justify="space-between">
          <n-button size="small" quaternary @click="downloadQaTemplate">
            {{ t('knowledgeBase.downloadQaTemplate') }}
          </n-button>
          <n-button size="small" @click="showQaImportModal = false">{{
            t('common.close')
          }}</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- Edit / Add Segment / QA Pair / Child Chunk Modal -->
    <n-modal
      v-model:show="editState.show"
      preset="card"
      :title="editModalTitle"
      style="width: 680px"
    >
      <template
        v-if="editState.type === 'qaPair' || (editState.type === 'question' && editState.isNew)"
      >
        <div class="mb-3">
          <div class="text-sm font-medium mb-2">相似问法列表（支持多问法指向同一答案）</div>
          <div
            v-for="(_q, idx) in editState.questions"
            :key="idx"
            class="flex items-center gap-2 mb-2"
          >
            <n-input
              v-model:value="editState.questions[idx]"
              :placeholder="`问法 ${idx + 1}，例如：支持7天无理由退货吗？`"
            />
            <n-button
              v-if="editState.questions.length > 1"
              size="small"
              type="error"
              quaternary
              @click="editState.questions.splice(idx, 1)"
            >
              删除
            </n-button>
          </div>
          <n-button size="tiny" type="primary" dashed @click="editState.questions.push('')">
            + 添加相似问法
          </n-button>
        </div>
        <div>
          <div class="text-sm font-medium mb-2">标准答案</div>
          <n-input
            v-model:value="editState.answerContent"
            type="textarea"
            :autosize="{ minRows: 4, maxRows: 10 }"
            placeholder="请输入官方标准答复..."
          />
        </div>
      </template>
      <template v-else>
        <n-input
          v-model:value="editState.content"
          type="textarea"
          :autosize="{ minRows: 6, maxRows: 14 }"
          placeholder="请输入分段内容..."
        />
      </template>
      <template #footer>
        <n-space justify="end">
          <n-button @click="editState.show = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="submitting" @click="saveEdit">
            {{ t('common.save') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <FilePreviewModal
      v-model:show="filePreview.show"
      :file-url="filePreview.url"
      :file-name="filePreview.name"
    />
  </n-card>
</template>

<script lang="ts" setup>
  import { computed, h, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
  import { useRoute, useRouter } from 'vue-router'
  import type { DataTableColumns, UploadFileInfo } from 'naive-ui'
  import { NButton, useDialog } from 'naive-ui'
  import documentApi from '@/api/document'
  import { t } from '@/locales'
  import { useGlobSetting } from '@/hooks/setting'
  import { useUser } from '@/store/modules/user'
  import ExpandableText from './components/ExpandableText.vue'
  import QaSegmentList from './components/QaSegmentList.vue'
  import ParentChildSegmentList from './components/ParentChildSegmentList.vue'
  import FilePreviewModal from './components/FilePreviewModal.vue'
  import { createStatusColumn, isSegmentRebuilding, KbSegment } from './components/segment-status'

  const route = useRoute()
  const router = useRouter()
  const dialog = useDialog()
  const globSetting = useGlobSetting()
  const userStore = useUser()

  const curDocUuid = computed(() => (route.params.docUuid as string) || '')
  const curKbUuid = computed(() => (route.query.kbUuid as string) || curDoc.kbUuid || '')

  const curDoc = reactive<any>({
    uuid: '',
    kbUuid: '',
    title: '',
    brief: '',
    remark: '',
    segmentMode: 'text',
    embeddingStatus: 'NONE',
    graphicalStatus: 'NONE',
    wordCount: 0,
    sourceFileUuid: '',
    failReason: '',
  })

  const tableMaxHeight = ref(480)
  const segments = ref<KbSegment[]>([])
  const loading = ref(false)
  const segmentMode = ref<'text' | 'qa' | 'parent_child'>('text')
  const pagination = reactive({ page: 1, pageSize: 20, itemCount: 0 })
  const indexFailures = ref<any[]>([])
  const taskUnfinished = ref(false)
  const showRawContent = ref(false)

  const indexInProgress = computed(
    () =>
      curDoc.embeddingStatus === 'DOING' ||
      curDoc.graphicalStatus === 'DOING' ||
      taskUnfinished.value
  )

  const segmentModeLabel = computed(() => {
    if (segmentMode.value === 'qa') return 'QA 问答模式'
    if (segmentMode.value === 'parent_child') return '父子分段模式'
    return '通用文本分段'
  })

  function statusTagType(status?: string): 'success' | 'warning' | 'error' | 'default' {
    if (status === 'DONE') return 'success'
    if (status === 'DOING') return 'warning'
    if (status === 'FAIL') return 'error'
    return 'default'
  }

  function statusLabel(status?: string) {
    if (status === 'DONE') return '已完成'
    if (status === 'DOING') return '处理中'
    if (status === 'FAIL') return '失败'
    return '待处理'
  }

  let docTimer: ReturnType<typeof setTimeout> | null = null
  let listTimer: ReturnType<typeof setTimeout> | null = null

  function clearTimers() {
    if (docTimer) clearTimeout(docTimer)
    if (listTimer) clearTimeout(listTimer)
    docTimer = null
    listTimer = null
  }

  async function loadDocInfo(silent = false) {
    if (!curDocUuid.value) return
    try {
      const wasDoing = curDoc.embeddingStatus === 'DOING'
      const resp = await documentApi.info(curDocUuid.value)
      if (resp.success && resp.data) {
        Object.assign(curDoc, resp.data)
        if (wasDoing && curDoc.embeddingStatus !== 'DOING') {
          loadList(pagination.page, true)
        }
        if (segments.value.length === 0 && curDoc.segmentMode) {
          segmentMode.value = curDoc.segmentMode
        }
      }
      if (curDoc.embeddingStatus === 'FAIL' || curDoc.graphicalStatus === 'FAIL') {
        const [fResp, pResp] = await Promise.all([
          documentApi.indexFailures(curDocUuid.value),
          documentApi.indexProgress(curDocUuid.value),
        ])
        indexFailures.value = fResp.data || []
        taskUnfinished.value = !!pResp.data
      } else {
        indexFailures.value = []
        taskUnfinished.value = false
      }
    } catch (err: any) {
      if (!silent) window['$message'].error(err?.message || '加载文档失败')
    } finally {
      if (docTimer) clearTimeout(docTimer)
      if (indexInProgress.value) {
        docTimer = setTimeout(() => loadDocInfo(true), 3000)
      }
    }
  }

  async function loadList(page = 1, silent = false) {
    if (!curDocUuid.value) return
    if (!silent) loading.value = true
    try {
      const resp = await documentApi.listSegments(curDocUuid.value, page, pagination.pageSize)
      if (resp.success && resp.data) {
        segments.value = resp.data.records || []
        pagination.page = page
        pagination.itemCount = resp.data.total || 0
        if (segments.value.length > 0) {
          if (segments.value[0].questions) segmentMode.value = 'qa'
          else if (segments.value[0].children) segmentMode.value = 'parent_child'
          else segmentMode.value = 'text'
        }
      }
    } finally {
      loading.value = false
      if (listTimer) clearTimeout(listTimer)
      if (segments.value.some((s) => isSegmentRebuilding(s))) {
        listTimer = setTimeout(() => loadList(pagination.page, true), 3000)
      }
    }
  }

  // Edit / Add modal
  const editState = reactive<{
    show: boolean
    type: 'segment' | 'question' | 'child' | 'qaPair'
    id?: string
    docUuid: string
    answerSegmentId?: string
    parentSegmentId?: string
    content: string
    questions: string[]
    answerContent: string
    isNew: boolean
  }>({
    show: false,
    type: 'segment',
    docUuid: '',
    content: '',
    questions: [],
    answerContent: '',
    isNew: false,
  })
  const submitting = ref(false)

  const editModalTitle = computed(() => {
    if (editState.type === 'qaPair') return '编辑 QA 问答对'
    if (editState.type === 'question' && editState.isNew) return '新增 QA 问答对'
    if (editState.type === 'child') return editState.isNew ? '新增子块' : '编辑子块'
    return '编辑分段内容'
  })

  function openEdit(type: 'segment' | 'child', row: any) {
    Object.assign(editState, {
      show: true,
      type,
      id: row.id,
      docUuid: curDocUuid.value,
      parentSegmentId: row.parentSegmentId,
      content: row.content || '',
      questions: [],
      answerContent: '',
      isNew: false,
    })
  }

  function openAddQaPair() {
    Object.assign(editState, {
      show: true,
      type: 'question',
      id: undefined,
      docUuid: curDocUuid.value,
      answerSegmentId: undefined,
      content: '',
      questions: [''],
      answerContent: '',
      isNew: true,
    })
  }

  function openEditQaPair(row: KbSegment) {
    Object.assign(editState, {
      show: true,
      type: 'qaPair',
      id: row.id,
      docUuid: curDocUuid.value,
      answerSegmentId: row.id,
      content: '',
      questions: (row.questions || []).map((q) => q.content),
      answerContent: row.content || '',
      isNew: false,
    })
  }

  function openAddChild(parentSegmentId: string) {
    Object.assign(editState, {
      show: true,
      type: 'child',
      id: undefined,
      docUuid: curDocUuid.value,
      parentSegmentId,
      content: '',
      questions: [],
      answerContent: '',
      isNew: true,
    })
  }

  async function saveEdit() {
    const isQa = editState.type === 'qaPair' || (editState.type === 'question' && editState.isNew)
    const questions = [...new Set(editState.questions.map((q) => q.trim()).filter(Boolean))]
    if (isQa) {
      if (questions.length === 0 || !editState.answerContent.trim()) {
        window['$message'].warning('请至少填写一个问法与标准答案')
        return
      }
    } else if (!editState.content.trim()) {
      window['$message'].warning('内容不能为空')
      return
    }

    submitting.value = true
    try {
      if (editState.type === 'segment') {
        const resp = await documentApi.saveOrUpdateSegment({
          id: editState.id,
          docUuid: editState.docUuid,
          content: editState.content,
        })
        if (!resp.success) return
      } else if (editState.type === 'qaPair') {
        const resp = await documentApi.saveOrUpdateQaPair({
          docUuid: editState.docUuid,
          answerSegmentId: editState.answerSegmentId!,
          answerContent: editState.answerContent,
          questions,
        })
        if (!resp.success) return
      } else if (editState.type === 'question') {
        let answerSegId = editState.answerSegmentId
        for (const question of questions) {
          const resp = await documentApi.saveOrUpdateQuestion({
            docUuid: editState.docUuid,
            answerContent: answerSegId ? undefined : editState.answerContent,
            answerSegmentId: answerSegId,
            content: question,
          })
          if (!resp.success) return
          if (!answerSegId && resp.data?.answerSegmentId) {
            answerSegId = resp.data.answerSegmentId
          }
        }
      } else {
        const resp = await documentApi.saveOrUpdateChild({
          id: editState.id,
          docUuid: editState.docUuid,
          parentSegmentId: editState.parentSegmentId,
          content: editState.content,
        })
        if (!resp.success) return
      }
      window['$message'].success('已保存并触发向量化同步')
      editState.show = false
      loadList(pagination.page)
    } finally {
      submitting.value = false
    }
  }

  // QA Import & AI Generate
  const showQaImportModal = ref(false)
  const qaImportFileList = ref<UploadFileInfo[]>([])

  function openQaImportModal() {
    qaImportFileList.value = []
    showQaImportModal.value = true
  }

  function onQaImportBefore(data: { file: UploadFileInfo }) {
    if (!/\.(xlsx|xls|csv)$/i.test(data.file.name)) {
      window['$message'].error('仅支持 .xlsx / .xls / .csv 文件')
      return false
    }
    return true
  }

  function onQaImportFinish({ event }: { event?: ProgressEvent }) {
    try {
      const resp = JSON.parse((event?.target as XMLHttpRequest)?.responseText || '{}')
      if (resp.success) {
        window['$message'].success('QA 问答对导入成功')
        showQaImportModal.value = false
        qaImportFileList.value = []
        loadDocInfo()
        loadList(1)
      } else {
        window['$message'].error(resp.message || '导入失败')
      }
    } catch {
      window['$message'].error('导入响应解析失败')
    }
  }

  function onQaImportError() {
    window['$message'].error('上传失败')
  }

  async function downloadQaTemplate() {
    const blob = await documentApi.downloadQaImportTemplate()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'qa_import_template.csv'
    a.click()
    setTimeout(() => URL.revokeObjectURL(url), 500)
  }

  function confirmGenerateQa() {
    const run = async () => {
      const resp = await documentApi.autoGenerateQa(curDocUuid.value)
      if (resp.success) {
        window['$message'].success('已触发 AI 自动生成 QA 问答对')
        await loadDocInfo()
        await loadList(1)
      }
    }
    if (pagination.itemCount > 0) {
      dialog.warning({
        title: 'AI 重新生成 QA 问答对',
        content: '当前文档已有 QA 问答对，重新生成将清空既有问答对并按文档正文重新抽取，确定继续？',
        positiveText: t('common.confirm'),
        negativeText: t('common.cancel'),
        onPositiveClick: run,
      })
    } else {
      run()
    }
  }

  // Segment actions
  function confirmToggleStatus(seg: KbSegment, isEnabled: boolean) {
    dialog.warning({
      title: isEnabled ? '启用分段' : '停用分段',
      content: isEnabled
        ? '启用分段后将重新生成向量（如文档已图谱化将同步更新图谱），确定继续？'
        : '停用分段后将移除其检索向量，不再被客服召回，确定继续？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await documentApi.toggleSegmentStatus(seg.uuid, isEnabled)
        if (resp.success) {
          window['$message'].success(t('common.operationSuccess'))
          loadList(pagination.page)
        }
      },
    })
  }

  function confirmDelete(type: 'segment' | 'child', uuid: string) {
    dialog.warning({
      title: t('common.delete'),
      content: '删除后不可恢复，确定继续？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp =
          type === 'segment'
            ? await documentApi.deleteSegment(uuid)
            : await documentApi.deleteChild(uuid)
        if (resp.success) {
          window['$message'].success(t('common.deleteSuccess'))
          loadList(pagination.page)
        }
      },
    })
  }

  function confirmRepairVector(seg: KbSegment) {
    dialog.warning({
      title: '修复向量漂移',
      content: '检测到该分段缺少向量索引，确定立即重建该分段向量？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await documentApi.repairSegmentVector(seg.uuid)
        if (resp.success) {
          window['$message'].success('已提交分段向量修复任务')
          loadList(pagination.page)
        }
      },
    })
  }

  function confirmRegenerateChildren(seg: KbSegment) {
    dialog.warning({
      title: '重新切分子块',
      content: '将按当前父段文本重新切分所有子块并重建向量，确定继续？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await documentApi.regenerateChild({ id: seg.id, docUuid: curDocUuid.value })
        if (resp.success) {
          window['$message'].success('已提交子块重建任务')
          loadList(pagination.page)
        }
      },
    })
  }

  async function retryDocIndex() {
    const resp = await documentApi.retryIndex(curDocUuid.value)
    if (resp.success) {
      window['$message'].success('已重新入队索引任务')
      loadDocInfo()
    }
  }

  function confirmRebuild(indexType: 'embedding' | 'graphical') {
    dialog.warning({
      title: indexType === 'embedding' ? '重建文档向量' : '重建文档知识图谱',
      content:
        indexType === 'embedding'
          ? '按现有分段重新计算向量，不改动分段内容，确定继续？'
          : '重新调用图谱抽取模型构建该文档知识图谱，确定继续？',
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await documentApi.rebuild(curDocUuid.value, indexType)
        if (resp.success) {
          window['$message'].success(t('knowledgeBase.reindexSubmitted'))
          loadDocInfo()
        }
      },
    })
  }

  // Attachment preview & navigation
  const filePreview = reactive({ show: false, url: '', name: '' })
  async function openAttachment() {
    const resp = await documentApi.attachment(curDocUuid.value)
    if (resp.success && resp.data?.url) {
      filePreview.url = resp.data.url
      filePreview.name = resp.data.name || curDoc.title
      filePreview.show = true
    }
  }

  function goBackToDocs() {
    if (curKbUuid.value) {
      router.push({ name: 'KnowledgeBaseDetail', params: { kbUuid: curKbUuid.value } })
    } else {
      router.push({ name: 'KnowledgeBaseDocuments' })
    }
  }

  function goGraph() {
    router.push({
      name: 'KnowledgeBaseDocumentGraph',
      params: { docUuid: curDocUuid.value },
      query: { kbUuid: curKbUuid.value },
    })
  }

  const textColumns = computed<DataTableColumns<KbSegment>>(() => [
    {
      title: '#',
      key: 'position',
      width: 55,
      render: (row) => row.position + 1,
    },
    {
      title: '分段内容',
      key: 'content',
      render: (row) => h(ExpandableText, { text: row.content, lines: 3 }),
    },
    {
      title: '命中数',
      key: 'hitCount',
      width: 80,
    },
    {
      title: t('columns.wordCount'),
      key: 'wordCount',
      width: 80,
    },
    createStatusColumn({
      onRetry: (seg) => confirmToggleStatus(seg, true),
      onRepair: confirmRepairVector,
    }),
    {
      title: t('common.action'),
      key: 'actions',
      width: 155,
      render: (row) =>
        h('div', { class: 'flex items-center gap-2' }, [
          h(
            NButton,
            { text: true, type: 'primary', size: 'small', onClick: () => openEdit('segment', row) },
            { default: () => t('common.edit') }
          ),
          h(
            NButton,
            {
              text: true,
              type: 'primary',
              size: 'small',
              onClick: () => confirmToggleStatus(row, row.isEnabled === false),
            },
            { default: () => (row.isEnabled === false ? t('common.enable') : t('common.disable')) }
          ),
          h(
            NButton,
            {
              text: true,
              type: 'error',
              size: 'small',
              onClick: () => confirmDelete('segment', row.uuid),
            },
            { default: () => t('common.delete') }
          ),
        ]),
    },
  ])

  watch(
    curDocUuid,
    (uuid) => {
      clearTimers()
      if (uuid) {
        loadDocInfo()
        loadList(1)
      }
    },
    { immediate: true }
  )

  onMounted(() => {
    tableMaxHeight.value = Math.max(360, window.innerHeight - 360)
  })

  onUnmounted(clearTimers)
</script>
