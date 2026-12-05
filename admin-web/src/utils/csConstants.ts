import { t } from '@/locales'

export const TOKEN_ESTIMATOR = [
  { label: 'OpenAI (cl100k)', value: 'openai' },
  { label: '通义千问 (Qwen)', value: 'qwen' },
  { label: 'HuggingFace', value: 'huggingface' },
]

export const SPLIT_STRATEGY = [
  { label: '递归分段 (recursive)', value: 'recursive' },
  { label: '按段落 (paragraph)', value: 'paragraph' },
  { label: '按行 (line)', value: 'line' },
  { label: '按句 (sentence)', value: 'sentence' },
  { label: '自定义分隔符 (custom)', value: 'custom' },
]

export type KbBizCategory = 'PRODUCT' | 'POLICY' | 'PROMOTION' | 'FAQ'

export function getKbBizCategoryOptions() {
  return [
    { label: t('knowledgeBase.bizCategoryProduct'), value: 'PRODUCT' as KbBizCategory },
    { label: t('knowledgeBase.bizCategoryPolicy'), value: 'POLICY' as KbBizCategory },
    { label: t('knowledgeBase.bizCategoryPromotion'), value: 'PROMOTION' as KbBizCategory },
    { label: t('knowledgeBase.bizCategoryFaq'), value: 'FAQ' as KbBizCategory },
  ]
}

export function getKbBizCategoryTagType(
  category?: string
): 'info' | 'success' | 'warning' | 'default' {
  switch ((category || '').toUpperCase()) {
    case 'PRODUCT':
      return 'info'
    case 'POLICY':
      return 'success'
    case 'PROMOTION':
      return 'warning'
    default:
      return 'default'
  }
}

export function getKbBizCategoryLabel(category?: string): string {
  switch ((category || '').toUpperCase()) {
    case 'PRODUCT':
      return t('knowledgeBase.bizCategoryProduct')
    case 'POLICY':
      return t('knowledgeBase.bizCategoryPolicy')
    case 'PROMOTION':
      return t('knowledgeBase.bizCategoryPromotion')
    case 'FAQ':
      return t('knowledgeBase.bizCategoryFaq')
    default:
      return category || '-'
  }
}

export const GOOGLE_LANGUAGE_OPTIONS = [
  { label: 'Chinese (Simplified)', value: 'zh-cn' },
  { label: 'Chinese (Traditional)', value: 'zh-tw' },
  { label: 'English', value: 'en' },
  { label: 'Japanese', value: 'ja' },
  { label: 'Korean', value: 'ko' },
  { label: 'French', value: 'fr' },
  { label: 'German', value: 'de' },
  { label: 'Spanish', value: 'es' },
]

export const GOOGLE_COUNTRY_OPTIONS = [
  { label: 'China', value: 'cn' },
  { label: 'United States', value: 'us' },
  { label: 'Hong Kong', value: 'hk' },
  { label: 'Taiwan', value: 'tw' },
  { label: 'Japan', value: 'jp' },
  { label: 'Singapore', value: 'sg' },
  { label: 'United Kingdom', value: 'uk' },
]
