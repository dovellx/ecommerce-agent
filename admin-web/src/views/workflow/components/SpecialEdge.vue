<script lang="ts" setup>
  import { computed } from 'vue'
  import { BaseEdge, EdgeLabelRenderer, getBezierPath } from '@vue-flow/core'
  import type { EdgeProps } from '@vue-flow/core'
  import SvgIcon from '@/components/SvgIcon/index.vue'

  const props = defineProps<
    EdgeProps & {
      onDeleteEdge?: (edgeUuid: string) => void
    }
  >()

  const emit = defineEmits<{
    (e: 'deleteEdge', edgeUuid: string): void
  }>()

  const path = computed(() => getBezierPath(props))

  function removeEdge() {
    emit('deleteEdge', props.id)
    props.onDeleteEdge?.(props.id)
  }
</script>

<script lang="ts">
  export default {
    inheritAttrs: false,
  }
</script>

<template>
  <BaseEdge :path="path[0]" />
  <EdgeLabelRenderer>
    <div
      :style="{
        pointerEvents: 'all',
        position: 'absolute',
        transform: `translate(-50%, -50%) translate(${path[1]}px,${path[2]}px)`,
      }"
      class="nodrag nopan"
    >
      <div
        v-show="selected"
        class="w-6 h-6 rounded-full bg-white shadow border border-red-300 flex items-center justify-center cursor-pointer text-red-500 hover:bg-red-50"
        title="删除连线"
        @click.stop="removeEdge"
      >
        <SvgIcon icon="carbon:close" />
      </div>
    </div>
  </EdgeLabelRenderer>
</template>
