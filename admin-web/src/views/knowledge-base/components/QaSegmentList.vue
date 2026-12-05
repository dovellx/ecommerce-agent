<script lang="ts" setup>
  import { computed, h } from 'vue'
  import type { DataTableColumns } from 'naive-ui'
  import { NButton, NDataTable, NIcon, NTooltip } from 'naive-ui'
  import { QuestionCircleOutlined } from '@vicons/antd'
  import { t } from '@/locales'
  import { createStatusColumn, KbSegment } from './segment-status'
  import ExpandableText from './ExpandableText.vue'

  const props = defineProps<{
    segments: KbSegment[]
    page: number
    pageSize: number
    itemCount: number
    loading: boolean
    maxHeight?: number
  }>()

  const emit = defineEmits<{
    (e: 'editPair', seg: KbSegment): void
    (e: 'toggleStatus', seg: KbSegment): void
    (e: 'deleteSegment', uuid: string): void
    (e: 'retry', seg: KbSegment): void
    (e: 'repair', seg: KbSegment): void
    (e: 'update:page', page: number): void
  }>()

  function truncated(text: string, len = 48) {
    return text.length > len ? `${text.substring(0, len)}...` : text
  }

  const columns = computed<DataTableColumns<KbSegment>>(() => [
    {
      title: '#',
      key: 'position',
      width: 55,
      render: (row) => row.position + 1,
    },
    {
      title: () =>
        h('span', { class: 'flex items-center gap-1' }, [
          h('span', '相似问法集合'),
          h(
            NTooltip,
            { trigger: 'hover' },
            {
              trigger: () =>
                h(
                  NIcon,
                  { size: 14, style: 'cursor: help; opacity: 0.65;' },
                  { default: () => h(QuestionCircleOutlined) }
                ),
              default: () => '一条标准答案可挂载多个相似问法，用于 FAQ 高置信精准快筛与混合检索',
            }
          ),
        ]),
      key: 'questions',
      width: 300,
      render: (row) =>
        h(
          'div',
          { class: 'flex flex-col gap-1' },
          (row.questions || []).map((q) =>
            h('div', { class: 'truncate', title: q.content }, `• ${truncated(q.content, 48)}`)
          )
        ),
    },
    {
      title: '标准答案',
      key: 'content',
      render: (row) => h(ExpandableText, { text: row.content, lines: 3 }),
    },
    {
      title: '命中数',
      key: 'hitCount',
      width: 78,
    },
    {
      title: t('columns.wordCount'),
      key: 'wordCount',
      width: 78,
    },
    createStatusColumn({
      onRetry: (seg) => emit('retry', seg),
      onRepair: (seg) => emit('repair', seg),
    }),
    {
      title: t('common.action'),
      key: 'actions',
      width: 150,
      render: (row) =>
        h('div', { class: 'flex items-center gap-2' }, [
          h(
            NButton,
            { text: true, type: 'primary', size: 'small', onClick: () => emit('editPair', row) },
            { default: () => t('common.edit') }
          ),
          h(
            NButton,
            {
              text: true,
              type: 'primary',
              size: 'small',
              onClick: () => emit('toggleStatus', row),
            },
            { default: () => (row.isEnabled === false ? t('common.enable') : t('common.disable')) }
          ),
          h(
            NButton,
            {
              text: true,
              type: 'error',
              size: 'small',
              onClick: () => emit('deleteSegment', row.uuid),
            },
            { default: () => t('common.delete') }
          ),
        ]),
    },
  ])
</script>

<template>
  <NDataTable
    remote
    :loading="props.loading"
    :max-height="props.maxHeight"
    :columns="columns"
    :data="props.segments"
    :row-key="(row: KbSegment) => row.uuid"
    :pagination="{
      page: props.page,
      pageSize: props.pageSize,
      itemCount: props.itemCount,
      prefix: () => t('table.totalCount', { count: props.itemCount }),
    }"
    :single-line="false"
    :bordered="true"
    @update:page="(p: number) => emit('update:page', p)"
  />
</template>
