import { http } from '@/utils/http/axios'
import { fetchEventSource } from '@microsoft/fetch-event-source'
import { useGlobSetting } from '@/hooks/setting'
import { useUser } from '@/store/modules/user'

function componentSearch(data: { isEnable?: boolean }, params: { current: number; size: number }) {
  return http.request({
    url: `/admin/workflow/component/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function componentAddOrUpdate(data: {
  uuid: string
  title: string
  remark: string
  displayOrder: number
  isEnable: boolean
}) {
  return http.request({
    url: '/admin/workflow/component/addOrUpdate',
    method: 'post',
    data,
  })
}

function componentEnable(params: { uuid: string; isEnable: boolean }) {
  return http.request({
    url: `/admin/workflow/component/enable?uuid=${params.uuid}&isEnable=${params.isEnable}`,
    method: 'post',
  })
}

function componentDel(data: { uuid: string }) {
  return http.request({
    url: `/admin/workflow/component/del/${data.uuid}`,
    method: 'post',
  })
}

function listAvailableComponents() {
  return http.request({
    url: '/admin/workflow/component/list',
    method: 'get',
  })
}

function listOperators() {
  return http.request({
    url: '/admin/workflow/operators',
    method: 'get',
  })
}

function search(
  data: { title?: string; isPublic?: boolean; isEnable?: boolean },
  params: { current: number; size: number }
) {
  return http.request({
    url: `/admin/workflow/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function getInfo(uuid: string) {
  return http.request({
    url: `/admin/workflow/info/${uuid}`,
    method: 'get',
  })
}

function add(data: { title: string; remark?: string; isPublic?: boolean }) {
  return http.request({
    url: '/admin/workflow/add',
    method: 'post',
    data,
  })
}

function copy(wfUuid: string) {
  return http.request({
    url: `/admin/workflow/copy/${wfUuid}`,
    method: 'post',
  })
}

function updateGraph(data: Record<string, any>) {
  return http.request({
    url: '/admin/workflow/update',
    method: 'post',
    data,
    timeout: 60000,
  })
}

function updateBaseInfo(data: { uuid: string; title: string; remark: string; isPublic?: boolean }) {
  return http.request({
    url: '/admin/workflow/base-info/update',
    method: 'post',
    data,
  })
}

function del(uuid: string) {
  return http.request({
    url: `/admin/workflow/del/${uuid}`,
    method: 'post',
  })
}

function setPublic(uuid: string, isPublic: boolean) {
  return http.request({
    url: `/admin/workflow/set-public/${uuid}?isPublic=${isPublic}`,
    method: 'post',
  })
}

function setEnable(params: { uuid: string; isEnable: boolean }) {
  return http.request({
    url: `/admin/workflow/enable?uuid=${encodeURIComponent(params.uuid)}&isEnable=${
      params.isEnable
    }`,
    method: 'post',
  })
}

// Runtime logs & SSE execution
function runtimePage(wfUuid: string, currentPage: number, pageSize: number) {
  return http.request({
    url: `/admin/workflow/runtime/page?wfUuid=${encodeURIComponent(
      wfUuid
    )}&currentPage=${currentPage}&pageSize=${pageSize}`,
    method: 'get',
  })
}

function runtimeNodes(runtimeUuid: string) {
  return http.request({
    url: `/admin/workflow/runtime/nodes/${runtimeUuid}`,
    method: 'get',
  })
}

function runtimeClear(wfUuid: string) {
  return http.request({
    url: `/admin/workflow/runtime/clear?wfUuid=${encodeURIComponent(wfUuid)}`,
    method: 'post',
  })
}

function runtimeDelete(wfRuntimeUuid: string) {
  return http.request({
    url: `/admin/workflow/runtime/del/${wfRuntimeUuid}`,
    method: 'post',
  })
}

export interface WorkflowSseCallbacks {
  signal: AbortSignal
  startCallback: (runtimeJson: string) => void
  messageReceived: (chunk: string, eventName: string) => void
  doneCallback: (chunk: string) => void
  errorCallback: (error: string) => void
}

function runWorkflowSse(
  wfUuid: string,
  inputs: { name: string; content: { title: string; value: any; type: number } }[],
  callbacks: WorkflowSseCallbacks
) {
  const globSetting = useGlobSetting()
  const userStore = useUser()
  return fetchEventSource(`${globSetting.apiUrl}/admin/workflow/run/${wfUuid}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: userStore.getToken,
    },
    body: JSON.stringify({ inputs }),
    signal: callbacks.signal,
    openWhenHidden: true,
    async onopen(response) {
      if (response.ok) return
      const text = await response.text()
      callbacks.errorCallback(text || `HTTP ${response.status}`)
      throw new Error(text || `HTTP ${response.status}`)
    },
    onmessage(event) {
      if (event.event === '[START]') {
        callbacks.startCallback(event.data)
      } else if (event.event === '[DONE]') {
        callbacks.doneCallback(event.data)
      } else if (event.event === '[ERROR]') {
        callbacks.errorCallback(event.data)
      } else {
        callbacks.messageReceived(event.data, event.event || '')
      }
    },
    onerror(err) {
      callbacks.errorCallback(err instanceof Error ? err.message : String(err))
      throw err
    },
  })
}

function resumeWorkflowSse(
  runtimeUuid: string,
  feedbackContent: string,
  callbacks: WorkflowSseCallbacks
) {
  const globSetting = useGlobSetting()
  const userStore = useUser()
  return fetchEventSource(`${globSetting.apiUrl}/admin/workflow/runtime/resume/${runtimeUuid}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: userStore.getToken,
    },
    body: JSON.stringify({ feedbackContent }),
    signal: callbacks.signal,
    openWhenHidden: true,
    async onopen(response) {
      if (response.ok) return
      const text = await response.text()
      callbacks.errorCallback(text || `HTTP ${response.status}`)
      throw new Error(text || `HTTP ${response.status}`)
    },
    onmessage(event) {
      if (event.event === '[START]') {
        callbacks.startCallback(event.data)
      } else if (event.event === '[DONE]') {
        callbacks.doneCallback(event.data)
      } else if (event.event === '[ERROR]') {
        callbacks.errorCallback(event.data)
      } else {
        callbacks.messageReceived(event.data, event.event || '')
      }
    },
    onerror(err) {
      callbacks.errorCallback(err instanceof Error ? err.message : String(err))
      throw err
    },
  })
}

export default {
  componentSearch,
  componentAddOrUpdate,
  componentEnable,
  componentDel,
  listAvailableComponents,
  listOperators,
  search,
  getInfo,
  add,
  copy,
  updateGraph,
  updateBaseInfo,
  del,
  setPublic,
  setEnable,
  runtimePage,
  runtimeNodes,
  runtimeClear,
  runtimeDelete,
  runWorkflowSse,
  resumeWorkflowSse,
}
