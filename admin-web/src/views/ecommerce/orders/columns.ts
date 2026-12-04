import { h } from 'vue'
import { NTag } from 'naive-ui'
import { BasicColumn } from '@/components/Table'
import { useI18n } from '@/locales'
import { EcOrderData } from '@/api/ecommerce'

export function renderOrderStatusTag(status: string, t: (key: string) => string) {
  const map: Record<
    string,
    { type: 'default' | 'info' | 'success' | 'warning' | 'error'; label: string }
  > = {
    PENDING_PAY: { type: 'default', label: t('ecommerce.orderStatusPendingPay') },
    PAID_UNSHIPPED: { type: 'warning', label: t('ecommerce.orderStatusPaidUnshipped') },
    SHIPPED: { type: 'info', label: t('ecommerce.orderStatusShipped') },
    DELIVERED: { type: 'success', label: t('ecommerce.orderStatusDelivered') },
    AFTER_SALE: { type: 'error', label: t('ecommerce.orderStatusAfterSale') },
    COMPLETED: { type: 'success', label: t('ecommerce.orderStatusCompleted') },
    CANCELLED: { type: 'default', label: t('ecommerce.orderStatusCancelled') },
  }
  const meta = map[status] || { type: 'default', label: status }
  return h(NTag, { type: meta.type, size: 'small' }, { default: () => meta.label })
}

export function renderLogisticsStatusTag(status: string, t: (key: string) => string) {
  const map: Record<
    string,
    { type: 'default' | 'info' | 'success' | 'warning' | 'error'; label: string }
  > = {
    IN_TRANSIT: { type: 'info', label: t('ecommerce.logisticsStatusInTransit') },
    OUT_FOR_DELIVERY: { type: 'warning', label: t('ecommerce.logisticsStatusOutForDelivery') },
    DELIVERED: { type: 'success', label: t('ecommerce.logisticsStatusDelivered') },
    EXCEPTION: { type: 'error', label: t('ecommerce.logisticsStatusException') },
  }
  const meta = map[status] || { type: 'default', label: status }
  return h(NTag, { type: meta.type, size: 'small' }, { default: () => meta.label })
}

export function getColumns(): BasicColumn<EcOrderData>[] {
  const { t } = useI18n()
  return [
    {
      title: t('ecommerce.orderNo'),
      key: 'orderNo',
      width: 170,
    },
    {
      title: t('ecommerce.buyerId'),
      key: 'buyerId',
      width: 120,
    },
    {
      title: t('ecommerce.orderItems'),
      key: 'items',
      width: 260,
      ellipsis: { tooltip: true },
      render(row) {
        if (!row.items || row.items.length === 0) {
          return '-'
        }
        return row.items
          .map((item) => `${item.productTitle} (${item.skuName}) ×${item.quantity}`)
          .join('；')
      },
    },
    {
      title: t('ecommerce.payAmount'),
      key: 'payAmount',
      width: 110,
      render(row) {
        return `¥${Number(row.payAmount ?? 0).toFixed(2)}`
      },
    },
    {
      title: t('ecommerce.orderStatus'),
      key: 'status',
      width: 120,
      render(row) {
        return renderOrderStatusTag(row.status, t)
      },
    },
    {
      title: t('ecommerce.logisticsInfo'),
      key: 'logistics',
      width: 180,
      render(row) {
        if (!row.logistics) {
          return '-'
        }
        return h('div', { class: 'flex items-center gap-2' }, [
          renderLogisticsStatusTag(row.logistics.status, t),
          h('span', { class: 'text-xs text-gray-500' }, row.logistics.carrierName),
        ])
      },
    },
    {
      title: t('ecommerce.receiverInfo'),
      key: 'receiverName',
      width: 180,
      ellipsis: { tooltip: true },
      render(row) {
        return `${row.receiverName} (${row.receiverPhone})`
      },
    },
    {
      title: t('common.createTime'),
      key: 'createTime',
      width: 170,
    },
  ]
}
