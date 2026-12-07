<script setup lang="ts">
import { NConfigProvider } from 'naive-ui'
import { onMounted } from 'vue'
import { NaiveProvider } from '@/components/common'
import { useTheme } from '@/hooks/useTheme'
import { useLanguage } from '@/hooks/useLanguage'
import { detectBrowserLocale, useAppStore } from '@/store'

const appStore = useAppStore()
const { theme, themeOverrides } = useTheme()
const { language } = useLanguage()

onMounted(() => {
  appStore.initLocale(detectBrowserLocale() || 'zh-CN')
})
</script>

<template>
  <NConfigProvider class="h-full" :theme="theme" :theme-overrides="themeOverrides" :locale="language">
    <NaiveProvider>
      <RouterView />
    </NaiveProvider>
  </NConfigProvider>
</template>
