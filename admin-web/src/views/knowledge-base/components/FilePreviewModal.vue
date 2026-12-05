<script lang="ts" setup>
  import { computed, ref, watch } from 'vue'
  import { NButton, NModal } from 'naive-ui'
  import { useUser } from '@/store/modules/user'
  import documentApi from '@/api/document'

  const props = defineProps<{
    show: boolean
    fileUrl: string
    fileName: string
  }>()

  const emit = defineEmits<{
    (e: 'update:show', value: boolean): void
  }>()

  const CSV_PREVIEW_MAX_LINES = 50
  const userStore = useUser()

  const fullUrl = ref('')
  const previewKind = ref<'text' | 'embed' | 'unsupported'>('unsupported')
  const textContent = ref('')
  const truncated = ref(false)

  watch(
    () => [props.fileUrl, props.fileName],
    () => {
      textContent.value = ''
      truncated.value = false
      fullUrl.value = ''
      if (!props.fileUrl) return
      const sep = props.fileUrl.includes('?') ? '&' : '?'
      fullUrl.value = `${props.fileUrl}${sep}token=${encodeURIComponent(userStore.getToken)}`
      const ext = props.fileName.substring(props.fileName.lastIndexOf('.') + 1).toLowerCase()
      if (ext === 'txt' || ext === 'csv' || ext === 'md') {
        previewKind.value = 'text'
        documentApi
          .loadFileContent(fullUrl.value)
          .then((raw) => {
            const text = String(raw ?? '')
            if (ext !== 'csv') {
              textContent.value = text
              return
            }
            const lines = text.split('\n')
            truncated.value = lines.length > CSV_PREVIEW_MAX_LINES
            textContent.value = lines.slice(0, CSV_PREVIEW_MAX_LINES).join('\n')
          })
          .catch(() => {})
        return
      }
      if (ext === 'pdf' || ext === 'html') {
        previewKind.value = 'embed'
        return
      }
      previewKind.value = 'unsupported'
    },
    { immediate: true }
  )

  const embedMime = computed(() =>
    props.fileName.toLowerCase().endsWith('.pdf') ? 'application/pdf' : 'text/html'
  )

  function download() {
    if (!fullUrl.value) return
    const x = new window.XMLHttpRequest()
    x.open('GET', fullUrl.value, true)
    x.responseType = 'blob'
    x.onload = () => {
      const url = window.URL.createObjectURL(x.response)
      const a = document.createElement('a')
      a.href = url
      a.download = props.fileName
      a.click()
      setTimeout(() => window.URL.revokeObjectURL(url), 1000)
    }
    x.send()
  }
</script>

<template>
  <NModal
    :show="props.show"
    style="width: 85%; max-width: 1000px"
    preset="card"
    :title="`文件预览：${props.fileName}`"
    @update:show="(v: boolean) => emit('update:show', v)"
  >
    <div style="text-align: center; max-height: 640px; overflow-y: auto">
      <pre
        v-if="previewKind === 'text'"
        style="text-align: left; white-space: pre-wrap; margin: 0; font-size: 12px"
        >{{ textContent }}</pre
      >
      <div
        v-if="previewKind === 'text' && truncated"
        style="font-size: 12px; opacity: 0.6; margin-top: 8px"
      >
        仅预览前 {{ CSV_PREVIEW_MAX_LINES }} 行，完整内容请下载查看
      </div>
      <object
        v-if="previewKind === 'embed'"
        :data="fullUrl"
        width="100%"
        height="580px"
        :type="embedMime"
      >
        <p>当前浏览器不支持内嵌预览，请点击下方下载查看。</p>
      </object>
      <div v-if="previewKind === 'unsupported'" style="padding: 40px 0; opacity: 0.7">
        暂不支持在线预览该格式文件，请下载查看。
      </div>
    </div>
    <template #footer>
      <NButton type="primary" text size="small" @click="download">
        点击下载：{{ props.fileName }}
      </NButton>
    </template>
  </NModal>
</template>
