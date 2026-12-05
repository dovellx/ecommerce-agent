import { h } from 'vue'
import type { DataTableColumn } from 'naive-ui'
import { NIcon } from 'naive-ui'
import { CheckCircleFilled } from '@vicons/antd'

export interface KbSegmentQuestion {
  id: string
  uuid: string
  answerSegmentId: string
  content: string
  position: number
}

export interface KbSegmentChildChunk {
  id: string
  uuid: string
  parentSegmentId: string
  content: string
  position: number
  wordCount: number
}

export interface KbSegment {
  id: string
  uuid: string
  docUuid: string
  position: number
  content: string
  wordCount: number
  hitCount: number
  isEnabled?: boolean
  embeddingStatus?: string
  graphicalStatus?: string
  failReason?: string
  vectorMissing?: boolean
  questions?: KbSegmentQuestion[]
  children?: KbSegmentChildChunk[]
}

export interface SegmentStatusMeta {
  kind: 'disabled' | 'doing' | 'fail' | 'done' | 'pending'
  text: string
  color: string
  muted: boolean
  iconCheck: boolean
  title: string
  retryable: boolean
}

export function segmentStatusMeta(seg: KbSegment): SegmentStatusMeta {
  if (seg.isEnabled === false) {
    return {
      kind: 'disabled',
      text: '已禁用',
      color: '',
      muted: true,
      iconCheck: false,
      title: '',
      retryable: false,
    }
  }
  switch (seg.embeddingStatus) {
    case 'DOING':
      return {
        kind: 'doing',
        text: '处理中',
        color: '#f0a020',
        muted: false,
        iconCheck: false,
        title: '',
        retryable: false,
      }
    case 'FAIL':
      return {
        kind: 'fail',
        text: '失败(点击重试)',
        color: '#d03050',
        muted: false,
        iconCheck: false,
        title: seg.failReason || '',
        retryable: true,
      }
    case 'DONE':
      return {
        kind: 'done',
        text: '已向量化',
        color: '#18a058',
        muted: false,
        iconCheck: true,
        title: '已向量化',
        retryable: false,
      }
    default:
      return {
        kind: 'pending',
        text: '未向量化',
        color: '',
        muted: true,
        iconCheck: false,
        title: '',
        retryable: false,
      }
  }
}

export function isSegmentRebuilding(seg: KbSegment) {
  return seg.embeddingStatus === 'DOING' || seg.graphicalStatus === 'DOING'
}

export function segmentDriftVisible(seg: KbSegment) {
  return !!seg.vectorMissing && !isSegmentRebuilding(seg)
}

export function createStatusColumn(handlers: {
  onRetry: (seg: KbSegment) => void
  onRepair: (seg: KbSegment) => void
}): DataTableColumn<KbSegment> {
  return {
    title: '向量状态',
    key: 'embeddingStatus',
    width: 130,
    render: (row) => {
      const meta = segmentStatusMeta(row)
      const elements: any[] = []
      if (meta.iconCheck) {
        elements.push(
          h(
            NIcon,
            { size: 15, color: '#18a058', title: meta.title },
            { default: () => h(CheckCircleFilled) }
          )
        )
      } else {
        elements.push(
          h(
            'span',
            {
              style: `font-size:12px;color:${meta.color};${meta.muted ? 'opacity:0.55;' : ''}${
                meta.retryable ? 'cursor:pointer;' : ''
              }`,
              title: meta.title || undefined,
              onClick: meta.retryable ? () => handlers.onRetry(row) : undefined,
            },
            { default: () => meta.text }
          )
        )
      }
      if (segmentDriftVisible(row)) {
        elements.push(
          h(
            'span',
            {
              style: 'font-size:12px;color:#d03050;margin-left:6px;cursor:pointer;',
              onClick: () => handlers.onRepair(row),
            },
            { default: () => '修复向量' }
          )
        )
      }
      return h('div', { class: 'flex items-center' }, { default: () => elements })
    },
  }
}
