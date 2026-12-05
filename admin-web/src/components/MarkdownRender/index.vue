<script setup lang="ts">
  import { computed } from 'vue'
  import MarkdownIt from 'markdown-it'
  import mila from 'markdown-it-link-attributes'
  import hljs from 'highlight.js'
  import 'highlight.js/styles/github.css'

  interface Props {
    text?: string
  }

  const props = defineProps<Props>()

  const mdi = new MarkdownIt({
    html: false,
    linkify: true,
    breaks: true,
    highlight(code, language) {
      const validLang = !!(language && hljs.getLanguage(language))
      if (validLang) {
        return `<pre class="hljs-code-block"><code class="hljs language-${language}">${
          hljs.highlight(code, { language }).value
        }</code></pre>`
      }
      return `<pre class="hljs-code-block"><code class="hljs">${
        hljs.highlightAuto(code).value
      }</code></pre>`
    },
  })

  mdi.use(mila, { attrs: { target: '_blank', rel: 'noopener' } })

  const renderedHtml = computed(() => {
    if (!props.text) return ''
    return mdi.render(props.text)
  })
</script>

<template>
  <!-- eslint-disable-next-line vue/no-v-html -->
  <div class="admin-markdown-body" v-html="renderedHtml"></div>
</template>

<style lang="less" scoped>
  .admin-markdown-body {
    font-size: 13px;
    line-height: 1.65;
    word-break: break-word;

    :deep(p) {
      margin: 0 0 8px;
    }

    :deep(ul),
    :deep(ol) {
      padding-left: 20px;
      margin: 4px 0 8px;
    }

    :deep(code) {
      background: #f3f4f6;
      padding: 1px 5px;
      border-radius: 4px;
      font-size: 12px;
    }

    :deep(pre.hljs-code-block) {
      background: #f6f8fa;
      padding: 10px 12px;
      border-radius: 6px;
      overflow-x: auto;
      margin: 8px 0;

      code {
        background: transparent;
        padding: 0;
      }
    }

    :deep(a) {
      color: #2080f0;
      text-decoration: underline;
    }
  }
</style>
