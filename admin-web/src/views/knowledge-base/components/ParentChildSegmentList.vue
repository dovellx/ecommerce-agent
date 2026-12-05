<script lang="ts" setup>
  import { computed, h } from 'vue'
  import type { DataTableColumns } from 'naive-ui'
  import {
    NButton,
    NCollapse,
    NCollapseItem,
    NDataTable,
    NEmpty,
    NIcon,
    NPagination,
  } from 'naive-ui'
  import { CheckCircleFilled } from '@vicons/antd'
  import { t } from '@/locales'
  import {
    KbSegment,
    KbSegmentChildChunk,
    segmentDriftVisible,
    segmentStatusMeta,
  } from './segment-status'
  import ExpandableText from './ExpandableText.vue'

  const props = defineProps<{
    segments: KbSegment[]
    page: number
    pageSize: number
    itemCount: number
    loading: boolean
  }>()

  const emit = defineEmits<{
    (e: 'editSegment', seg: KbSegment): void
    (e: 'editChild', child: KbSegmentChildChunk): void
    (e: 'addChild', parentSegmentId: string): void
    (e: 'deleteChild', uuid: string): void
    (e: 'deleteSegment', uuid: string): void
    (e: 'toggleStatus', seg: KbSegment): void
    (e: 'rechunk', seg: KbSegment): void
    (e: 'retry', seg: KbSegment): void
    (e: 'repair', seg: KbSegment): void
    (e: 'update:page', page: number): void
  }>()

  function truncated(text: string, len = 80) {
    return text.length > len ? `${text.substring(0, len)}...` : text
  }

  function metaOf(seg: KbSegment) {
    return segmentStatusMeta(seg)
  }

  const childColumns = computed<DataTableColumns<KbSegmentChildChunk>>(() => [
    {
      title: '#',
      key: 'position',
      width: 50,
      render: (row) => row.position + 1,
    },
    {
      title: '子块内容',
      key: 'content',
      render: (row) => h(ExpandableText, { text: row.content, lines: 3 }),
    },
    {
      title: t('columns.wordCount'),
      key: 'wordCount',
      width: 90,
    },
    {
      title: t('common.action'),
      key: 'actions',
      width: 110,
      render: (row) =>
        h('div', { class: 'flex items-center gap-2' }, [
          h(
            NButton,
            { text: true, type: 'primary', size: 'tiny', onClick: () => emit('editChild', row) },
            { default: () => t('common.edit') }
          ),
          h(
            NButton,
            {
              text: true,
              type: 'error',
              size: 'tiny',
              onClick: () => emit('deleteChild', row.uuid),
            },
            { default: () => t('common.delete') }
          ),
        ]),
    },
  ])
</script>

<template>
  <div :style="props.loading ? 'opacity:0.6;pointer-events:none;' : ''">
    <NEmpty v-if="props.segments.length === 0" description="暂无分段数据" style="margin: 32px 0" />
    <NCollapse v-else>
      <NCollapseItem v-for="seg in props.segments" :key="seg.uuid" :name="seg.uuid">
        <template #header>
          <div class="pc-header">
            <span class="pc-seq">{{ seg.position + 1 }}</span>
            <span class="pc-preview">{{ truncated(seg.content, 80) }}</span>
            <span v-if="metaOf(seg).iconCheck" class="pc-status" :title="metaOf(seg).title">
              <NIcon :size="14" color="#18a058">
                <CheckCircleFilled />
              </NIcon>
            </span>
            <span
              v-else
              class="pc-status"
              :title="metaOf(seg).title"
              :style="{
                fontSize: '12px',
                color: metaOf(seg).color,
                opacity: metaOf(seg).muted ? 0.55 : 1,
                cursor: metaOf(seg).retryable ? 'pointer' : 'default',
              }"
              @click.stop="metaOf(seg).retryable && emit('retry', seg)"
            >
              {{ metaOf(seg).text }}
            </span>
            <span
              v-if="segmentDriftVisible(seg)"
              class="pc-drift"
              @click.stop="emit('repair', seg)"
            >
              修复向量
            </span>
          </div>
        </template>
        <div class="pc-body">
          <div class="pc-parent">
            {{ seg.content }}
          </div>
          <div class="pc-meta">
            <span>命中次数: {{ seg.hitCount }}</span>
            <span>字数: {{ seg.wordCount }}</span>
          </div>
          <div class="pc-actions">
            <NButton
              v-if="seg.isEnabled !== false"
              text
              type="primary"
              size="tiny"
              @click="emit('addChild', seg.id)"
            >
              + 新增子块
            </NButton>
            <NButton
              v-if="seg.isEnabled !== false"
              text
              type="primary"
              size="tiny"
              @click="emit('rechunk', seg)"
            >
              重新切分子块
            </NButton>
            <NButton text type="primary" size="tiny" @click="emit('editSegment', seg)">
              编辑父段
            </NButton>
            <NButton text type="primary" size="tiny" @click="emit('toggleStatus', seg)">
              {{ seg.isEnabled === false ? '启用父段' : '停用父段' }}
            </NButton>
            <NButton text type="error" size="tiny" @click="emit('deleteSegment', seg.uuid)">
              删除父段
            </NButton>
          </div>
          <NDataTable
            size="small"
            :columns="childColumns"
            :data="seg.children || []"
            :row-key="(row: KbSegmentChildChunk) => row.uuid"
            :bordered="true"
            :single-line="false"
          />
        </div>
      </NCollapseItem>
    </NCollapse>
    <NPagination
      v-if="props.itemCount > props.pageSize"
      style="margin-top: 12px; display: flex; justify-content: flex-end"
      :page="props.page"
      :item-count="props.itemCount"
      :page-size="props.pageSize"
      :prefix="() => t('table.totalCount', { count: props.itemCount })"
      @update:page="(p: number) => emit('update:page', p)"
    />
  </div>
</template>

<style scoped>
  .pc-header {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    width: 100%;
    padding-right: 8px;
  }
  .pc-seq {
    flex-shrink: 0;
    font-size: 12px;
    opacity: 0.55;
    min-width: 18px;
    text-align: right;
  }
  .pc-preview {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .pc-status {
    flex-shrink: 0;
    display: inline-flex;
    align-items: center;
  }
  .pc-drift {
    flex-shrink: 0;
    font-size: 12px;
    color: #d03050;
    cursor: pointer;
  }
  .pc-body {
    display: flex;
    flex-direction: column;
    gap: 8px;
    padding: 4px 0 8px;
  }
  .pc-parent {
    white-space: pre-wrap;
    word-break: break-all;
    font-size: 13px;
  }
  .pc-meta {
    display: flex;
    gap: 16px;
    font-size: 12px;
    opacity: 0.55;
  }
  .pc-actions {
    display: flex;
    gap: 12px;
  }
</style>
