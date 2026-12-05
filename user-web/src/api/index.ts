import { EventStreamContentType, fetchEventSource } from '@microsoft/fetch-event-source'
import { get, post } from '@/utils/request'
import { useAuthStore, useUserStore } from '@/store'
import { t } from '@/locales'

class FatalError extends Error { }

function getSysConfig<T = any>() {
  return get<T>({
    url: '/sys/config/public/info',
  })
}

function fetchUserConfig<T = any>() {
  return get<T>({
    url: '/user/config',
  })
}

function fetchCharacters<T = any>() {
  return get<T>({
    url: '/character/list',
  })
}

function characterAdd<T = any>(params: { title: string; remark: string; aiSystemMessage: string }) {
  return post<T>({
    url: '/character/add',
    data: {
      ...params,
    },
  })
}

function characterEdit<T = any>(uuid: string, params: Partial<Chat.Character>) {
  return post<T>({
    url: `/character/edit/${uuid}`,
    data: {
      ...params,
    },
  })
}

function characterToggleUsingContext<T = any>(uuid: string, usingContext: boolean) {
  return post<T>({
    url: `/character/edit/${uuid}`,
    data: {
      understandContextEnable: usingContext,
    },
  })
}

function characterToggleThinking<T = any>(uuid: string, isEnableThinking: boolean) {
  return post<T>({
    url: `/character/edit/${uuid}`,
    data: {
      isEnableThinking,
    },
  })
}

function characterDel<T = any>(uuid: string) {
  return post<T>({
    url: `/character/del/${uuid}`,
  })
}

function searchPresetCharacters<T = any>(keyword = '') {
  return post<T>({
    url: '/character-preset/search?currentPage=1&pageSize=100',
    data: {
      keyword,
    },
  })
}

// 搜索会话与预设会话关联关系
function listCharacterPresetRels<T = any>() {
  return get<T>({
    url: '/character-preset-rel/mine?limit=100',
  })
}

function characterAddByPreset<T = any>(params: { presetCharacterUuid: string }) {
  return post<T>({
    url: `/character/addByPreset?presetUuid=${params.presetCharacterUuid}`,
  })
}

function fetchMessages<T = any>(characterUuid: string, maxMsgUuid: string, pageSize: number) {
  return get<T>({
    url: `/character/${characterUuid}?maxMsgUuid=${maxMsgUuid}&pageSize=${pageSize}`,
  })
}

function commonSseProcess(
  url: string,
  params: {
    options: any
    signal?: AbortSignal
    startCallback: (chunk: string) => void
    thinkingDataReceived: (chunk: string) => void
    messageReceived: (chunk: string, eventName: string) => void
    audioDataReceived?: (chunk: string) => void
    stateChanged?: (state: string) => void
    toolCallReceived?: (data: { toolName: string; durationMs: number; success: boolean }) => void
    doneCallback: (chunk: string) => void
    errorCallback: (error: string) => void
  },
) {
  fetchEventSource(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Authorization': useAuthStore().token,
    },
    signal: params.signal,
    body: JSON.stringify({
      ...params.options,
    }),
    async onopen(response) {
      if (response.ok && response.headers.get('content-type') === EventStreamContentType) {
        // everything's good
      } else if (response.status === 401) {
        console.log(t('api.noPermission'))
        const authStore = useAuthStore()
        authStore.removeToken()
        const userStore = useUserStore()
        userStore.resetUserInfo()
        throw new FatalError(t('api.noPermission'))
      } else {
        console.log('response', response)
        throw new FatalError()
      }
    },
    onmessage(eventMessage) {
      if (eventMessage.event === '[START]') {
        params.startCallback(eventMessage.data)
        return
      } else if (eventMessage.event === '[ERROR]') {
        console.log(`error:${eventMessage}`)
        params.errorCallback(eventMessage.data)
        return
      } else if (eventMessage.event === '[DONE]') {
        params.doneCallback(eventMessage.data)
        return
      } else if (eventMessage.event === '[AUDIO]') {
        params.audioDataReceived && params.audioDataReceived(eventMessage.data)
        return
      } else if (eventMessage.event === '[THINKING]') {
        params.thinkingDataReceived && params.thinkingDataReceived(eventMessage.data)
        return
      } else if (eventMessage.event === '[STATE_CHANGED]') {
        params.stateChanged && params.stateChanged(eventMessage.data)
        return
      } else if (eventMessage.event === '[TOOL_CALL]') {
        try {
          params.toolCallReceived && params.toolCallReceived(JSON.parse(eventMessage.data))
        } catch (e) {
          console.warn('[TOOL_CALL] parse error', e)
        }
        return
      }
      // 会自动处理后端返回内容的首个空格，需在后端的返回内容前多加个空格，相关源码：https://github.com/Azure/fetch-event-source/blob/45ac3cfffd30b05b79fbf95c21e67d4ef59aa56a/src/parse.ts#L129-L133
      params.messageReceived(eventMessage.data, eventMessage.event ? eventMessage.event : '')
    },
    onerror(error) {
      console.log(`sse error:${error}`)
      params.errorCallback(error)
      throw error
    },
    openWhenHidden: true,
  })
}

function sseProcess(params: {
  options: { prompt?: string; characterUuid?: string; parentMessageId?: string; regenerateQuestionUuid?: string; modelName?: String; modelPlatform?: string; imageUrls?: string[]; audioUuid?: string; audioDuration?: number }
  signal?: AbortSignal
  startCallback: (chunk: string) => void
  messageReceived: (chunk: string, eventName?: string) => void
  thinkingDataReceived: (chunk: string) => void
  audioDataReceived?: (pcmPart: any) => void
  stateChanged?: (state: string) => void
  toolCallReceived?: (data: { toolName: string; durationMs: number; success: boolean }) => void
  doneCallback: (chunk: string) => void
  errorCallback: (error: string) => void
}) {
  commonSseProcess('/api/character/chat/process', params)
}

function login<T>(email: string, password: string, captchaId: string, captchaCode: string) {
  return post<T>({
    url: '/auth/login',
    data: { email, password, captchaId, captchaCode },
  })
}

function register<T>(email: string, password: string, captchaId: string, captchaCode: string) {
  return post<T>({
    url: '/auth/register',
    data: { email, password, captchaId, captchaCode },
  })
}

function logout<T>() {
  return post<T>({
    url: '/user/logout',
  })
}

function userEdit<T>(config: User.Config) {
  return post<T>({
    url: '/user/edit',
    data: config,
  })
}

function passwordReset<T>() {
  return post<T>({
    url: '/auth/password/reset',
  })
}

function passwordFind<T>(email: string) {
  return post<T>({
    url: `/auth/password/forgot?email=${email}`,
  })
}

function loadSearchEngines<T>() {
  return get<T>({
    url: '/auth/search-engine/list',
  })
}

function modifyPassword<T>(oldPassword: string, newPassword: string) {
  return post<T>({
    url: '/user/password/modify',
    data: { oldPassword, newPassword },
  })
}

function searchPrompts<T>(currentPage: number, pageSize: number, keyword?: string) {
  const search = keyword === undefined ? '' : `keyword=${keyword}&`
  return get<T>({
    url: `/prompt/my/search?${search}currentPage=${currentPage}&pageSize=${pageSize}`,
  })
}

function promptAutocomplete<T>(keyword: string) {
  const search = keyword === undefined ? '' : `keyword=${keyword}`
  return get<T>({
    url: `/prompt/my/autocomplete?${search}`,
  })
}

function promptsSave<T>(prompts: { act: string; prompt: string }[]) {
  return post<T>({
    url: '/prompt/save',
    data: { prompts },
  })
}

function promptDel<T>(id: number) {
  return post<T>({
    url: `/prompt/del/${id}`,
  })
}

function promptEdit<T>(id: number, title: string, remark: string) {
  return post<T>({
    url: `/prompt/edit/${id}`,
    data: { title, remark },
  })
}

function fileUpload<T = any>(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return post<T>({
    url: '/file/upload',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data',
    },
  })
}

function fileDel<T = any>(uuid: string) {
  return post<T>({
    url: `/file/del/${uuid}`,
  })
}

function messageDel<T = any>(uuid: string) {
  return post<T>({
    url: `/character/message/del/${uuid}`,
  })
}

function messageTextByAudio<T = any>(audioUuid: string) {
  return get<T>({
    url: `/character/message/text/${audioUuid}`,
  })
}

function memoryEmbeddingRef<T = any>(msgUuid: string) {
  return get<T>({
    url: `/character/message/memory-embedding-ref/${msgUuid}`,
  })
}

function knowledgeEmbeddingRef<T = any>(msgUuid: string) {
  return get<T>({
    url: `/character/message/knowledge-embedding-ref/${msgUuid}`,
  })
}

function messageGraphRef<T = any>(msgUuid: string) {
  return get<T>({
    url: `/character/message/graph-ref/${msgUuid}`,
  })
}

function knowledgeBaseSearchMine<T>(keyword: string, currentPage: number, pageSize: number, includeOthersPublic?: boolean) {
  const search = keyword === undefined ? '' : `keyword=${keyword}&`
  const includePublic = includeOthersPublic ? '&includeOthersPublic=true' : ''
  return get<T>({
    url: `/knowledge-base/mine/search?${search}currentPage=${currentPage}&pageSize=${pageSize}${includePublic}`,
  })
}

function loadLLMs<T = any>() {
  return get<T>({
    url: '/model/llms',
  })
}

function userMcpList<T = any>(currentPage: number, pageSize: number) {
  return get<T>({
    url: `/user/mcp/list?currentPage=${currentPage}&pageSize=${pageSize}`,
  })
}

// External API Key management (resource-level)
function extApiKeyGenerate<T = any>(type: string, uuid: string) {
  return post<T>({ url: `/external-api-key/${type}/${uuid}` })
}
function extApiKeyInfo<T = any>(type: string, uuid: string) {
  return get<T>({ url: `/external-api-key/${type}/${uuid}` })
}
function extApiKeyReveal<T = any>(type: string, uuid: string) {
  return post<T>({ url: `/external-api-key/${type}/${uuid}/reveal` })
}

export default {
  getSysConfig,
  login,
  register,
  logout,
  passwordReset,
  passwordFind,
  modifyPassword,
  fetchUserConfig,
  userEdit,
  fetchCharacters,
  characterAdd,
  characterAddByPreset,
  characterEdit,
  characterToggleUsingContext,
  characterToggleThinking,
  characterDel,
  searchPresetCharacters,
  listCharacterPresetRels,
  fetchMessages,
  sseProcess,
  searchPrompts,
  promptsSave,
  promptDel,
  promptEdit,
  promptAutocomplete,
  fileUpload,
  fileDel,
  messageDel,
  messageTextByAudio,
  memoryEmbeddingRef,
  knowledgeEmbeddingRef,
  messageGraphRef,
  knowledgeBaseSearchMine,
  loadSearchEngines,
  loadLLMs,
  userMcpList,
  extApiKeyGenerate,
  extApiKeyInfo,
  extApiKeyReveal,
}
