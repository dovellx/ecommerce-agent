import { h } from 'vue'
import { NTag } from 'naive-ui'
import { BasicColumn } from '@/components/Table'
import { useI18n } from '@/locales'

export interface Data {
  id: string
  uuid: string
  title: string
  remark: string
  isPublic: boolean
  isEnable: boolean
  userName?: string
  nodes?: any[]
  createTime: string
  updateTime: string
}

export function getColumns(): BasicColumn<Data>[] {
  const { t } = useI18n()
  return [
    {
      title: t('columns.title'),
      key: 'title',
      width: 220,
      render(row) {
        const isAfterSaleSop = row.uuid === '019b8500080070008000000000000001'
        return h('div', { class: 'flex items-center gap-1.5' }, [
          h('span', { class: 'font-medium' }, row.title),
          isAfterSaleSop
            ? h(
                NTag,
                { size: 'tiny', type: 'success', bordered: false },
                { default: () => t('workflow.afterSaleSopBadge') }
              )
            : null,
        ])
      },
    },
    {
      title: t('columns.remark'),
      key: 'remark',
      width: 240,
      ellipsis: true,
    },
    {
      title: '节点数',
      key: 'nodes',
      width: 80,
      render(row) {
        return Array.isArray(row.nodes) ? row.nodes.length : 0
      },
    },
    {
      title: t('columns.isPublic'),
      key: 'isPublic',
      width: 85,
      render(row) {
        return h(
          NTag,
          { size: 'small', type: row.isPublic ? 'info' : 'default', bordered: false },
          { default: () => (row.isPublic ? t('common.yes') : t('common.no')) }
        )
      },
    },
    {
      title: t('columns.isEnable'),
      key: 'isEnable',
      width: 85,
      render(row) {
        return h(
          NTag,
          { size: 'small', type: row.isEnable ? 'success' : 'error', bordered: false },
          { default: () => (row.isEnable ? t('common.yes') : t('common.no')) }
        )
      },
    },
    {
      title: t('columns.userName'),
      key: 'userName',
      width: 110,
    },
    {
      title: t('columns.updateTime'),
      key: 'updateTime',
      width: 165,
    },
  ]
}
