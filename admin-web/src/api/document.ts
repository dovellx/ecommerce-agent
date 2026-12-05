import axios from 'axios'
import { http } from '@/utils/http/axios'
import { useGlobSetting } from '@/hooks/setting'
import { useUser } from '@/store/modules/user'

function search(kbUuid: string, keyword: string, params: { current: number; size: number }) {
  const kb = kbUuid ? `&kbUuid=${encodeURIComponent(kbUuid)}` : ''
  const kw = keyword ? `&keyword=${encodeURIComponent(keyword)}` : ''
  return http.request({
    url: `/admin/document/search?currentPage=${params.current}&pageSize=${params.size}${kb}${kw}`,
    method: 'get',
  })
}

function info(uuid: string) {
  return http.request({
    url: `/admin/document/info/${uuid}`,
    method: 'get',
  })
}

function saveOrUpdate(data: Record<string, any>) {
  return http.request({
    url: '/admin/document/saveOrUpdate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function edit(data: { uuid: string; title: string; brief?: string }) {
  return http.request({
    url: '/admin/document/edit',
    method: 'post',
    data,
  })
}

function deleteOne(uuid: string) {
  return http.request({
    url: `/admin/document/del/${uuid}`,
    method: 'post',
  })
}

function deleteBatch(uuids: string[]) {
  return http.request({
    url: '/admin/document/del-batch',
    method: 'post',
    data: { uuids },
  })
}

function toggleStatus(uuid: string, isEnabled: boolean) {
  return http.request({
    url: '/admin/document/toggle-status',
    method: 'post',
    data: { uuid, isEnabled },
  })
}

function retryIndex(uuid: string) {
  return http.request({
    url: `/admin/document/retryIndex/${uuid}`,
    method: 'post',
    timeout: 60000,
  })
}

function rebuild(uuid: string, indexType: 'embedding' | 'graphical') {
  return http.request({
    url: `/admin/document/rebuild/${uuid}?indexType=${encodeURIComponent(indexType)}`,
    method: 'post',
    timeout: 60000,
  })
}

function indexFailures(uuid: string) {
  return http.request({
    url: `/admin/document/indexFailures/${uuid}`,
    method: 'get',
  })
}

function indexProgress(uuid: string) {
  return http.request({
    url: `/admin/document/indexProgress/${uuid}`,
    method: 'get',
  })
}

function attachment(uuid: string) {
  return http.request({
    url: `/admin/document/attachment/${uuid}`,
    method: 'get',
  })
}

function autoGenerateQa(uuid: string) {
  return http.request({
    url: `/admin/document/autoGenerateQa/${uuid}`,
    method: 'post',
    timeout: 60000,
  })
}

function importQa(docUuid: string, file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return http.request({
    url: `/admin/document/importQa/${docUuid}`,
    method: 'post',
    data: formData,
    timeout: 60000,
  })
}

function uploadQa(kbUuid: string, file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return http.request({
    url: `/admin/document/uploadQa/${kbUuid}`,
    method: 'post',
    data: formData,
    timeout: 60000,
  })
}

async function downloadQaImportTemplate() {
  const globSetting = useGlobSetting()
  const userStore = useUser()
  const resp = await axios.get(`${globSetting.apiUrl}/admin/document/qaImportTemplate`, {
    responseType: 'blob',
    headers: {
      Authorization: userStore.getToken,
    },
  })
  return resp.data as Blob
}

async function loadFileContent(fileUrl: string) {
  const userStore = useUser()
  const resp = await axios.get(fileUrl, {
    responseType: 'text',
    headers: {
      Authorization: userStore.getToken,
    },
  })
  return resp.data as string
}

// Segment & QA Pair APIs
function listSegments(docUuid: string, currentPage: number, pageSize: number) {
  return http.request({
    url: `/admin/document-segment/list/${docUuid}?currentPage=${currentPage}&pageSize=${pageSize}`,
    method: 'get',
  })
}

function saveOrUpdateSegment(data: { id?: string | number; docUuid: string; content: string }) {
  return http.request({
    url: '/admin/document-segment/saveOrUpdate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function saveOrUpdateQaPair(data: {
  docUuid: string
  answerSegmentId: string | number
  answerContent: string
  questions: string[]
}) {
  return http.request({
    url: '/admin/document-segment/qaPair/saveOrUpdate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function saveOrUpdateQuestion(data: {
  id?: string | number
  docUuid: string
  answerSegmentId?: string | number
  answerContent?: string
  content: string
}) {
  return http.request({
    url: '/admin/document-segment/question/saveOrUpdate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function deleteQuestion(uuid: string) {
  return http.request({
    url: `/admin/document-segment/question/del/${uuid}`,
    method: 'post',
  })
}

function saveOrUpdateChild(data: {
  id?: string | number
  docUuid: string
  parentSegmentId?: string | number
  content: string
}) {
  return http.request({
    url: '/admin/document-segment/child/saveOrUpdate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function deleteChild(uuid: string) {
  return http.request({
    url: `/admin/document-segment/child/del/${uuid}`,
    method: 'post',
  })
}

function regenerateChild(data: { id: string | number; docUuid: string }) {
  return http.request({
    url: '/admin/document-segment/child/regenerate',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function deleteSegment(uuid: string) {
  return http.request({
    url: `/admin/document-segment/del/${uuid}`,
    method: 'post',
  })
}

function toggleSegmentStatus(uuid: string, isEnabled: boolean) {
  return http.request({
    url: '/admin/document-segment/toggle-status',
    method: 'post',
    data: { uuid, isEnabled },
    timeout: 60000,
  })
}

function repairSegmentVector(uuid: string) {
  return http.request({
    url: `/admin/document-segment/repairVector/${uuid}`,
    method: 'post',
    timeout: 60000,
  })
}

// Document Knowledge Graph API
function listGraph(
  docUuid: string,
  params?: {
    afterVertex?: string
    afterEdgeSource?: string
    afterEdgeTarget?: string
    limit?: number
  }
) {
  const qs = new URLSearchParams()
  if (params?.afterVertex) qs.set('afterVertex', params.afterVertex)
  if (params?.afterEdgeSource) qs.set('afterEdgeSource', params.afterEdgeSource)
  if (params?.afterEdgeTarget) qs.set('afterEdgeTarget', params.afterEdgeTarget)
  if (params?.limit) qs.set('limit', String(params.limit))
  const suffix = qs.toString() ? `?${qs.toString()}` : ''
  return http.request({
    url: `/admin/knowledge-base-graph/list/${docUuid}${suffix}`,
    method: 'get',
  })
}

export default {
  search,
  info,
  saveOrUpdate,
  edit,
  deleteOne,
  deleteBatch,
  toggleStatus,
  retryIndex,
  rebuild,
  indexFailures,
  indexProgress,
  attachment,
  autoGenerateQa,
  importQa,
  uploadQa,
  downloadQaImportTemplate,
  loadFileContent,
  listSegments,
  saveOrUpdateSegment,
  saveOrUpdateQaPair,
  saveOrUpdateQuestion,
  deleteQuestion,
  saveOrUpdateChild,
  deleteChild,
  regenerateChild,
  deleteSegment,
  toggleSegmentStatus,
  repairSegmentVector,
  listGraph,
}
