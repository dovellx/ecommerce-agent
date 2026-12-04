import { h } from 'vue'
import { NTag } from 'naive-ui'
import { BasicColumn } from '@/components/Table'
import { useI18n } from '@/locales'
import { EcAfterSaleData } from '@/api/ecommerce'

export function getAfterSaleTypeLabel(type: string, t: (key: string) => string): string {
  switch (type) {
    case 'REFUND_ONLY':
      return t('ecommerce.afterSaleTypeRefundOnly')
    case 'RETURN_REFUND':
      return t('ecommerce.afterSaleTypeReturnRefund')
    case 'EXCHANGE':
      return t('ecommerce.afterSaleTypeExchange')
    default:
      return type
  }
}

export function renderAfterSaleStatusTag(status: string, t: (key: string) => string) {
  const map: Record<
    string,
    { type: 'default' | 'info' | 'success' | 'warning' | 'error'; label: string }
  > = {
    PENDING_REVIEW: { type: 'warning', label: t('ecommerce.afterSaleStatusPending') },
    APPROVED: { type: 'info', label: t('ecommerce.afterSaleStatusApproved') },
    RETURNING: { type: 'info', label: t('ecommerce.afterSaleStatusReturning') },
    REFUNDED: { type: 'success', label: t('ecommerce.afterSaleStatusRefunded') },
    REJECTED: { type: 'error', label: t('ecommerce.afterSaleStatusRejected') },
  }
  const meta = map[status] || { type: 'default', label: status }
  return h(NTag, { type: meta.type, size: 'small' }, { default: () => meta.label })
}

export function getColumns(): BasicColumn<EcAfterSaleData>[] {
  const { t } = useI18n()
  return [
    {
      title: t('ecommerce.afterSaleNo'),
      key: 'afterSaleNo',
      width: 170,
    },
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
      title: t('ecommerce.afterSaleType'),
      key: 'type',
      width: 110,
      render(row) {
        return getAfterSaleTypeLabel(row.type, t)
      },
    },
    {
      title: t('ecommerce.refundAmount'),
      key: 'refundAmount',
      width: 110,
      render(row) {
        return `¥${Number(row.refundAmount ?? 0).toFixed(2)}`
      },
    },
    {
      title: t('ecommerce.afterSaleStatus'),
      key: 'status',
      width: 110,
      render(row) {
        return renderAfterSaleStatusTag(row.status, t)
      },
    },
    {
      title: t('ecommerce.applyReason'),
      key: 'reason',
      width: 240,
      ellipsis: { tooltip: true },
    },
    {
      title: t('ecommerce.auditRemark'),
      key: 'auditRemark',
      width: 220,
      ellipsis: { tooltip: true },
    },
    {
      title: t('common.createTime'),
      key: 'createTime',
      width: 170,
    },
  ]
}
