<template>
  <n-card :bordered="false" class="proCard">
    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: KbInfoData) => row.uuid"
      ref="actionRef"
      :actionColumn="actionColumn"
      :scroll-x="1600"
    >
      <template #tableTitle>
        <n-button type="primary" @click="handleCreate">
          <template #icon>
            <n-icon>
              <PlusOutlined />
            </n-icon>
          </template>
          {{ t('knowledgeBase.createKb') }}
        </n-button>
      </template>
    </BasicTable>

    <n-modal
      v-model:show="showEditModal"
      :show-icon="false"
      preset="dialog"
      :title="editFormParams.uuid ? t('common.edit') : t('knowledgeBase.createKb')"
      class="min-w-[660px]"
    >
      <n-form
        :model="editFormParams"
        :rules="formRules"
        ref="formRef"
        label-placement="left"
        :label-width="155"
        class="py-3 max-h-[68vh] overflow-y-auto pr-2"
      >
        <n-form-item :label="t('common.title')" path="title">
          <n-input
            :placeholder="t('knowledgeBase.titlePlaceholder')"
            v-model:value="editFormParams.title"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.bizCategory')" path="bizCategory">
          <n-select
            :placeholder="t('knowledgeBase.bizCategoryPlaceholder')"
            :options="bizCategoryOpts"
            v-model:value="editFormParams.bizCategory"
          />
        </n-form-item>
        <n-form-item :label="t('common.description')" path="remark">
          <n-input
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            :placeholder="t('common.description')"
            v-model:value="editFormParams.remark"
          />
        </n-form-item>
        <n-form-item :label="t('common.isPublic')" path="isPublic">
          <n-switch v-model:value="editFormParams.isPublic" />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.isStrict')" path="isStrict">
          <n-switch v-model:value="editFormParams.isStrict" />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.ingestSplitStrategy')" path="ingestSplitStrategy">
          <n-select
            :placeholder="t('knowledgeBase.ingestSplitStrategy')"
            :options="splitStrategyOpts"
            v-model:value="editFormParams.ingestSplitStrategy"
          />
        </n-form-item>
        <n-form-item
          v-if="editFormParams.ingestSplitStrategy === 'custom'"
          :label="t('knowledgeBase.ingestCustomSeparator')"
          path="ingestCustomSeparator"
        >
          <n-select
            :placeholder="t('knowledgeBase.ingestCustomSeparatorPlaceholder')"
            :options="customSeparatorOpts"
            v-model:value="editFormParams.ingestCustomSeparator"
            filterable
            tag
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.ingestMaxSegmentSize')" path="ingestMaxSegmentSize">
          <n-input-number
            v-model:value="editFormParams.ingestMaxSegmentSize"
            :min="100"
            :max="10000"
            class="flex-grow"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.ingestMaxOverlapSize')" path="ingestMaxOverlapSize">
          <n-input-number
            v-model:value="editFormParams.ingestMaxOverlapSize"
            :min="0"
            class="flex-grow"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.ingestModelName')" path="ingestModelId">
          <n-select
            :placeholder="t('knowledgeBase.ingestModelNamePlaceholder')"
            :options="aiModelOpts"
            v-model:value="editFormParams.ingestModelId"
            filterable
            clearable
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.tokenEstimator')" path="ingestTokenEstimator">
          <n-select
            :placeholder="t('knowledgeBase.tokenEstimatorPlaceholder')"
            :options="tokenEstimatorOpts"
            v-model:value="editFormParams.ingestTokenEstimator"
            clearable
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.retrieveMaxResults')" path="retrieveMaxResults">
          <n-input-number
            v-model:value="editFormParams.retrieveMaxResults"
            :min="1"
            :max="20"
            class="flex-grow"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.retrieveMinScore')" path="retrieveMinScore">
          <n-input-number
            v-model:value="editFormParams.retrieveMinScore"
            :precision="2"
            :step="0.05"
            :min="0"
            :max="1"
            class="flex-grow"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.queryLlmTemperature')" path="queryLlmTemperature">
          <n-input-number
            v-model:value="editFormParams.queryLlmTemperature"
            :precision="1"
            :step="0.1"
            :min="0"
            :max="2"
            class="flex-grow"
          />
        </n-form-item>
        <n-form-item :label="t('knowledgeBase.querySystemMessage')" path="querySystemMessage">
          <n-input
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            :placeholder="t('knowledgeBase.querySystemMessage')"
            v-model:value="editFormParams.querySystemMessage"
          />
        </n-form-item>
      </n-form>
      <template #action>
        <n-space>
          <n-button @click="showEditModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="formBtnLoading" @click="confirmForm">
            {{ t('common.confirm') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, onMounted, reactive, ref } from 'vue'
  import { useRouter } from 'vue-router'
  import { PlusOutlined } from '@vicons/antd'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import api from '@/api/knowledgeBase'
  import csBotApi from '@/api/csBot'
  import { getColumns, KbInfoData } from './columns'
  import { type FormRules, useDialog } from 'naive-ui'
  import { t } from '@/locales'
  import { getKbBizCategoryOptions } from '@/utils/csConstants'

  const columns = getColumns()
  const bizCategoryOpts = getKbBizCategoryOptions()

  interface SelectOpt {
    label: string
    value: number
  }

  const showEditModal = ref(false)
  const formBtnLoading = ref(false)
  const defaultFormState = () => ({
    id: 0,
    uuid: '',
    title: '',
    remark: '',
    bizCategory: 'FAQ',
    isPublic: true,
    isStrict: true,
    ingestMaxOverlapSize: 64,
    ingestSplitStrategy: 'recursive',
    ingestMaxSegmentSize: 800,
    ingestCustomSeparator: '',
    ingestModelId: 0 as number | null,
    ingestTokenEstimator: 'openai',
    retrieveMaxResults: 5,
    retrieveMinScore: 0.55,
    queryLlmTemperature: 0.2,
    querySystemMessage: '',
  })

  const editFormParams = reactive(defaultFormState())

  const publicOpts = [
    { label: t('common.yes'), value: true },
    { label: t('common.no'), value: false },
  ]
  const tokenEstimatorOpts = [
    { label: 'OpenAI', value: 'openai' },
    { label: 'HuggingFace', value: 'huggingface' },
    { label: 'Qwen', value: 'qwen' },
  ]
  const splitStrategyOpts = [
    { label: t('knowledgeBase.splitStrategyRecursive'), value: 'recursive' },
    { label: t('knowledgeBase.splitStrategyParagraph'), value: 'paragraph' },
    { label: t('knowledgeBase.splitStrategyLine'), value: 'line' },
    { label: t('knowledgeBase.splitStrategySentence'), value: 'sentence' },
    { label: t('knowledgeBase.splitStrategyCustom'), value: 'custom' },
  ]
  const customSeparatorOpts = [
    { label: t('knowledgeBase.separatorParagraph'), value: '\n\n' },
    { label: t('knowledgeBase.separatorLine'), value: '\n' },
  ]
  const aiModelOpts = ref<SelectOpt[]>([])
  const dialog = useDialog()
  const router = useRouter()
  const formRef: any = ref(null)

  const formRules: FormRules = {
    title: {
      required: true,
      trigger: ['blur', 'input'],
      message: () => t('knowledgeBase.titlePlaceholder'),
    },
    bizCategory: {
      required: true,
      trigger: ['change'],
      message: () => t('knowledgeBase.bizCategoryPlaceholder'),
    },
  }

  const schemas: FormSchema[] = [
    {
      field: 'title',
      component: 'NInput',
      label: t('common.title'),
      componentProps: {
        placeholder: t('knowledgeBase.titlePlaceholder'),
      },
    },
    {
      field: 'bizCategory',
      component: 'NSelect',
      label: t('knowledgeBase.bizCategory'),
      componentProps: {
        placeholder: t('knowledgeBase.bizCategoryPlaceholder'),
        options: bizCategoryOpts,
        clearable: true,
      },
    },
    {
      field: 'ownerName',
      component: 'NInput',
      label: t('knowledgeBase.ownerName'),
      componentProps: {
        placeholder: t('knowledgeBase.ownerNamePlaceholder'),
      },
    },
    {
      field: 'isPublic',
      component: 'NSelect',
      label: t('common.isPublic'),
      componentProps: {
        options: publicOpts,
        clearable: true,
      },
    },
  ]

  const actionRef = ref()
  const actionColumn = reactive({
    width: 260,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: KbInfoData) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('knowledgeBase.manageDocs'),
            type: 'primary',
            onClick: handleDocuments.bind(null, record),
          },
          {
            label: t('common.edit'),
            onClick: handleEdit.bind(null, record),
          },
        ],
        dropDownActions: [
          { label: t('knowledgeBase.reindexEmbedding'), key: 'rebuild-embedding' },
          { label: t('knowledgeBase.reindexGraph'), key: 'rebuild-graph' },
          { label: t('common.delete'), key: 'delete' },
        ],
        select: (key: string) => {
          if (key === 'rebuild-embedding') {
            handleRebuild(record, 'embedding')
          } else if (key === 'rebuild-graph') {
            handleRebuild(record, 'graphical')
          } else if (key === 'delete') {
            dialog.warning({
              title: t('common.tip'),
              content: `${t('common.deleteConfirmPrefix')} ${record.title} ${t(
                'common.deleteConfirmSuffix'
              )}`,
              positiveText: t('common.positiveText'),
              negativeText: t('common.negativeText'),
              onPositiveClick: () => handleDelete(record),
            })
          }
        },
      })
    },
  })

  const [register, { getFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:4 xl:4 2xl:4' },
    labelWidth: 110,
    schemas,
  })

  const loadDataTable = async (res) => {
    const resp = await api.search({ ...getFieldsValue() }, res)
    return resp.data
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  function handleCreate() {
    Object.assign(editFormParams, defaultFormState())
    if (aiModelOpts.value.length > 0) {
      editFormParams.ingestModelId = aiModelOpts.value[0].value
    }
    showEditModal.value = true
  }

  function handleEdit(record: Recordable) {
    Object.assign(editFormParams, defaultFormState(), record, {
      bizCategory: record.bizCategory || 'FAQ',
      ingestModelId:
        record.ingestModelId && Number(record.ingestModelId) > 0
          ? Number(record.ingestModelId)
          : aiModelOpts.value[0]?.value || 0,
    })
    showEditModal.value = true
  }

  function confirmForm(e: MouseEvent) {
    e.preventDefault()
    formRef.value.validate(async (errors: any) => {
      if (errors) {
        window['$message'].error(t('common.fillCompleteInfo'))
        return
      }
      formBtnLoading.value = true
      try {
        const payload: Record<string, any> = {
          ...editFormParams,
          id: editFormParams.id > 0 ? editFormParams.id : undefined,
          uuid: editFormParams.uuid || undefined,
          ingestModelId: editFormParams.ingestModelId || aiModelOpts.value[0]?.value || 0,
        }
        const resp = await api.saveOrUpdate(payload)
        if (resp.success) {
          window['$message'].success(
            editFormParams.uuid ? t('common.editSuccess') : t('common.createSuccess')
          )
          showEditModal.value = false
          reloadTable()
        }
      } finally {
        formBtnLoading.value = false
      }
    })
  }

  function handleDocuments(record: KbInfoData) {
    router.push({
      name: 'KnowledgeBaseDetail',
      params: { kbUuid: record.uuid },
      query: { title: record.title },
    })
  }

  async function handleRebuild(record: KbInfoData, indexType: 'embedding' | 'graphical') {
    const resp = await api.rebuild(record.uuid, indexType)
    if (resp.success) {
      window['$message'].success(`${record.title}: ${t('knowledgeBase.reindexSubmitted')}`)
    }
  }

  async function handleDelete(record: KbInfoData) {
    const resp = await api.deleteOne(record.uuid)
    if (resp.success) {
      window['$message'].info(t('common.deleteSuccess'))
      reloadTable()
    }
  }

  function handleSubmit(_values: Recordable) {
    reloadTable()
  }

  function handleReset(_values: Recordable) {
    setTimeout(() => reloadTable())
  }

  onMounted(async () => {
    try {
      const resp = await csBotApi.listSelectableModels('chat', true)
      if (resp.success && Array.isArray(resp.data)) {
        aiModelOpts.value = resp.data.map((item: any) => ({
          label: `${item.title || item.name} (${item.platform})`,
          value: item.id,
        }))
      }
    } catch {
      // ignore
    }
  })
</script>
