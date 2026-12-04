import { h } from 'vue'
import { NTag } from 'naive-ui'
import { BasicColumn } from '@/components/Table'
import { useI18n } from '@/locales'
import { EcProductData } from '@/api/ecommerce'

export function getCategoryLabel(category: string, t: (key: string) => string): string {
  switch (category) {
    case 'DIGITAL':
      return t('ecommerce.catDigital')
    case 'APPAREL':
      return t('ecommerce.catApparel')
    case 'HOME':
      return t('ecommerce.catHome')
    case 'FRESH':
      return t('ecommerce.catFresh')
    case 'BEAUTY':
      return t('ecommerce.catBeauty')
    default:
      return category || t('ecommerce.catOther')
  }
}

export function getProductStatusTag(status: string, t: (key: string) => string) {
  switch (status) {
    case 'ON_SALE':
      return h(
        NTag,
        { type: 'success', size: 'small' },
        { default: () => t('ecommerce.statusOnSale') }
      )
    case 'OUT_OF_STOCK':
      return h(
        NTag,
        { type: 'warning', size: 'small' },
        { default: () => t('ecommerce.statusOutOfStock') }
      )
    case 'OFF_SHELF':
      return h(
        NTag,
        { type: 'default', size: 'small' },
        { default: () => t('ecommerce.statusOffShelf') }
      )
    default:
      return h(NTag, { size: 'small' }, { default: () => status })
  }
}

export function getColumns(): BasicColumn<EcProductData>[] {
  const { t } = useI18n()
  return [
    {
      title: t('ecommerce.spuCode'),
      key: 'spuCode',
      width: 130,
    },
    {
      title: t('ecommerce.productTitle'),
      key: 'title',
      width: 260,
      ellipsis: { tooltip: true },
    },
    {
      title: t('ecommerce.category'),
      key: 'category',
      width: 110,
      render(row) {
        return getCategoryLabel(row.category, t)
      },
    },
    {
      title: t('ecommerce.brand'),
      key: 'brand',
      width: 140,
      ellipsis: { tooltip: true },
    },
    {
      title: t('ecommerce.price'),
      key: 'price',
      width: 110,
      render(row) {
        return `¥${Number(row.price ?? 0).toFixed(2)}`
      },
    },
    {
      title: t('ecommerce.stock'),
      key: 'stock',
      width: 90,
      render(row) {
        const type = row.stock <= 0 ? 'error' : row.stock <= 20 ? 'warning' : 'success'
        return h(
          NTag,
          { type, size: 'small', bordered: false },
          { default: () => String(row.stock ?? 0) }
        )
      },
    },
    {
      title: t('ecommerce.support7DayReturn'),
      key: 'support7dayReturn',
      width: 130,
      render(row) {
        const support = row.support7dayReturn !== false
        return h(
          NTag,
          { type: support ? 'info' : 'error', size: 'small' },
          {
            default: () => (support ? t('ecommerce.support7DayYes') : t('ecommerce.support7DayNo')),
          }
        )
      },
    },
    {
      title: t('common.status'),
      key: 'status',
      width: 100,
      render(row) {
        return getProductStatusTag(row.status, t)
      },
    },
    {
      title: t('common.updateTime'),
      key: 'updateTime',
      width: 170,
    },
  ]
}
