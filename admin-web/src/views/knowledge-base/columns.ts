import { h } from 'vue'
import { NTag } from 'naive-ui'
import { BasicColumn } from '@/components/Table'
import { useI18n } from '@/locales'
import { wrapTableTitle } from '@/utils'
import { getKbBizCategoryLabel, getKbBizCategoryTagType } from '@/utils/csConstants'

export interface KbInfoData {
  id: number
  uuid: string
  title: string
  remark: string
  bizCategory: string
  ownerUuid: string
  ownerName: string
  isPublic: boolean
  isStrict: boolean
  starCount: number
  itemCount: number
  embeddingCount: number
  ingestMaxOverlapSize: number
  ingestSplitStrategy: string
  ingestMaxSegmentSize: number
  ingestCustomSeparator: string
  ingestModelId: number
  ingestModelName: string
  ingestTokenEstimator: string
  retrieveMaxResults: number
  retrieveMinScore: number
  queryLlmTemperature: number
  querySystemMessage: string
  createTime: string
  updateTime: string
}

export function getColumns(): BasicColumn<KbInfoData>[] {
  const { t } = useI18n()
  return [
    {
      title: t('columns.name'),
      key: 'title',
      width: 200,
      ellipsis: true,
    },
    {
      title: t('knowledgeBase.bizCategory'),
      key: 'bizCategory',
      width: 150,
      render(row) {
        return h(
          NTag,
          { size: 'small', type: getKbBizCategoryTagType(row.bizCategory), bordered: false },
          { default: () => getKbBizCategoryLabel(row.bizCategory) }
        )
      },
    },
    {
      title: t('columns.itemCount'),
      key: 'itemCount',
      width: 80,
    },
    {
      title: t('columns.embeddingCount'),
      key: 'embeddingCount',
      width: 90,
    },
    {
      title: t('columns.isPublic'),
      key: 'isPublic',
      width: 80,
      render(row) {
        return h(
          NTag,
          { size: 'small', type: row.isPublic ? 'success' : 'default', bordered: false },
          { default: () => (row.isPublic ? t('common.yes') : t('common.no')) }
        )
      },
    },
    {
      title: t('columns.ownerName'),
      key: 'ownerName',
      width: 130,
    },
    {
      key: 'ingestSplitStrategy',
      width: 100,
      title(_column) {
        return wrapTableTitle(t('columns.ingestSplitStrategy'))
      },
    },
    {
      key: 'ingestMaxSegmentSize',
      width: 100,
      title(_column) {
        return wrapTableTitle(t('columns.ingestMaxSegmentSize'))
      },
    },
    {
      key: 'ingestModelName',
      width: 160,
      title(_column) {
        return wrapTableTitle(t('columns.ingestModelName'))
      },
    },
    {
      key: 'retrieveMaxResults',
      width: 100,
      title(_column) {
        return wrapTableTitle(t('columns.retrieveMaxResults'))
      },
    },
    {
      key: 'retrieveMinScore',
      width: 100,
      title(_column) {
        return wrapTableTitle(t('columns.retrieveMinScore'))
      },
    },
    {
      title: t('columns.updateTime'),
      key: 'updateTime',
      width: 170,
    },
  ]
}
