<template>
  <n-card :bordered="false" class="proCard">
    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      ref="actionRef"
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: EcAfterSaleData) => row.uuid"
      :actionColumn="actionColumn"
      :scroll-x="1500"
    />

    <!-- 售后单详情与审核弹窗 -->
    <n-modal
      v-model:show="showAuditModal"
      :show-icon="false"
      preset="dialog"
      :title="t('ecommerce.auditTitle')"
      class="min-w-[660px]"
    >
      <div v-if="currentRecord" class="space-y-4 py-2">
        <n-descriptions bordered :column="2" size="small">
          <n-descriptions-item :label="t('ecommerce.afterSaleNo')">
            {{ currentRecord.afterSaleNo }}
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.orderNo')">
            {{ currentRecord.orderNo }}
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.buyerId')">
            {{ currentRecord.buyerId }}
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.afterSaleType')">
            {{ getAfterSaleTypeLabel(currentRecord.type, t) }}
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.refundAmount')">
            ¥{{ Number(currentRecord.refundAmount ?? 0).toFixed(2) }}
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.afterSaleStatus')">
            <component :is="renderAfterSaleStatusTag(currentRecord.status, t)" />
          </n-descriptions-item>
          <n-descriptions-item :label="t('ecommerce.applyReason')" :span="2">
            {{ currentRecord.reason }}
          </n-descriptions-item>
          <n-descriptions-item
            v-if="currentRecord.auditedBy"
            :label="t('ecommerce.auditedBy')"
            :span="2"
          >
            {{ currentRecord.auditedBy }} ({{ currentRecord.auditedAt || '-' }})
          </n-descriptions-item>
        </n-descriptions>

        <div v-if="currentRecord.evidenceImages && currentRecord.evidenceImages.length > 0">
          <div class="mb-2 text-sm font-medium">{{ t('ecommerce.evidenceImages') }}</div>
          <n-space>
            <n-tag
              v-for="(img, idx) in currentRecord.evidenceImages"
              :key="idx"
              type="info"
              size="small"
            >
              {{ img }}
            </n-tag>
          </n-space>
        </div>

        <n-form :model="auditForm" label-placement="left" :label-width="100">
          <n-form-item :label="t('ecommerce.returnTrackingNo')">
            <n-input v-model:value="auditForm.returnTrackingNo" />
          </n-form-item>
          <n-form-item :label="t('ecommerce.auditRemark')">
            <n-input
              v-model:value="auditForm.auditRemark"
              type="textarea"
              :rows="3"
              :placeholder="t('ecommerce.auditRemarkPlaceholder')"
            />
          </n-form-item>
        </n-form>
      </div>
      <template #action>
        <n-space>
          <n-button @click="showAuditModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="info" :loading="submitting" @click="submitAudit('APPROVED')">
            {{ t('ecommerce.auditApprove') }}
          </n-button>
          <n-button type="warning" :loading="submitting" @click="submitAudit('RETURNING')">
            {{ t('ecommerce.auditReturning') }}
          </n-button>
          <n-button type="success" :loading="submitting" @click="submitAudit('REFUNDED')">
            {{ t('ecommerce.auditRefunded') }}
          </n-button>
          <n-button type="error" :loading="submitting" @click="submitAudit('REJECTED')">
            {{ t('ecommerce.auditReject') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, reactive, ref } from 'vue'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import ecommerceApi, { EcAfterSaleData } from '@/api/ecommerce'
  import { getAfterSaleTypeLabel, getColumns, renderAfterSaleStatusTag } from './columns'
  import { t } from '@/locales'

  const columns = getColumns()
  const actionRef = ref()

  const showAuditModal = ref(false)
  const submitting = ref(false)
  const currentRecord = ref<EcAfterSaleData | null>(null)

  const auditForm = reactive({
    auditRemark: '',
    returnTrackingNo: '',
  })

  const typeOpts = [
    { label: t('ecommerce.afterSaleTypeRefundOnly'), value: 'REFUND_ONLY' },
    { label: t('ecommerce.afterSaleTypeReturnRefund'), value: 'RETURN_REFUND' },
    { label: t('ecommerce.afterSaleTypeExchange'), value: 'EXCHANGE' },
  ]

  const statusOpts = [
    { label: t('ecommerce.afterSaleStatusPending'), value: 'PENDING_REVIEW' },
    { label: t('ecommerce.afterSaleStatusApproved'), value: 'APPROVED' },
    { label: t('ecommerce.afterSaleStatusReturning'), value: 'RETURNING' },
    { label: t('ecommerce.afterSaleStatusRefunded'), value: 'REFUNDED' },
    { label: t('ecommerce.afterSaleStatusRejected'), value: 'REJECTED' },
  ]

  const schemas: FormSchema[] = [
    {
      field: 'afterSaleNo',
      component: 'NInput',
      label: t('ecommerce.afterSaleNo'),
      componentProps: {
        placeholder: t('ecommerce.afterSaleNoPlaceholder'),
      },
    },
    {
      field: 'orderNo',
      component: 'NInput',
      label: t('ecommerce.orderNo'),
      componentProps: {
        placeholder: t('ecommerce.orderNoPlaceholder'),
      },
    },
    {
      field: 'buyerId',
      component: 'NInput',
      label: t('ecommerce.buyerId'),
      componentProps: {
        placeholder: t('ecommerce.buyerIdPlaceholder'),
      },
    },
    {
      field: 'type',
      component: 'NSelect',
      label: t('ecommerce.afterSaleType'),
      componentProps: {
        placeholder: t('ecommerce.afterSaleTypePlaceholder'),
        options: typeOpts,
        clearable: true,
      },
    },
    {
      field: 'status',
      component: 'NSelect',
      label: t('ecommerce.afterSaleStatus'),
      componentProps: {
        placeholder: t('ecommerce.afterSaleStatusPlaceholder'),
        options: statusOpts,
        clearable: true,
      },
    },
  ]

  const [register, { getFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:3 xl:5 2xl:5' },
    labelWidth: 90,
    schemas,
  })

  const actionColumn = reactive({
    width: 140,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: EcAfterSaleData) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('ecommerce.auditAction'),
            onClick: handleOpenAudit.bind(null, record),
          },
        ],
      })
    },
  })

  const loadDataTable = async (res: { current: number; size: number }) => {
    const resp = await ecommerceApi.searchAfterSales({ ...getFieldsValue() }, res)
    return resp.data
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  function handleSubmit() {
    reloadTable()
  }

  function handleReset() {
    reloadTable()
  }

  async function handleOpenAudit(record: EcAfterSaleData) {
    const resp = await ecommerceApi.getAfterSaleDetail(record.uuid)
    currentRecord.value = resp.data
    auditForm.auditRemark = resp.data?.auditRemark || ''
    auditForm.returnTrackingNo = resp.data?.returnTrackingNo || ''
    showAuditModal.value = true
  }

  async function submitAudit(targetStatus: string) {
    if (!currentRecord.value) {
      return
    }
    submitting.value = true
    try {
      await ecommerceApi.auditAfterSale(currentRecord.value.uuid, {
        status: targetStatus,
        auditRemark: auditForm.auditRemark || undefined,
        returnTrackingNo: auditForm.returnTrackingNo || undefined,
      })
      window['$message'].success(t('common.operationSuccess'))
      showAuditModal.value = false
      reloadTable()
    } finally {
      submitting.value = false
    }
  }
</script>

<style lang="less" scoped></style>
