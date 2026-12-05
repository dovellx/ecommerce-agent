<template>
  <n-card :bordered="false" class="proCard">
    <div
      v-if="curKbInfo"
      class="flex flex-wrap items-center justify-between gap-3 mb-4 pb-3 border-b border-gray-200"
    >
      <div class="flex items-center gap-3">
        <n-button size="small" quaternary @click="router.push({ name: 'KnowledgeBaseList' })">
          ← {{ t('common.back') }}
        </n-button>
        <span class="text-base font-semibold">{{ curKbInfo.title }}</span>
        <n-tag
          size="small"
          :type="getKbBizCategoryTagType(curKbInfo.bizCategory)"
          :bordered="false"
        >
          {{ getKbBizCategoryLabel(curKbInfo.bizCategory) }}
        </n-tag>
        <span class="text-xs text-gray-500">
          文档 {{ curKbInfo.itemCount || 0 }} · 向量 {{ curKbInfo.embeddingCount || 0 }}
        </span>
      </div>
      <n-space>
        <n-button size="small" secondary @click="triggerKbRebuild('embedding')">
          {{ t('knowledgeBase.reindexEmbedding') }}
        </n-button>
        <n-button size="small" secondary @click="triggerKbRebuild('graphical')">
          {{ t('knowledgeBase.reindexGraph') }}
        </n-button>
      </n-space>
    </div>

    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: KbDocData) => row.uuid"
      ref="actionRef"
      :actionColumn="actionColumn"
      @update:checked-row-keys="onCheckedRow"
      :scroll-x="1400"
    >
      <template #tableTitle>
        <n-space>
          <n-button type="primary" :disabled="!activeKbUuid" @click="openUploadModal('text')">
            {{ t('knowledgeBase.uploadDoc') }}
          </n-button>
          <n-button
            type="success"
            secondary
            :disabled="!activeKbUuid"
            @click="openUploadModal('qa')"
          >
            {{ t('knowledgeBase.importQa') }}
          </n-button>
          <n-button :disabled="!activeKbUuid" @click="openNewDocModal">
            {{ t('knowledgeBase.newDoc') }}
          </n-button>
          <n-button size="small" quaternary @click="downloadQaTemplate">
            {{ t('knowledgeBase.downloadQaTemplate') }}
          </n-button>
          <n-button
            v-if="checkedDocUuids.length > 0"
            type="info"
            secondary
            @click="showBatchIndexModal = true"
          >
            {{ t('knowledgeBase.batchIndex') }} ({{ checkedDocUuids.length }})
          </n-button>
          <n-button
            v-if="checkedDocUuids.length > 0"
            type="error"
            secondary
            @click="confirmBatchDelete"
          >
            {{ t('knowledgeBase.batchDelete') }} ({{ checkedDocUuids.length }})
          </n-button>
        </n-space>
      </template>
    </BasicTable>

    <!-- Upload Documents / QA Excel & CSV Modal -->
    <n-modal
      v-model:show="showUploadModal"
      preset="card"
      :title="uploadMode === 'qa' ? t('knowledgeBase.uploadQaFile') : t('knowledgeBase.uploadDoc')"
      style="width: 680px"
    >
      <n-space vertical :size="14">
        <n-form-item label="分段模式" label-placement="left" :label-width="96">
          <n-select
            v-model:value="uploadMode"
            :options="segmentModeOptions"
            :disabled="uploadSubmitting"
          />
        </n-form-item>
        <n-form-item
          v-if="uploadMode === 'parent_child'"
          label="子块最大Token"
          label-placement="left"
          :label-width="96"
        >
          <n-input-number v-model:value="uploadChildMaxChunkSize" :min="50" :max="4000" />
        </n-form-item>
        <n-alert v-if="uploadMode === 'qa'" type="info" :show-icon="true">
          <div class="text-xs leading-relaxed">
            <div>
              支持上传 Dify 标准格式 <b>.xlsx / .xls / .csv</b> 文件（首行表头为
              <code>question,answer</code>，每行一对问答；相同答案会自动合并为多问法 QA 对），
              也可上传普通文档并在文档详情中一键触发 AI 自动生成 QA。
            </div>
            <div class="mt-2">
              <n-button size="tiny" type="primary" ghost @click="downloadQaTemplate">
                {{ t('knowledgeBase.downloadQaTemplate') }}
              </n-button>
            </div>
          </div>
        </n-alert>
        <n-upload
          ref="uploadRef"
          v-model:file-list="uploadFileList"
          multiple
          directory-dnd
          :action="uploadActionUrl"
          :default-upload="false"
          :max="20"
          :headers="uploadHeaders"
          @finish="onUploadFinish"
          @error="onUploadError"
        >
          <n-upload-dragger>
            <div class="text-base font-medium mb-1">点击或拖拽文件到此区域上传</div>
            <div class="text-xs text-gray-500">
              <template v-if="uploadMode === 'qa'">
                支持 .xlsx / .xls / .csv（QA 表格）或常规文本/PDF/Word/Markdown 文档
              </template>
              <template v-else>
                支持 .txt / .pdf / .doc / .docx / .ppt / .pptx / .xls / .xlsx / .md / .html
              </template>
            </div>
          </n-upload-dragger>
        </n-upload>
        <n-alert v-if="uploadFailures.length > 0" type="warning">
          <div v-for="(item, idx) in uploadFailures" :key="idx" class="text-xs">
            {{ item.name }}：{{ item.reason }}
          </div>
        </n-alert>
      </n-space>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showUploadModal = false">{{ t('common.cancel') }}</n-button>
          <n-button
            type="primary"
            :disabled="uploadFileList.length === 0"
            :loading="uploadSubmitting"
            @click="submitUpload"
          >
            开始上传并索引
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- Create / Edit Document Full Content Modal -->
    <n-modal
      v-model:show="showDocModal"
      preset="card"
      :title="docForm.id ? '编辑文档正文与分段配置' : t('knowledgeBase.newDoc')"
      style="width: 760px"
    >
      <n-form
        ref="docFormRef"
        :model="docForm"
        :rules="docFormRules"
        label-placement="left"
        :label-width="110"
      >
        <n-form-item :label="t('columns.title')" path="title">
          <n-input v-model:value="docForm.title" maxlength="250" show-count />
        </n-form-item>
        <n-form-item :label="t('common.description')" path="brief">
          <n-input
            v-model:value="docForm.brief"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 3 }"
            maxlength="250"
            show-count
          />
        </n-form-item>
        <n-form-item label="分段模式" path="segmentMode">
          <n-select v-model:value="docForm.segmentMode" :options="segmentModeOptions" />
        </n-form-item>
        <n-form-item v-if="docForm.segmentMode === 'parent_child'" label="子块最大Token">
          <n-input-number v-model:value="docForm.childMaxChunkSize" :min="50" :max="4000" />
        </n-form-item>
        <n-form-item label="文档正文" path="remark">
          <n-input
            v-model:value="docForm.remark"
            type="textarea"
            :autosize="{ minRows: 6, maxRows: 14 }"
            placeholder="输入政策规范、商品说明或 FAQ 原始资料正文..."
          />
        </n-form-item>
        <n-form-item v-if="docForm.segmentMode === 'qa'" label="AI 自动生成 QA">
          <n-checkbox v-model:checked="docForm.autoGenerateQa">
            保存后自动调用模型从正文提取 QA 问答对并向量化
          </n-checkbox>
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showDocModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="docSubmitting" @click="confirmDocForm">
            {{ t('common.save') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- Batch Index Modal -->
    <n-modal
      v-model:show="showBatchIndexModal"
      preset="dialog"
      :title="t('knowledgeBase.batchIndex')"
    >
      <div class="py-3">
        <div class="mb-2 text-sm text-gray-600">
          为已选中的 {{ checkedDocUuids.length }} 篇文档选择索引维度：
        </div>
        <n-checkbox-group v-model:value="batchIndexTypes">
          <n-space>
            <n-checkbox value="embedding" label="向量化 (Embedding)" />
            <n-checkbox value="graphical" label="知识图谱抽取 (Graphical)" />
          </n-space>
        </n-checkbox-group>
      </div>
      <template #action>
        <n-space>
          <n-button @click="showBatchIndexModal = false">{{ t('common.cancel') }}</n-button>
          <n-button
            type="primary"
            :disabled="batchIndexTypes.length === 0"
            :loading="batchIndexing"
            @click="confirmBatchIndex"
          >
            {{ t('common.confirm') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- Index Failures Modal -->
    <n-modal
      v-model:show="showFailureModal"
      preset="card"
      :title="t('knowledgeBase.viewFailures')"
      style="width: 600px"
    >
      <n-empty v-if="currentFailures.length === 0" description="暂无失败详情" />
      <n-space v-else vertical>
        <n-alert
          v-for="(item, idx) in currentFailures"
          :key="idx"
          type="error"
          :title="item.taskType === 'graphical' ? '图谱抽取失败' : '向量化失败'"
        >
          {{ item.userMsg || item.failReason }}
        </n-alert>
      </n-space>
    </n-modal>

    <FilePreviewModal
      v-model:show="filePreview.show"
      :file-url="filePreview.url"
      :file-name="filePreview.name"
    />
  </n-card>
</template>

<script lang="ts" setup>
  import { computed, h, onMounted, reactive, ref, watch } from 'vue'
  import { useRoute, useRouter } from 'vue-router'
  import { BasicTable, TableAction } from '@/components/Table'
  import type { BasicColumn } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import documentApi from '@/api/document'
  import kbApi from '@/api/knowledgeBase'
  import { NSwitch, NTag, useDialog } from 'naive-ui'
  import type { FormRules, UploadFileInfo, UploadInst } from 'naive-ui'
  import { t } from '@/locales'
  import { useGlobSetting } from '@/hooks/setting'
  import { useUser } from '@/store/modules/user'
  import { getKbBizCategoryLabel, getKbBizCategoryTagType } from '@/utils/csConstants'
  import FilePreviewModal from './components/FilePreviewModal.vue'

  interface KbDocData {
    id: number
    uuid: string
    kbUuid: string
    title: string
    kbTitle: string
    brief: string
    remark?: string
    segmentMode: string
    embeddingStatus: string
    graphicalStatus: string
    isEnabled?: boolean
    sourceFileUuid?: string
    wordCount: number
    updateTime: string
  }

  interface SelectOpt {
    label: string
    value: string
  }

  const route = useRoute()
  const router = useRouter()
  const dialog = useDialog()
  const globSetting = useGlobSetting()
  const userStore = useUser()

  const routeKbUuid = computed(
    () => (route.params.kbUuid as string) || (route.query.kbUuid as string) || ''
  )
  const initialKbTitle = (route.query.title as string) || ''

  const curKbInfo = ref<any>(null)
  const actionRef = ref()
  const checkedDocUuids = ref<string[]>([])

  const kbLabelByUuid = new Map<string, string>()
  const kbSelectProps = reactive({
    placeholder: t('knowledgeBase.kbSelectPlaceholder'),
    options: [] as SelectOpt[],
    filterable: true,
    remote: true,
    clearable: true,
    loading: false,
    onSearch: (query: string) => searchKbOptions(query),
  })

  const schemas: FormSchema[] = [
    {
      field: 'kbUuid',
      component: 'NSelect',
      label: t('knowledgeBase.kbSelectLabel'),
      defaultValue: routeKbUuid.value || undefined,
      componentProps: kbSelectProps,
    },
    {
      field: 'keyword',
      component: 'NInput',
      label: t('common.title'),
      componentProps: {
        placeholder: t('knowledgeBase.documentKeywordPlaceholder'),
      },
    },
  ]

  const [register, { getFieldsValue, setFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:3 xl:4 2xl:4' },
    labelWidth: 96,
    schemas,
  })

  const activeKbUuid = computed(() => {
    const fieldKb = getFieldsValue?.()?.kbUuid
    return fieldKb || routeKbUuid.value || ''
  })

  const segmentModeOptions = [
    { label: '通用分段 (text)', value: 'text' },
    { label: '问答对模式 (qa)', value: 'qa' },
    { label: '父子分段 (parent_child)', value: 'parent_child' },
  ]

  const segmentModeLabels: Record<string, string> = {
    text: t('columns.segmentModeText'),
    qa: t('columns.segmentModeQa'),
    parent_child: t('columns.segmentModeParentChild'),
  }

  function statusTagType(status?: string): 'success' | 'warning' | 'error' | 'default' {
    if (status === 'DONE') return 'success'
    if (status === 'DOING') return 'warning'
    if (status === 'FAIL') return 'error'
    return 'default'
  }

  function statusLabel(status?: string) {
    if (status === 'DONE') return t('columns.embeddingStatusDone')
    if (status === 'DOING') return t('columns.embeddingStatusDoing')
    if (status === 'FAIL') return t('columns.embeddingStatusFail')
    return t('columns.embeddingStatusNone')
  }

  const columns: BasicColumn<KbDocData>[] = [
    {
      type: 'selection',
      key: 'selection',
      width: 48,
    },
    {
      title: t('columns.title'),
      key: 'title',
      width: 240,
      ellipsis: true,
    },
    {
      title: t('columns.kbTitle'),
      key: 'kbTitle',
      width: 170,
      ellipsis: true,
    },
    {
      title: t('columns.segmentMode'),
      key: 'segmentMode',
      width: 95,
      render(row) {
        return h(
          NTag,
          {
            size: 'small',
            type: row.segmentMode === 'qa' ? 'success' : 'info',
            bordered: false,
          },
          { default: () => segmentModeLabels[row.segmentMode] || row.segmentMode }
        )
      },
    },
    {
      title: t('columns.embeddingStatus'),
      key: 'embeddingStatus',
      width: 110,
      render(row) {
        return h(
          NTag,
          {
            size: 'small',
            type: statusTagType(row.embeddingStatus),
            style: row.embeddingStatus === 'FAIL' ? 'cursor:pointer' : undefined,
            onClick: row.embeddingStatus === 'FAIL' ? () => openFailures(row) : undefined,
          },
          { default: () => statusLabel(row.embeddingStatus) }
        )
      },
    },
    {
      title: '图谱状态',
      key: 'graphicalStatus',
      width: 100,
      render(row) {
        return h(
          NTag,
          {
            size: 'small',
            type: statusTagType(row.graphicalStatus),
            style: row.graphicalStatus === 'FAIL' ? 'cursor:pointer' : undefined,
            onClick: row.graphicalStatus === 'FAIL' ? () => openFailures(row) : undefined,
          },
          {
            default: () =>
              row.graphicalStatus === 'DONE' ? '已图谱化' : statusLabel(row.graphicalStatus),
          }
        )
      },
    },
    {
      title: t('common.isEnable'),
      key: 'isEnabled',
      width: 85,
      render(row) {
        return h(NSwitch, {
          size: 'small',
          value: row.isEnabled !== false,
          onUpdateValue: (val: boolean) => handleToggleStatus(row, val),
        })
      },
    },
    {
      title: t('columns.wordCount'),
      key: 'wordCount',
      width: 85,
    },
    {
      title: t('columns.updateTime'),
      key: 'updateTime',
      width: 165,
    },
  ]

  const actionColumn = reactive({
    width: 260,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: KbDocData) {
      const drops: any[] = [
        { label: '编辑正文与配置', key: 'edit' },
        { label: t('knowledgeBase.reindexEmbedding'), key: 'rebuild-embedding' },
        { label: t('knowledgeBase.reindexGraph'), key: 'rebuild-graph' },
      ]
      if (record.segmentMode === 'qa') {
        drops.unshift({ label: t('knowledgeBase.autoGenerateQa'), key: 'auto-qa' })
      }
      if (record.embeddingStatus === 'FAIL' || record.graphicalStatus === 'FAIL') {
        drops.unshift({ label: t('knowledgeBase.retryIndex'), key: 'retry' })
      }
      if (record.sourceFileUuid) {
        drops.push({ label: t('knowledgeBase.viewAttachment'), key: 'attachment' })
      }
      drops.push({ label: t('common.delete'), key: 'delete' })

      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('knowledgeBase.documentDetail'),
            type: 'primary',
            onClick: () => goDocDetail(record),
          },
          {
            label: t('knowledgeBase.documentGraph'),
            onClick: () => goDocGraph(record),
          },
        ],
        dropDownActions: drops,
        select: (key: string) => {
          if (key === 'edit') openEditDocModal(record)
          else if (key === 'auto-qa') triggerAutoQa(record)
          else if (key === 'retry') triggerRetry(record)
          else if (key === 'rebuild-embedding') triggerDocRebuild(record, 'embedding')
          else if (key === 'rebuild-graph') triggerDocRebuild(record, 'graphical')
          else if (key === 'attachment') openAttachment(record)
          else if (key === 'delete') confirmDeleteDoc(record)
        },
      })
    },
  })

  const loadDataTable = async (res) => {
    const values = getFieldsValue()
    const kbUuid = values.kbUuid || routeKbUuid.value || ''
    const resp = await documentApi.search(kbUuid, values.keyword || '', res)
    return resp.data
  }

  function onCheckedRow(keys: string[]) {
    checkedDocUuids.value = keys
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  async function loadKbInfo(kbUuid: string) {
    if (!kbUuid) {
      curKbInfo.value = null
      return
    }
    const resp = await kbApi.getInfo(kbUuid)
    if (resp.success && resp.data) {
      curKbInfo.value = resp.data
      kbLabelByUuid.set(kbUuid, resp.data.title)
    }
  }

  async function searchKbOptions(query: string) {
    kbSelectProps.loading = true
    try {
      const { data: resp } = await kbApi.search({ title: query }, { current: 1, size: 100 })
      const list: SelectOpt[] = (resp?.records || []).map((item: any) => ({
        label: item.title,
        value: item.uuid,
      }))
      list.forEach((opt) => kbLabelByUuid.set(opt.value, opt.label))
      const selected = activeKbUuid.value
      if (selected && !list.some((opt) => opt.value === selected) && kbLabelByUuid.has(selected)) {
        list.unshift({ label: kbLabelByUuid.get(selected)!, value: selected })
      }
      kbSelectProps.options.splice(0, kbSelectProps.options.length, ...list)
    } finally {
      kbSelectProps.loading = false
    }
  }

  // Navigation
  function goDocDetail(record: KbDocData) {
    router.push({
      name: 'KnowledgeBaseDocumentDetail',
      params: { docUuid: record.uuid },
      query: { kbUuid: record.kbUuid || activeKbUuid.value },
    })
  }

  function goDocGraph(record: KbDocData) {
    router.push({
      name: 'KnowledgeBaseDocumentGraph',
      params: { docUuid: record.uuid },
      query: { kbUuid: record.kbUuid || activeKbUuid.value },
    })
  }

  // Upload documents / QA files
  const showUploadModal = ref(false)
  const uploadMode = ref<'text' | 'qa' | 'parent_child'>('text')
  const uploadChildMaxChunkSize = ref(200)
  const uploadRef = ref<UploadInst | null>(null)
  const uploadFileList = ref<UploadFileInfo[]>([])
  const uploadSubmitting = ref(false)
  const uploadFailures = ref<{ name: string; reason: string }[]>([])

  const uploadHeaders = computed(() => ({
    Authorization: userStore.getToken,
  }))

  const uploadActionUrl = computed(() => {
    let url = `${globSetting.apiUrl}/admin/kb/upload/${activeKbUuid.value}?segmentMode=${uploadMode.value}`
    if (uploadMode.value === 'parent_child' && uploadChildMaxChunkSize.value) {
      url += `&childMaxChunkSize=${uploadChildMaxChunkSize.value}`
    }
    return url
  })

  function openUploadModal(mode: 'text' | 'qa' | 'parent_child') {
    if (!activeKbUuid.value) {
      window['$message'].warning('请先选择一个知识库')
      return
    }
    uploadMode.value = mode
    uploadFileList.value = []
    uploadFailures.value = []
    uploadSubmitting.value = false
    showUploadModal.value = true
  }

  function submitUpload() {
    if (uploadSubmitting.value || uploadFileList.value.length === 0) return
    uploadFailures.value = []
    uploadSubmitting.value = true
    uploadRef.value?.submit()
    waitUploadDone()
  }

  function waitUploadDone() {
    setTimeout(() => {
      const busy = uploadFileList.value.some(
        (f) => f.status === 'pending' || f.status === 'uploading'
      )
      if (busy) {
        waitUploadDone()
        return
      }
      uploadSubmitting.value = false
      reloadTable()
      if (activeKbUuid.value) loadKbInfo(activeKbUuid.value)
      if (uploadFailures.value.length === 0) {
        showUploadModal.value = false
      }
    }, 600)
  }

  function onUploadFinish({ file, event }: { file: UploadFileInfo; event?: ProgressEvent }) {
    try {
      const resp = JSON.parse((event?.target as XMLHttpRequest)?.response || '{}')
      if (resp.success) {
        window['$message'].success(`${file.name} 上传成功`)
      } else {
        uploadFailures.value.push({ name: file.name, reason: resp.message || '上传失败' })
      }
    } catch {
      uploadFailures.value.push({ name: file.name, reason: '响应解析失败' })
    }
    return file
  }

  function onUploadError({ file }: { file: UploadFileInfo }) {
    uploadFailures.value.push({ name: file.name, reason: '网络或服务器异常' })
  }

  async function downloadQaTemplate() {
    try {
      const blob = await documentApi.downloadQaImportTemplate()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = 'qa_import_template.csv'
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 500)
    } catch (err: any) {
      window['$message'].error(err?.message || '模板下载失败')
    }
  }

  // Create / Edit Document Full Content
  const showDocModal = ref(false)
  const docSubmitting = ref(false)
  const docFormRef: any = ref(null)
  const docForm = reactive({
    id: 0,
    uuid: '',
    kbUuid: '',
    title: '',
    brief: '',
    remark: '',
    segmentMode: 'text',
    childMaxChunkSize: 200,
    autoGenerateQa: false,
  })
  const docFormRules: FormRules = {
    title: { required: true, trigger: ['blur', 'input'], message: '请输入文档标题' },
  }

  function openNewDocModal() {
    Object.assign(docForm, {
      id: 0,
      uuid: '',
      kbUuid: activeKbUuid.value,
      title: '',
      brief: '',
      remark: '',
      segmentMode: 'text',
      childMaxChunkSize: 200,
      autoGenerateQa: false,
    })
    showDocModal.value = true
  }

  async function openEditDocModal(record: KbDocData) {
    const resp = await documentApi.info(record.uuid)
    const detail = resp.data || record
    Object.assign(docForm, {
      id: detail.id,
      uuid: detail.uuid,
      kbUuid: detail.kbUuid || activeKbUuid.value,
      title: detail.title || '',
      brief: detail.brief || '',
      remark: detail.remark || '',
      segmentMode: detail.segmentMode || 'text',
      childMaxChunkSize: detail.childMaxChunkSize || 200,
      autoGenerateQa: false,
    })
    showDocModal.value = true
  }

  function confirmDocForm() {
    docFormRef.value.validate(async (errors: any) => {
      if (errors) return
      docSubmitting.value = true
      try {
        const resp = await documentApi.saveOrUpdate({
          id: docForm.id > 0 ? docForm.id : undefined,
          uuid: docForm.uuid || undefined,
          kbUuid: docForm.kbUuid || activeKbUuid.value,
          title: docForm.title,
          brief: docForm.brief,
          remark: docForm.remark,
          segmentMode: docForm.segmentMode,
          childMaxChunkSize:
            docForm.segmentMode === 'parent_child' ? docForm.childMaxChunkSize : undefined,
          autoGenerateQa: docForm.segmentMode === 'qa' ? docForm.autoGenerateQa : undefined,
        })
        if (resp.success) {
          window['$message'].success(t('common.operationSuccess'))
          showDocModal.value = false
          reloadTable()
          if (activeKbUuid.value) loadKbInfo(activeKbUuid.value)
        }
      } finally {
        docSubmitting.value = false
      }
    })
  }

  // Batch index & delete
  const showBatchIndexModal = ref(false)
  const batchIndexTypes = ref<string[]>(['embedding'])
  const batchIndexing = ref(false)

  async function confirmBatchIndex() {
    batchIndexing.value = true
    try {
      const resp = await kbApi.indexItems(checkedDocUuids.value, batchIndexTypes.value)
      if (resp.success) {
        window['$message'].success('批量索引任务已提交')
        showBatchIndexModal.value = false
        checkedDocUuids.value = []
        reloadTable()
      }
    } finally {
      batchIndexing.value = false
    }
  }

  function confirmBatchDelete() {
    dialog.warning({
      title: t('common.tip'),
      content: `确定要删除选中的 ${checkedDocUuids.value.length} 篇文档吗？`,
      positiveText: t('common.confirm'),
      negativeText: t('common.cancel'),
      onPositiveClick: async () => {
        const resp = await documentApi.deleteBatch(checkedDocUuids.value)
        if (resp.success) {
          window['$message'].success(t('common.deleteSuccess'))
          checkedDocUuids.value = []
          reloadTable()
        }
      },
    })
  }

  // Row operations
  async function handleToggleStatus(row: KbDocData, isEnabled: boolean) {
    const resp = await documentApi.toggleStatus(row.uuid, isEnabled)
    if (resp.success) {
      window['$message'].success(t('common.updateSuccess'))
      reloadTable()
    }
  }

  async function triggerAutoQa(row: KbDocData) {
    const resp = await documentApi.autoGenerateQa(row.uuid)
    if (resp.success) {
      window['$message'].success('已触发 AI 自动生成 QA 问答对任务')
      reloadTable()
    }
  }

  async function triggerRetry(row: KbDocData) {
    const resp = await documentApi.retryIndex(row.uuid)
    if (resp.success) {
      window['$message'].success('已提交重试索引任务')
      reloadTable()
    }
  }

  async function triggerDocRebuild(row: KbDocData, indexType: 'embedding' | 'graphical') {
    const resp = await documentApi.rebuild(row.uuid, indexType)
    if (resp.success) {
      window['$message'].success(t('knowledgeBase.reindexSubmitted'))
      reloadTable()
    }
  }

  async function triggerKbRebuild(indexType: 'embedding' | 'graphical') {
    if (!activeKbUuid.value) return
    const resp = await kbApi.rebuild(activeKbUuid.value, indexType)
    if (resp.success) {
      window['$message'].success(t('knowledgeBase.reindexSubmitted'))
      reloadTable()
    }
  }

  function confirmDeleteDoc(row: KbDocData) {
    dialog.warning({
      title: t('common.tip'),
      content: `${t('common.deleteConfirmPrefix')} ${row.title} ${t('common.deleteConfirmSuffix')}`,
      positiveText: t('common.positiveText'),
      negativeText: t('common.negativeText'),
      onPositiveClick: async () => {
        const resp = await documentApi.deleteOne(row.uuid)
        if (resp.success) {
          window['$message'].success(t('common.deleteSuccess'))
          reloadTable()
        }
      },
    })
  }

  // Failures & Attachment preview
  const showFailureModal = ref(false)
  const currentFailures = ref<any[]>([])
  async function openFailures(row: KbDocData) {
    const resp = await documentApi.indexFailures(row.uuid)
    currentFailures.value = resp.data || []
    showFailureModal.value = true
  }

  const filePreview = reactive({ show: false, url: '', name: '' })
  async function openAttachment(row: KbDocData) {
    const resp = await documentApi.attachment(row.uuid)
    if (resp.success && resp.data?.url) {
      filePreview.url = resp.data.url
      filePreview.name = resp.data.name || row.title
      filePreview.show = true
    } else {
      window['$message'].warning('该文档无关联原文件')
    }
  }

  function handleSubmit() {
    if (activeKbUuid.value) loadKbInfo(activeKbUuid.value)
    else curKbInfo.value = null
    reloadTable()
  }

  function handleReset() {
    curKbInfo.value = null
    setTimeout(() => reloadTable())
  }

  watch(routeKbUuid, (val) => {
    if (val) {
      setFieldsValue({ kbUuid: val })
      loadKbInfo(val)
      reloadTable()
    }
  })

  onMounted(() => {
    if (routeKbUuid.value && initialKbTitle) {
      kbLabelByUuid.set(routeKbUuid.value, initialKbTitle)
      kbSelectProps.options.push({ label: initialKbTitle, value: routeKbUuid.value })
    }
    searchKbOptions('')
    if (routeKbUuid.value) {
      loadKbInfo(routeKbUuid.value)
    }
  })
</script>
