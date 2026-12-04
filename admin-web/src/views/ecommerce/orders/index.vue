<template>
  <n-card :bordered="false" class="proCard">
    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      ref="actionRef"
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: EcOrderData) => row.uuid"
      :actionColumn="actionColumn"
      :scroll-x="1500"
    />

    <!-- 快捷切换订单状态弹窗 -->
    <n-modal
      v-model:show="showStatusModal"
      :show-icon="false"
      preset="dialog"
      :title="t('ecommerce.switchStatusTitle')"
      class="min-w-[520px]"
    >
      <n-form :model="statusForm" label-placement="left" :label-width="110" class="py-4">
        <n-form-item :label="t('ecommerce.orderNo')">
          <n-input :value="statusForm.orderNo" disabled />
        </n-form-item>
        <n-form-item :label="t('ecommerce.targetStatus')">
          <n-select v-model:value="statusForm.status" :options="orderStatusOpts" />
        </n-form-item>
        <template v-if="statusForm.status === 'SHIPPED'">
          <n-form-item :label="t('ecommerce.carrierCode')">
            <n-select v-model:value="statusForm.carrierCode" :options="carrierOpts" />
          </n-form-item>
          <n-form-item :label="t('ecommerce.trackingNo')">
            <n-input
              v-model:value="statusForm.trackingNo"
              :placeholder="t('ecommerce.trackingNoPlaceholder')"
            />
          </n-form-item>
        </template>
        <n-form-item :label="t('common.remark')">
          <n-input v-model:value="statusForm.remark" type="textarea" :rows="2" />
        </n-form-item>
      </n-form>
      <template #action>
        <n-space>
          <n-button @click="showStatusModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="updatingStatus" @click="confirmStatusChange">
            {{ t('common.confirm') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 订单详情与物流模拟推进抽屉 -->
    <n-drawer v-model:show="showDetailDrawer" :width="720" placement="right">
      <n-drawer-content :title="t('ecommerce.orderDetailTitle')" closable>
        <div v-if="currentOrder" class="space-y-4">
          <n-descriptions bordered :column="2" size="small">
            <n-descriptions-item :label="t('ecommerce.orderNo')">
              {{ currentOrder.orderNo }}
            </n-descriptions-item>
            <n-descriptions-item :label="t('ecommerce.buyerId')">
              {{ currentOrder.buyerId }}
            </n-descriptions-item>
            <n-descriptions-item :label="t('ecommerce.orderStatus')">
              <component :is="renderOrderStatusTag(currentOrder.status, t)" />
            </n-descriptions-item>
            <n-descriptions-item :label="t('ecommerce.payAmount')">
              ¥{{ Number(currentOrder.payAmount ?? 0).toFixed(2) }}
            </n-descriptions-item>
            <n-descriptions-item :label="t('ecommerce.receiverInfo')">
              {{ currentOrder.receiverName }} / {{ currentOrder.receiverPhone }}
            </n-descriptions-item>
            <n-descriptions-item :label="t('ecommerce.shippingAddress')">
              {{ currentOrder.shippingAddress }}
            </n-descriptions-item>
          </n-descriptions>

          <n-card :title="t('ecommerce.orderItems')" size="small">
            <n-table :bordered="true" :single-line="false" size="small">
              <thead>
                <tr>
                  <th>{{ t('ecommerce.productTitle') }}</th>
                  <th>{{ t('ecommerce.skuName') }}</th>
                  <th>{{ t('ecommerce.price') }}</th>
                  <th>数量</th>
                  <th>{{ t('ecommerce.support7DayReturn') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in currentOrder.items" :key="item.uuid">
                  <td>{{ item.productTitle }}</td>
                  <td>{{ item.skuName }}</td>
                  <td>¥{{ Number(item.unitPrice ?? 0).toFixed(2) }}</td>
                  <td>{{ item.quantity }}</td>
                  <td>
                    <n-tag :type="item.support7dayReturn ? 'info' : 'error'" size="small">
                      {{ item.support7dayReturn ? t('common.yes') : t('common.no') }}
                    </n-tag>
                  </td>
                </tr>
              </tbody>
            </n-table>
          </n-card>

          <n-card :title="t('ecommerce.logisticsInfo')" size="small">
            <template v-if="currentOrder.logistics">
              <div class="mb-3 flex flex-wrap items-center gap-3 text-sm">
                <component :is="renderLogisticsStatusTag(currentOrder.logistics.status, t)" />
                <span>{{ currentOrder.logistics.carrierName }}</span>
                <span class="font-mono text-gray-600">{{ currentOrder.logistics.trackingNo }}</span>
                <span v-if="currentOrder.logistics.exceptionReason" class="text-red-500">
                  {{ currentOrder.logistics.exceptionReason }}
                </span>
              </div>
              <n-timeline>
                <n-timeline-item
                  v-for="(track, idx) in [...(currentOrder.logistics.tracks || [])].reverse()"
                  :key="idx"
                  :type="
                    track.status === 'EXCEPTION'
                      ? 'error'
                      : track.status === 'DELIVERED'
                      ? 'success'
                      : 'info'
                  "
                  :title="`${track.location} · ${track.status}`"
                  :content="track.description"
                  :time="track.time"
                />
              </n-timeline>
            </template>
            <n-alert v-else type="info" :bordered="false">
              {{ t('ecommerce.noLogisticsYet') }}
            </n-alert>

            <n-divider />

            <div class="space-y-3">
              <div class="font-medium text-sm">{{ t('ecommerce.advanceLogistics') }}</div>
              <n-space>
                <n-button
                  size="small"
                  type="info"
                  :loading="advancing"
                  @click="quickAdvance('IN_TRANSIT')"
                >
                  {{ t('ecommerce.advanceNextHop') }}
                </n-button>
                <n-button
                  size="small"
                  type="warning"
                  :loading="advancing"
                  @click="quickAdvance('OUT_FOR_DELIVERY')"
                >
                  {{ t('ecommerce.markOutForDelivery') }}
                </n-button>
                <n-button
                  size="small"
                  type="success"
                  :loading="advancing"
                  @click="quickAdvance('DELIVERED')"
                >
                  {{ t('ecommerce.markDelivered') }}
                </n-button>
                <n-button
                  size="small"
                  type="error"
                  :loading="advancing"
                  @click="quickAdvance('EXCEPTION')"
                >
                  {{ t('ecommerce.markException') }}
                </n-button>
              </n-space>

              <n-form
                :model="advanceForm"
                label-placement="left"
                :label-width="90"
                size="small"
                class="pt-2"
              >
                <n-form-item :label="t('ecommerce.trackLocation')">
                  <n-input
                    v-model:value="advanceForm.location"
                    :placeholder="t('ecommerce.trackLocationPlaceholder')"
                  />
                </n-form-item>
                <n-form-item :label="t('ecommerce.trackDesc')">
                  <n-input
                    v-model:value="advanceForm.description"
                    :placeholder="t('ecommerce.trackDescPlaceholder')"
                  />
                </n-form-item>
              </n-form>
            </div>
          </n-card>
        </div>
      </n-drawer-content>
    </n-drawer>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, reactive, ref } from 'vue'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import ecommerceApi, { EcOrderData } from '@/api/ecommerce'
  import { getColumns, renderLogisticsStatusTag, renderOrderStatusTag } from './columns'
  import { t } from '@/locales'

  const columns = getColumns()
  const actionRef = ref()

  const showStatusModal = ref(false)
  const updatingStatus = ref(false)
  const showDetailDrawer = ref(false)
  const advancing = ref(false)
  const currentOrder = ref<EcOrderData | null>(null)

  const orderStatusOpts = [
    { label: t('ecommerce.orderStatusPendingPay'), value: 'PENDING_PAY' },
    { label: t('ecommerce.orderStatusPaidUnshipped'), value: 'PAID_UNSHIPPED' },
    { label: t('ecommerce.orderStatusShipped'), value: 'SHIPPED' },
    { label: t('ecommerce.orderStatusDelivered'), value: 'DELIVERED' },
    { label: t('ecommerce.orderStatusAfterSale'), value: 'AFTER_SALE' },
    { label: t('ecommerce.orderStatusCompleted'), value: 'COMPLETED' },
    { label: t('ecommerce.orderStatusCancelled'), value: 'CANCELLED' },
  ]

  const carrierOpts = [
    { label: '顺丰速运 (SF)', value: 'SF' },
    { label: '京东物流 (JD)', value: 'JD' },
    { label: '圆通速递 (YT)', value: 'YT' },
    { label: '中通快递 (ZT)', value: 'ZT' },
  ]

  const statusForm = reactive({
    uuid: '',
    orderNo: '',
    status: 'SHIPPED',
    carrierCode: 'SF',
    trackingNo: '',
    remark: '',
  })

  const advanceForm = reactive({
    location: '',
    description: '',
  })

  const schemas: FormSchema[] = [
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
      field: 'status',
      component: 'NSelect',
      label: t('ecommerce.orderStatus'),
      componentProps: {
        placeholder: t('ecommerce.orderStatusPlaceholder'),
        options: orderStatusOpts,
        clearable: true,
      },
    },
    {
      field: 'receiverPhone',
      component: 'NInput',
      label: t('ecommerce.receiverPhone'),
      componentProps: {
        placeholder: t('ecommerce.receiverPhonePlaceholder'),
      },
    },
  ]

  const [register, { getFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:4 xl:4 2xl:4' },
    labelWidth: 90,
    schemas,
  })

  const actionColumn = reactive({
    width: 220,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: EcOrderData) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('ecommerce.switchStatus'),
            onClick: handleOpenStatusModal.bind(null, record),
          },
          {
            label: t('ecommerce.viewOrderLogistics'),
            onClick: handleOpenDetail.bind(null, record),
          },
        ],
      })
    },
  })

  const loadDataTable = async (res: { current: number; size: number }) => {
    const resp = await ecommerceApi.searchOrders({ ...getFieldsValue() }, res)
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

  function handleOpenStatusModal(record: EcOrderData) {
    Object.assign(statusForm, {
      uuid: record.uuid,
      orderNo: record.orderNo,
      status: record.status,
      carrierCode: 'SF',
      trackingNo: '',
      remark: '',
    })
    showStatusModal.value = true
  }

  async function confirmStatusChange() {
    updatingStatus.value = true
    try {
      await ecommerceApi.updateOrderStatus(statusForm.uuid, {
        status: statusForm.status,
        carrierCode: statusForm.carrierCode,
        trackingNo: statusForm.trackingNo || undefined,
        remark: statusForm.remark || undefined,
      })
      window['$message'].success(t('common.updateSuccess'))
      showStatusModal.value = false
      reloadTable()
      if (currentOrder.value && currentOrder.value.uuid === statusForm.uuid) {
        await refreshDetail(statusForm.uuid)
      }
    } finally {
      updatingStatus.value = false
    }
  }

  async function handleOpenDetail(record: EcOrderData) {
    advanceForm.location = ''
    advanceForm.description = ''
    await refreshDetail(record.uuid)
    showDetailDrawer.value = true
  }

  async function refreshDetail(uuid: string) {
    const resp = await ecommerceApi.getOrderDetail(uuid)
    currentOrder.value = resp.data
  }

  async function quickAdvance(targetStatus: string) {
    if (!currentOrder.value) {
      return
    }
    advancing.value = true
    try {
      await ecommerceApi.advanceOrderLogistics(currentOrder.value.uuid, {
        status: targetStatus,
        location: advanceForm.location || undefined,
        description: advanceForm.description || undefined,
        exceptionReason:
          targetStatus === 'EXCEPTION'
            ? advanceForm.description || '中转站点异常滞留超48小时，待承运商核实'
            : undefined,
      })
      advanceForm.location = ''
      advanceForm.description = ''
      window['$message'].success(t('common.updateSuccess'))
      await refreshDetail(currentOrder.value.uuid)
      reloadTable()
    } finally {
      advancing.value = false
    }
  }
</script>

<style lang="less" scoped></style>
