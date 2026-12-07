export function getCurrentDate() {
  const date = new Date()
  const day = date.getDate()
  const month = date.getMonth() + 1
  const year = date.getFullYear()
  return `${year}-${month}-${day}`
}

export function emptyAiModel(): AiModelInfo {
  return {
    modelId: '',
    modelName: '',
    modelTitle: '',
    modelPlatform: '',
    enable: false,
    isFree: false,
    type: 'text',
    inputTypes: 'text',
    isReasoner: false,
    isThinkingClosable: false,
    isSupportWebSearch: false,
    properties: {},
    value: '',
    key: '',
    label: '',
    disabled: false,
  }
}

export function emptyAsrSetting(): AsrSetting {
  return {
    model_name: '',
    platform: '',
    max_record_duration: 60,
    max_file_size: 10 * 1024 * 1024,
  }
}

export function emptyTtsSetting(): TtsSetting {
  return {
    synthesizer_side: 'client',
    model_name: '',
    platform: '',
  }
}

export function emptySysConfigInfo(): SysConfigInfo {
  return {
    asrSetting: emptyAsrSetting(),
    ttsSetting: emptyTtsSetting(),
    availableVoices: [],
    defaultLocale: 'zh-CN',
  }
}

export function getRealFileUrl(fileUrl: string) {
  if (!fileUrl)
    return ''
  if (fileUrl.startsWith('http://') || fileUrl.startsWith('https://') || fileUrl.startsWith('data:'))
    return fileUrl
  if (!fileUrl.startsWith('/api'))
    return `/api${fileUrl.startsWith('/') ? fileUrl : `/${fileUrl}`}`
  return fileUrl
}
