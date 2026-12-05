import { http } from '@/utils/http/axios'

export interface KbSearchParams {
  title?: string
  ownerName?: string
  isPublic?: boolean
  bizCategory?: string
  minItemCount?: number
  minEmbeddingCount?: number
}

function search(data: KbSearchParams, params: { current: number; size: number }) {
  return http.request({
    url: `/admin/kb/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function getInfo(uuid: string) {
  return http.request({
    url: `/admin/kb/info/${uuid}`,
    method: 'get',
  })
}

function saveOrUpdate(data: Record<string, any>) {
  return http.request({
    url: '/admin/kb/saveOrUpdate',
    method: 'post',
    data,
  })
}

function edit(data: Record<string, any>) {
  return http.request({
    url: '/admin/kb/edit',
    method: 'post',
    data,
  })
}

function deleteOne(uuid: string) {
  return http.request({
    url: `/admin/kb/del/${uuid}`,
    method: 'post',
  })
}

function indexItems(uuids: string[], indexTypes: string[]) {
  return http.request({
    url: '/admin/kb/item/indexing-list',
    method: 'post',
    data: { uuids, indexTypes },
    timeout: 60000,
  })
}

function checkIndexing(kbUuid?: string) {
  const qs = kbUuid ? `?kbUuid=${encodeURIComponent(kbUuid)}` : ''
  return http.request({
    url: `/admin/kb/indexing/check${qs}`,
    method: 'get',
  })
}

function rebuild(kbUuid: string, indexType: 'embedding' | 'graphical') {
  return http.request({
    url: `/admin/kb/rebuild/${kbUuid}?indexType=${encodeURIComponent(indexType)}`,
    method: 'post',
    timeout: 60000,
  })
}

function indexingAll(kbUuid: string, indexTypes: string[]) {
  return http.request({
    url: `/admin/kb/indexing/${kbUuid}?indexTypes=${encodeURIComponent(indexTypes.join(','))}`,
    method: 'post',
    timeout: 60000,
  })
}

export default {
  search,
  getInfo,
  saveOrUpdate,
  edit,
  deleteOne,
  indexItems,
  checkIndexing,
  rebuild,
  indexingAll,
}
