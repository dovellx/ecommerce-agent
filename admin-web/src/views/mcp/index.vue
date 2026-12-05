<template>
  <n-card :bordered="false" class="proCard">
    <n-tabs v-model:value="activeTab" type="line" animated>
      <!-- Tab 1: Built-in System-Level E-Commerce Business Tools -->
      <n-tab-pane name="builtin" :tab="t('mcp.tabBuiltinTools')">
        <n-alert type="info" class="mb-4" :show-icon="true">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <span>{{ t('mcp.builtinSafetyTip') }}</span>
            <n-button
              size="tiny"
              type="primary"
              secondary
              @click="router.push({ name: 'CsBotConfig' })"
            >
              前往客服机器人配置绑定 →
            </n-button>
          </div>
        </n-alert>

        <n-data-table
          :loading="toolsLoading"
          :columns="builtinToolColumns"
          :data="builtinTools"
          :row-key="(row: CsToolDescriptor) => row.toolCode"
          :bordered="true"
          :single-line="false"
        />
      </n-tab-pane>

      <!-- Tab 2: External MCP Server Configurations -->
      <n-tab-pane name="mcp" :tab="t('mcp.tabExternalMcp')">
        <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

        <BasicTable
          :columns="columns"
          :request="loadDataTable"
          :row-key="(row: McpInfo) => row.uuid"
          ref="actionRef"
          :actionColumn="actionColumn"
          @update:checked-row-keys="onCheckedRow"
          :scroll-x="1400"
        >
          <template #tableTitle>
            <n-button type="primary" @click="handleCreate">
              <template #icon>
                <n-icon>
                  <PlusOutlined />
                </n-icon>
              </template>
              {{ t('mcp.addMcp') }}
            </n-button>
          </template>
        </BasicTable>
      </n-tab-pane>
    </n-tabs>

    <!-- MCP Add / Edit Modal -->
    <n-modal
      v-model:show="showEditModal"
      :show-icon="false"
      preset="card"
      :title="editFormParams.label"
      class="max-w-[1000px] edit-modal"
    >
      <div class="h-[90%] max-h-[700px] overflow-y-auto">
        <n-form
          :model="editFormParams"
          :rules="newDataRules"
          ref="formRef"
          label-placement="top"
          :label-width="120"
          class="py-4"
        >
          <n-form-item :label="t('common.title')" path="title">
            <n-input
              :placeholder="t('mcp.titlePlaceholder')"
              v-model:value="editFormParams.title"
            />
          </n-form-item>
          <n-form-item :label="t('mcp.transportType')" path="transportType">
            <n-radio-group v-model:value="editFormParams.transportType" name="rg1">
              <n-radio v-for="opt in mcpTransportType" :key="opt.value" :value="opt.value">
                {{ opt.label }}
                <n-tag
                  v-if="opt.value === 'sse'"
                  size="small"
                  type="warning"
                  round
                  :bordered="false"
                >
                  {{ t('mcp.deprecated') }}
                </n-tag>
              </n-radio>
            </n-radio-group>
          </n-form-item>
          <n-form-item v-if="editFormParams.transportType === 'sse'" :show-label="false">
            <n-alert type="warning" :bordered="false" :show-icon="true">
              {{ t('mcp.sseDeprecatedTip') }}
            </n-alert>
          </n-form-item>
          <n-form-item :label="t('mcp.installType')" path="installType">
            <n-radio-group v-model:value="editFormParams.installType" name="rg2">
              <n-radio v-for="opt in mcpInstallType" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </n-radio>
            </n-radio-group>
          </n-form-item>
          <n-form-item
            v-if="
              editFormParams.transportType === 'sse' ||
              editFormParams.transportType === 'streamable_http'
            "
            :label="t('mcp.sseUrl')"
            path="sseUrl"
          >
            <n-input
              :placeholder="t('mcp.sseUrlPlaceholder')"
              v-model:value="editFormParams.sseUrl"
            />
          </n-form-item>
          <n-form-item
            v-if="
              editFormParams.transportType === 'sse' ||
              editFormParams.transportType === 'streamable_http'
            "
            :label="t('mcp.sseTimeout')"
            path="sseTimeout"
          >
            <n-input-number v-model:value="editFormParams.sseTimeout" :min="1" />
          </n-form-item>
          <n-form-item
            v-if="editFormParams.transportType === 'stdio'"
            :label="t('mcp.stdioCommand')"
            path="stdioCommand"
          >
            <n-input
              :placeholder="t('mcp.stdioCommandPlaceholder')"
              v-model:value="editFormParams.stdioCommand"
            />
          </n-form-item>
          <n-form-item
            v-if="editFormParams.transportType === 'stdio'"
            :label="t('mcp.stdioArg')"
            path="stdioArg"
          >
            <n-input
              :placeholder="t('mcp.stdioArgPlaceholder')"
              v-model:value="editFormParams.stdioArg"
            />
          </n-form-item>
          <n-form-item :label="t('mcp.website')" path="website">
            <n-input
              :placeholder="t('mcp.websitePlaceholder')"
              v-model:value="editFormParams.website"
            />
          </n-form-item>
          <n-form-item :label="t('mcp.presetParams')" path="presetParams">
            <n-table :single-line="false">
              <thead>
                <tr>
                  <th>
                    {{ t('mcp.paramName') }}
                    <n-tooltip trigger="hover">
                      <template #trigger>
                        <n-icon><QuestionCircleOutlined /></n-icon>
                      </template>
                      <span>{{ t('mcp.paramNameTip') }}</span>
                    </n-tooltip>
                  </th>
                  <th>
                    {{ t('mcp.paramTitle') }}
                    <n-tooltip trigger="hover">
                      <template #trigger>
                        <n-icon><QuestionCircleOutlined /></n-icon>
                      </template>
                      <span>{{ t('mcp.paramTitleTip') }}</span>
                    </n-tooltip>
                  </th>
                  <th>{{ t('mcp.paramValue') }}</th>
                  <th class="flex justify-center">{{ t('mcp.sensitiveInfo') }}</th>
                  <th v-if="editFormParams.transportType !== 'stdio'">{{ t('mcp.bindType') }}</th>
                  <th v-if="editFormParams.transportType !== 'stdio'">{{ t('mcp.bindName') }}</th>
                  <th>{{ t('common.action') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="(presetParam, idx) in editFormParams.presetParams"
                  :key="'preset_' + idx"
                >
                  <td class="max-w-[200px]">
                    <n-input
                      v-model:value="presetParam.name"
                      :placeholder="t('mcp.paramNameTip')"
                    />
                  </td>
                  <td>
                    <n-input
                      v-model:value="presetParam.title"
                      :placeholder="t('mcp.paramTitlePlaceholder')"
                    />
                  </td>
                  <td>
                    <n-input
                      v-model:value="presetParam.value"
                      class="flex-1"
                      :placeholder="t('mcp.paramValuePlaceholder')"
                    />
                  </td>
                  <td class="flex justify-center">
                    <n-switch v-model:value="presetParam.require_encrypt" />
                  </td>
                  <td v-if="editFormParams.transportType !== 'stdio'">
                    <n-select
                      :value="presetParam.bind_type ?? 'query'"
                      :options="httpBindingTypes"
                      @update:value="presetParam.bind_type = $event"
                    />
                  </td>
                  <td v-if="editFormParams.transportType !== 'stdio'">
                    <n-input
                      :value="presetParam.bind_name ?? ''"
                      :placeholder="t('mcp.bindNamePlaceholder')"
                      @update:value="presetParam.bind_name = $event || null"
                    />
                  </td>
                  <td>
                    <n-icon size="18" class="mx-2 cursor-pointer" @click="removePresetParam(idx)">
                      <DeleteOutlined />
                    </n-icon>
                  </td>
                </tr>
              </tbody>
              <tfoot>
                <tr>
                  <td colspan="4" class="flex">
                    <n-button type="primary" dashed @click="addPresetParam">
                      {{ t('mcp.addParam') }}
                    </n-button>
                  </td>
                </tr>
              </tfoot>
            </n-table>
          </n-form-item>
          <n-form-item :label="t('mcp.paramConfigNote')" path="customizedParamDefinitions">
            <n-table :single-line="false">
              <thead>
                <tr>
                  <th>{{ t('mcp.paramName') }}</th>
                  <th>{{ t('mcp.paramTitle') }}</th>
                  <th class="flex justify-center">{{ t('mcp.sensitiveInfo') }}</th>
                  <th v-if="editFormParams.transportType !== 'stdio'">{{ t('mcp.bindType') }}</th>
                  <th v-if="editFormParams.transportType !== 'stdio'">{{ t('mcp.bindName') }}</th>
                  <th v-if="editFormParams.transportType !== 'stdio'">
                    {{ t('mcp.bindValueTemplate') }}
                  </th>
                  <th>{{ t('common.action') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="(uninitParam, idx) in editFormParams.customizedParamDefinitions"
                  :key="'definition_' + idx"
                >
                  <td class="max-w-[200px]">
                    <n-input
                      v-model:value="uninitParam.name"
                      class="flex-1"
                      :placeholder="t('mcp.paramNameTip')"
                    />
                  </td>
                  <td>
                    <n-input
                      v-model:value="uninitParam.title"
                      class="flex-1"
                      :placeholder="t('mcp.paramTitlePlaceholder')"
                    />
                  </td>
                  <td class="flex justify-center">
                    <n-switch v-model:value="uninitParam.require_encrypt" />
                  </td>
                  <td v-if="editFormParams.transportType !== 'stdio'">
                    <n-select
                      :value="uninitParam.bind_type ?? 'query'"
                      :options="httpBindingTypes"
                      @update:value="uninitParam.bind_type = $event"
                    />
                  </td>
                  <td v-if="editFormParams.transportType !== 'stdio'">
                    <n-input
                      :value="uninitParam.bind_name ?? ''"
                      :placeholder="t('mcp.bindNamePlaceholder')"
                      @update:value="uninitParam.bind_name = $event || null"
                    />
                  </td>
                  <td v-if="editFormParams.transportType !== 'stdio'">
                    <n-input
                      :value="uninitParam.bind_value_template ?? ''"
                      :placeholder="t('mcp.bindValueTemplatePlaceholder')"
                      @update:value="uninitParam.bind_value_template = $event || null"
                    />
                  </td>
                  <td>
                    <n-icon
                      size="18"
                      class="mx-2 cursor-pointer"
                      @click="removeParamDefinition(idx)"
                    >
                      <DeleteOutlined />
                    </n-icon>
                  </td>
                </tr>
              </tbody>
              <tfoot>
                <tr>
                  <td colspan="4" class="flex">
                    <n-button type="primary" dashed @click="addParamDefinition">
                      {{ t('mcp.addParamDefinition') }}
                    </n-button>
                  </td>
                </tr>
              </tfoot>
            </n-table>
          </n-form-item>
          <n-form-item :label="t('common.description')" path="remark">
            <n-input
              type="textarea"
              :autosize="{ minRows: 3, maxRows: 12 }"
              :placeholder="t('mcp.descriptionPlaceholder')"
              v-model:value="editFormParams.remark"
            />
          </n-form-item>
          <n-form-item :label="t('common.isEnable')" path="isEnable">
            <n-switch v-model:value="editFormParams.isEnable" />
          </n-form-item>
        </n-form>
      </div>
      <template #action>
        <div class="flex justify-end space-x-2">
          <n-button @click="showEditModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="formBtnLoading" @click="confirmEditForm">
            {{ t('common.confirm') }}
          </n-button>
        </div>
      </template>
    </n-modal>

    <!-- MCP Markdown Description Preview Modal -->
    <n-modal
      v-model:show="showPreviewModal"
      preset="card"
      :title="previewMcp?.title || t('mcp.previewDesc')"
      style="width: 680px"
    >
      <div v-if="previewMcp?.website" class="mb-3 text-xs">
        官网：<a :href="previewMcp.website" target="_blank" class="text-blue-600 underline">{{
          previewMcp.website
        }}</a>
      </div>
      <MarkdownRender :text="previewMcp?.remark || '暂无详细说明'" />
    </n-modal>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, onMounted, reactive, ref } from 'vue'
  import { useRouter } from 'vue-router'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import { QuestionCircleOutlined, DeleteOutlined, PlusOutlined } from '@vicons/antd'
  import mcpApi from '@/api/mcp'
  import csBotApi, { CsBotAdminDto, CsToolDescriptor } from '@/api/csBot'
  import { getColumns } from './columns'
  import { McpInfo, McpSearchReq, McpCustomizedParamDefinition, PresetParam } from '/#/mcp'
  import { getMcpTransportType, getMcpInstallType } from '@/utils/constants'
  import type { DataTableColumns, FormRules } from 'naive-ui'
  import { NTag, useDialog } from 'naive-ui'
  import { t } from '@/locales'
  import MarkdownRender from '@/components/MarkdownRender/index.vue'

  const router = useRouter()
  const activeTab = ref('builtin')

  // Built-in E-Commerce Tools State
  const toolsLoading = ref(false)
  const builtinTools = ref<CsToolDescriptor[]>([])
  const defaultBotTools = ref<Set<string>>(new Set())
  const defaultBotName = ref('')

  async function loadBuiltinTools() {
    toolsLoading.value = true
    try {
      const [toolResp, botsResp] = await Promise.all([
        csBotApi.listSystemTools(),
        csBotApi.listBots(),
      ])
      if (toolResp.success && Array.isArray(toolResp.data)) {
        builtinTools.value = toolResp.data
      }
      if (botsResp.success && Array.isArray(botsResp.data)) {
        const bots: CsBotAdminDto[] = botsResp.data
        const defBot = bots.find((b) => b.isDefault) || bots[0]
        if (defBot) {
          defaultBotName.value = defBot.name
          const codes =
            defBot.toolCodes && defBot.toolCodes.length > 0
              ? defBot.toolCodes
              : builtinTools.value.map((item) => item.toolCode)
          defaultBotTools.value = new Set(codes)
        }
      }
    } finally {
      toolsLoading.value = false
    }
  }

  const builtinToolColumns: DataTableColumns<CsToolDescriptor> = [
    {
      title: t('mcp.toolCode'),
      key: 'toolCode',
      width: 210,
      render: (row) => h('code', { class: 'text-xs font-semibold text-blue-700' }, row.toolCode),
    },
    {
      title: t('mcp.toolName'),
      key: 'name',
      width: 150,
    },
    {
      title: t('common.description'),
      key: 'description',
      minWidth: 260,
    },
    {
      title: t('mcp.toolMode'),
      key: 'readOnly',
      width: 160,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: row.readOnly ? 'success' : 'warning', bordered: false },
          { default: () => (row.readOnly ? t('mcp.toolReadOnly') : t('mcp.toolWriteConfirm')) }
        ),
    },
    {
      title: t('mcp.buyerBinding'),
      key: 'requiresBuyerBinding',
      width: 170,
      render: (row) =>
        h(
          NTag,
          { size: 'small', type: row.requiresBuyerBinding ? 'info' : 'default', bordered: false },
          {
            default: () =>
              row.requiresBuyerBinding
                ? t('mcp.buyerBindingRequired')
                : t('mcp.buyerBindingPublic'),
          }
        ),
    },
    {
      title: t('mcp.llmParams'),
      key: 'llmParameters',
      width: 220,
      render: (row) =>
        h(
          'div',
          { class: 'flex flex-wrap gap-1' },
          (row.llmParameters || []).map((p) => h(NTag, { size: 'tiny' }, { default: () => p }))
        ),
    },
    {
      title: '默认机器人状态',
      key: 'botStatus',
      width: 140,
      render: (row) => {
        const enabled = defaultBotTools.value.has(row.toolCode)
        return h(
          NTag,
          { size: 'small', type: enabled ? 'success' : 'default', bordered: false },
          { default: () => (enabled ? `已启用 (${defaultBotName.value || '默认'})` : '未勾选') }
        )
      },
    },
  ]

  // External MCP Servers State
  const columns = getColumns()
  const mcpTransportType = getMcpTransportType()
  const mcpInstallType = getMcpInstallType()

  const newDataRules: FormRules = {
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
      componentProps: { placeholder: t('mcp.titlePlaceholder') },
    },
    {
      field: 'transportType',
      component: 'NSelect',
      label: t('mcp.transportType'),
      componentProps: { options: mcpTransportType, clearable: true },
    },
    {
      field: 'installType',
      component: 'NSelect',
      label: t('mcp.installType'),
      componentProps: { options: mcpInstallType, clearable: true },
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

  const httpBindingTypes = [
    { label: 'Query', value: 'query' },
    { label: 'Header', value: 'header' },
  ]

  const formRef: any = ref(null)
  const actionRef = ref()
  const dialog = useDialog()
  const showEditModal = ref(false)
  const showPreviewModal = ref(false)
  const previewMcp = ref<McpInfo | null>(null)
  const formBtnLoading = ref(false)

  const defaultMcpForm = () => ({
    label: t('mcp.addMcp'),
    uuid: '',
    title: '',
    transportType: 'streamable_http',
    installType: 'remote',
    remark: '',
    isEnable: true,
    sseUrl: '',
    sseTimeout: 30,
    stdioCommand: '',
    stdioArg: '',
    website: '',
    presetParams: [] as PresetParam[],
    customizedParamDefinitions: [] as McpCustomizedParamDefinition[],
    repoUrl: '',
  })

  const editFormParams = reactive(defaultMcpForm())

  const actionColumn = reactive({
    width: 240,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: McpInfo) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          { label: t('common.edit'), onClick: () => handleEdit(record) },
          {
            label: t('mcp.previewDesc'),
            onClick: () => {
              previewMcp.value = record
              showPreviewModal.value = true
            },
          },
        ],
        dropDownActions: [
          {
            label: record.isEnable ? t('common.disable') : t('common.enable'),
            key: 'toggle',
          },
          { label: t('common.delete'), key: 'delete' },
        ],
        select: (key: string) => {
          if (key === 'toggle') {
            if (record.isEnable) handleDisable(record)
            else handleEnable(record)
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
    gridProps: { cols: '1 s:1 m:2 l:4 xl:4 2xl:4' },
    labelWidth: 96,
    schemas,
  })

  const loadDataTable = async (res) => {
    const resp = await mcpApi.mcpSearch({ ...getFieldsValue() } as McpSearchReq, res)
    return resp.data
  }

  function onCheckedRow(_rowKeys) {
    // selection hook
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  function handleCreate() {
    Object.assign(editFormParams, defaultMcpForm())
    showEditModal.value = true
  }

  function handleEdit(record: Recordable) {
    Object.assign(editFormParams, defaultMcpForm(), record, {
      presetParams: Array.isArray(record.presetParams)
        ? record.presetParams.map((p: any) => ({ ...p }))
        : [],
      customizedParamDefinitions: Array.isArray(record.customizedParamDefinitions)
        ? record.customizedParamDefinitions.map((p: any) => ({ ...p }))
        : [],
      label: t('common.edit'),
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
        const resp = editFormParams.uuid
          ? await mcpApi.mcpEdit(editFormParams)
          : await mcpApi.mcpAdd(editFormParams)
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

  async function handleEnable(record: Recordable) {
    const resp = await mcpApi.mcpSetEnable({ uuid: record.uuid, isEnable: true })
    if (resp.success) {
      window['$message'].success(t('common.operationSuccess'))
      reloadTable()
    }
  }

  async function handleDisable(record: Recordable) {
    const resp = await mcpApi.mcpSetEnable({ uuid: record.uuid, isEnable: false })
    if (resp.success) {
      window['$message'].success(t('common.operationSuccess'))
      reloadTable()
    }
  }

  function handleSubmit() {
    reloadTable()
  }

  function handleReset() {
    setTimeout(() => reloadTable())
  }

  async function handleDel(record: Recordable) {
    const { success } = await mcpApi.mcpDel(record.uuid)
    if (success) {
      window['$message'].success(t('common.operationSuccess'))
      reloadTable()
    }
  }

  function addParamDefinition() {
    editFormParams.customizedParamDefinitions.push({
      name: '',
      title: '',
      require_encrypt: false,
    })
  }

  function removeParamDefinition(idx: number) {
    editFormParams.customizedParamDefinitions.splice(idx, 1)
  }

  function addPresetParam() {
    editFormParams.presetParams.push({
      name: '',
      title: '',
      value: '',
      require_encrypt: false,
      encrypted: false,
    })
  }

  function removePresetParam(idx: number) {
    editFormParams.presetParams.splice(idx, 1)
  }

  onMounted(() => {
    loadBuiltinTools()
  })
</script>

<style lang="less" scoped>
  .edit-modal {
    ::v-deep(.n-form-item-label__text) {
      font-weight: bold;
      border-left: 3px solid gray;
      padding-left: 0.2rem;
    }
  }
</style>
