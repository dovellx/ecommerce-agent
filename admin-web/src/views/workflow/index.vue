<template>
  <n-card :bordered="false" class="proCard">
    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: Data) => row.uuid"
      ref="actionRef"
      :actionColumn="actionColumn"
      :scroll-x="1300"
    >
      <template #tableTitle>
        <n-button type="primary" @click="handleCreate">
          <template #icon>
            <n-icon>
              <PlusOutlined />
            </n-icon>
          </template>
          {{ t('workflow.createWorkflow') }}
        </n-button>
      </template>
    </BasicTable>

    <n-modal
      v-model:show="showEditModal"
      :show-icon="false"
      preset="dialog"
      :title="editFormParams.uuid ? t('common.edit') : t('workflow.createWorkflow')"
    >
      <n-form
        :model="editFormParams"
        :rules="formRules"
        ref="formRef"
        label-placement="left"
        :label-width="100"
        class="py-4"
      >
        <n-form-item :label="t('common.title')" path="title">
          <n-input :placeholder="t('common.title')" v-model:value="editFormParams.title" />
        </n-form-item>
        <n-form-item :label="t('common.isPublic')" path="isPublic">
          <n-switch v-model:value="editFormParams.isPublic" />
        </n-form-item>
        <n-form-item :label="t('common.description')" path="remark">
          <n-input
            type="textarea"
            :autosize="{ minRows: 3, maxRows: 8 }"
            :placeholder="t('common.description')"
            v-model:value="editFormParams.remark"
          />
        </n-form-item>
      </n-form>
      <template #action>
        <n-space>
          <n-button @click="showEditModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="formBtnLoading" @click="confirmEditForm">
            {{ t('common.confirm') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, reactive, ref } from 'vue'
  import { useRouter } from 'vue-router'
  import { PlusOutlined } from '@vicons/antd'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import workflowApi from '@/api/workflow'
  import { getColumns, Data } from './columns'
  import { type FormRules, useDialog } from 'naive-ui'
  import { t } from '@/locales'

  const router = useRouter()
  const columns = getColumns()
  const dialog = useDialog()
  const formRef: any = ref(null)
  const actionRef = ref()
  const showEditModal = ref(false)
  const formBtnLoading = ref(false)

  const formRules: FormRules = {
    title: {
      required: true,
      trigger: ['blur', 'input'],
      message: () => t('common.title'),
    },
  }

  const schemas: FormSchema[] = [
    {
      field: 'title',
      component: 'NInput',
      label: t('common.title'),
      componentProps: {
        placeholder: t('common.title'),
      },
    },
    {
      field: 'isPublic',
      component: 'NSelect',
      label: t('common.isPublic'),
      componentProps: {
        clearable: true,
        options: [
          { label: t('common.yes'), value: true },
          { label: t('common.no'), value: false },
        ],
      },
    },
    {
      field: 'isEnable',
      component: 'NSelect',
      label: t('common.isEnable'),
      componentProps: {
        clearable: true,
        options: [
          { label: t('common.yes'), value: true },
          { label: t('common.no'), value: false },
        ],
      },
    },
  ]

  const editFormParams = reactive({
    uuid: '',
    title: '',
    remark: '',
    isPublic: true,
  })

  const actionColumn = reactive({
    width: 280,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: Data) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('workflow.visualDesigner'),
            type: 'primary',
            onClick: () => openDesigner(record.uuid),
          },
          {
            label: t('common.edit'),
            onClick: () => handleEdit(record),
          },
        ],
        dropDownActions: [
          { label: t('workflow.copyWorkflow'), key: 'copy' },
          {
            label: record.isEnable ? t('common.disable') : t('common.enable'),
            key: 'toggle-enable',
          },
          { label: t('common.delete'), key: 'delete' },
        ],
        select: (key: string) => {
          if (key === 'copy') {
            handleCopy(record)
          } else if (key === 'toggle-enable') {
            handleToggleEnable(record)
          } else if (key === 'delete') {
            dialog.warning({
              title: t('common.tip'),
              content: `${t('common.deleteConfirmPrefix')} ${record.title} ${t(
                'common.deleteConfirmSuffix'
              )}`,
              positiveText: t('common.positiveText'),
              negativeText: t('common.negativeText'),
              onPositiveClick: () => handleDel(record),
            })
          }
        },
      })
    },
  })

  const [register, { getFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:3 xl:4 2xl:4' },
    labelWidth: 96,
    schemas,
  })

  const loadDataTable = async (res) => {
    const resp = await workflowApi.search({ ...getFieldsValue() }, res)
    return resp.data
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  function openDesigner(uuid: string) {
    router.push({ name: 'WorkflowDesigner', params: { uuid } })
  }

  function handleCreate() {
    Object.assign(editFormParams, { uuid: '', title: '', remark: '', isPublic: true })
    showEditModal.value = true
  }

  function handleEdit(record: Data) {
    Object.assign(editFormParams, {
      uuid: record.uuid,
      title: record.title,
      remark: record.remark || '',
      isPublic: !!record.isPublic,
    })
    showEditModal.value = true
  }

  function confirmEditForm(e: MouseEvent) {
    e.preventDefault()
    formRef.value.validate(async (errors: any) => {
      if (errors) {
        window['$message'].error(t('common.fillCompleteInfo'))
        return
      }
      formBtnLoading.value = true
      try {
        if (editFormParams.uuid) {
          const resp = await workflowApi.updateBaseInfo({ ...editFormParams })
          if (resp.success) {
            window['$message'].success(t('common.editSuccess'))
            showEditModal.value = false
            reloadTable()
          }
        } else {
          const resp = await workflowApi.add({
            title: editFormParams.title,
            remark: editFormParams.remark,
            isPublic: editFormParams.isPublic,
          })
          if (resp.success && resp.data?.uuid) {
            window['$message'].success(t('common.createSuccess'))
            showEditModal.value = false
            openDesigner(resp.data.uuid)
          }
        }
      } finally {
        formBtnLoading.value = false
      }
    })
  }

  async function handleCopy(record: Data) {
    const resp = await workflowApi.copy(record.uuid)
    if (resp.success) {
      window['$message'].success(t('workflow.copySuccess'))
      reloadTable()
    }
  }

  async function handleToggleEnable(record: Data) {
    const resp = await workflowApi.setEnable({ uuid: record.uuid, isEnable: !record.isEnable })
    if (resp.success) {
      window['$message'].success(t('common.operationSuccess'))
      reloadTable()
    }
  }

  async function handleDel(record: Data) {
    const resp = await workflowApi.del(record.uuid)
    if (resp.success) {
      window['$message'].success(t('common.deleteSuccess'))
      reloadTable()
    }
  }

  function handleSubmit() {
    reloadTable()
  }

  function handleReset() {
    setTimeout(() => reloadTable())
  }
</script>
