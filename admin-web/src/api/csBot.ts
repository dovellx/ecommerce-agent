import { http } from '@/utils/http/axios'

export interface CsHandoffPolicyDto {
  lowScoreThreshold: number
  faqFastThreshold: number
  maxConsecutiveDislikes: number
  enableSentimentHandoff: boolean
  highValueRefundThreshold: number
  explicitKeywords: string[]
}

export interface CsGuardrailConfigDto {
  enableSensitiveFilter: boolean
  strictPolicyGrounding: boolean
  sensitiveWords: string[]
  forbiddenPromises: string[]
}

export interface CsBotAdminDto {
  uuid: string
  name: string
  avatar: string
  welcomeMessage: string
  quickQuestions: string[]
  systemPrompt: string
  chatModelId: number
  chatModelName?: string
  chatModelTitle?: string
  fastModelId: number
  fastModelName?: string
  fastModelTitle?: string
  kbUuids: string[]
  toolCodes: string[]
  afterSaleWorkflowUuid: string
  afterSaleWorkflowTitle?: string
  handoffPolicy: CsHandoffPolicyDto
  guardrailConfig: CsGuardrailConfigDto
  isDefault: boolean
  isEnable: boolean
  instructionCount: number
  createTime?: string
  updateTime?: string
}

export interface CsBotSaveReq {
  uuid?: string
  name: string
  avatar?: string
  welcomeMessage?: string
  quickQuestions?: string[]
  systemPrompt?: string
  chatModelId?: number
  fastModelId?: number
  kbUuids?: string[]
  toolCodes?: string[]
  afterSaleWorkflowUuid?: string
  handoffPolicy?: CsHandoffPolicyDto
  guardrailConfig?: CsGuardrailConfigDto
  isDefault?: boolean
  isEnable?: boolean
}

export interface CsToolDescriptor {
  toolCode: string
  name: string
  description: string
  readOnly: boolean
  requiresBuyerBinding: boolean
  requiresConfirmation: boolean
  portMethod: string
  llmParameters: string[]
}

export interface CsSelectableModel {
  id: number
  name: string
  title: string
  type: string
  platform: string
  isFree: boolean
  isEnable: boolean
  inputTypes: string
  supportsVision: boolean
  isSupportWebSearch: boolean
  isReasoner: boolean
  healthStatus: string
}

export interface CsBotInstruction {
  uuid: string
  botUuid: string
  content: string
  createTime?: string
  updateTime?: string
}

function listBots() {
  return http.request({
    url: '/admin/cs/bots',
    method: 'get',
  })
}

function getBotDetail(botUuid: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}`,
    method: 'get',
  })
}

function saveBot(data: CsBotSaveReq) {
  return http.request({
    url: '/admin/cs/bots/save',
    method: 'post',
    data,
  })
}

function setBotEnable(botUuid: string, isEnable: boolean) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/enable?isEnable=${isEnable}`,
    method: 'post',
  })
}

function setDefaultBot(botUuid: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/default`,
    method: 'post',
  })
}

function deleteBot(botUuid: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/del`,
    method: 'post',
  })
}

function listSystemTools() {
  return http.request({
    url: '/admin/cs/tools',
    method: 'get',
  })
}

function listSelectableModels(type?: string, onlyEnabled = true) {
  const qs = new URLSearchParams()
  if (type) qs.set('type', type)
  qs.set('onlyEnabled', String(onlyEnabled))
  return http.request({
    url: `/admin/cs/models?${qs.toString()}`,
    method: 'get',
  })
}

function listBotInstructions(botUuid: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/instructions`,
    method: 'get',
  })
}

function addBotInstruction(botUuid: string, content: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/instructions`,
    method: 'post',
    data: { content },
  })
}

function updateBotInstruction(botUuid: string, instructionUuid: string, content: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/instructions/${instructionUuid}/update`,
    method: 'post',
    data: { content },
  })
}

function deleteBotInstruction(botUuid: string, instructionUuid: string) {
  return http.request({
    url: `/admin/cs/bots/${botUuid}/instructions/${instructionUuid}/del`,
    method: 'post',
  })
}

function reindexKb(kbUuid: string) {
  return http.request({
    url: `/admin/cs/kb/${kbUuid}/reindex`,
    method: 'post',
    timeout: 60000,
  })
}

function uploadFile(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return http.request({
    url: '/admin/file/upload',
    method: 'post',
    data: formData,
    timeout: 60000,
  })
}

function uploadImage(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return http.request({
    url: '/admin/file/image/upload',
    method: 'post',
    data: formData,
    timeout: 60000,
  })
}

export default {
  listBots,
  getBotDetail,
  saveBot,
  setBotEnable,
  setDefaultBot,
  deleteBot,
  listSystemTools,
  listSelectableModels,
  listBotInstructions,
  addBotInstruction,
  updateBotInstruction,
  deleteBotInstruction,
  reindexKb,
  uploadFile,
  uploadImage,
}
