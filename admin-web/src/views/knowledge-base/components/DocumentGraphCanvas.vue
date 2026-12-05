<script lang="ts" setup>
  import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
  import { NButton, NDivider, NFlex, NTag } from 'naive-ui'
  import cytoscape from 'cytoscape'
  import documentApi from '@/api/document'

  interface KbVertex {
    name: string
    description?: string
  }

  interface KbEdge {
    sourceName: string
    targetName: string
    description?: string
    weight?: number
  }

  const props = withDefaults(
    defineProps<{
      docUuid: string
      height?: number
    }>(),
    {
      docUuid: '',
      height: 520,
    }
  )

  const emit = defineEmits<{
    (e: 'loaded', isEmpty: boolean): void
  }>()

  const limit = 100
  const loading = ref(false)
  const containerRef = ref<HTMLElement | null>(null)
  const selectedVertex = ref<KbVertex | null>(null)
  const selectedEdge = ref<KbEdge | null>(null)
  const isEmpty = ref(false)
  let cy: any = null

  const vertexCursor = ref('')
  const edgeCursor = ref<{ source: string; target: string } | null>(null)
  const totalVertices = ref(0)
  const totalEdges = ref(0)
  const loadedVertices = ref(0)
  const loadedEdges = ref(0)
  const hasMore = computed(
    () => loadedVertices.value < totalVertices.value || loadedEdges.value < totalEdges.value
  )

  let requestSeq = 0

  async function loadGraph() {
    if (!props.docUuid) return
    const seq = ++requestSeq
    const docUuidAtRequest = props.docUuid
    loading.value = true
    try {
      const resp = await documentApi.listGraph(props.docUuid, {
        limit,
        afterVertex: vertexCursor.value || undefined,
        afterEdgeSource: edgeCursor.value?.source,
        afterEdgeTarget: edgeCursor.value?.target,
      })
      if (seq !== requestSeq || docUuidAtRequest !== props.docUuid) return
      const data = resp?.data || { vertices: [], edges: [] }
      const vertices: KbVertex[] = data.vertices || []
      const edges: KbEdge[] = data.edges || []
      totalVertices.value = data.totalVertices ?? vertices.length
      totalEdges.value = data.totalEdges ?? edges.length
      if (vertices.length > 0) {
        vertexCursor.value = vertices[vertices.length - 1].name
      }
      if (edges.length > 0) {
        const lastEdge = edges[edges.length - 1]
        edgeCursor.value = { source: lastEdge.sourceName, target: lastEdge.targetName }
      }
      appendBatch(vertices, edges)
    } catch (error: any) {
      if (seq === requestSeq) {
        window['$message']?.error(error?.message || '加载知识图谱失败')
      }
    } finally {
      loading.value = false
    }
  }

  function resetForDoc() {
    vertexCursor.value = ''
    edgeCursor.value = null
    totalVertices.value = 0
    totalEdges.value = 0
    loadedVertices.value = 0
    loadedEdges.value = 0
    selectedVertex.value = null
    selectedEdge.value = null
    cy?.$('node').remove()
    cy?.$('edge').remove()
  }

  function destroyCy() {
    requestSeq++
    cy?.destroy()
    cy = null
  }

  function initCy() {
    if (!containerRef.value) return
    cy = cytoscape({
      container: containerRef.value,
      elements: [],
      style: [
        {
          selector: 'node',
          style: {
            content: 'data(name)',
            'background-color': '#2080f0',
            color: '#1f2937',
            'font-size': 12,
            width: 32,
            height: 32,
          },
        },
        {
          selector: 'edge',
          style: {
            width: 2,
            'line-color': '#94a3b8',
            'target-arrow-color': '#94a3b8',
            'target-arrow-shape': 'triangle',
            'curve-style': 'bezier',
          },
        },
      ],
    })
  }

  function addNodes(list: { id: string; name: string; description?: string }[]) {
    if (!cy) return
    const seen = new Set<string>()
    const fresh = list.filter((n) => {
      if (seen.has(n.id) || !cy.getElementById(n.id).empty()) return false
      seen.add(n.id)
      return true
    })
    if (fresh.length === 0) return
    cy.add(fresh.map((data) => ({ group: 'nodes', data }))).on('click', (e: any) => {
      selectedVertex.value = e.target.data()
      selectedEdge.value = null
    })
  }

  function appendBatch(vertices: KbVertex[], edges: KbEdge[]) {
    if (!cy) return
    addNodes(vertices.map((v) => ({ id: v.name, name: v.name, description: v.description })))
    const edgeData = edges.map((e) => ({
      id: `${e.sourceName}>${e.targetName}`,
      source: e.sourceName,
      target: e.targetName,
      sourceName: e.sourceName,
      targetName: e.targetName,
      description: e.description,
      weight: e.weight,
    }))
    const endpointNames = [...new Set(edgeData.flatMap((e) => [e.source, e.target]))]
    addNodes(endpointNames.map((name) => ({ id: name, name })))
    if (edgeData.length > 0) {
      const freshEdges = edgeData.filter((e) => cy.getElementById(e.id).empty())
      if (freshEdges.length > 0) {
        cy.add(freshEdges.map((data) => ({ group: 'edges', data }))).on('click', (e: any) => {
          selectedVertex.value = null
          selectedEdge.value = e.target.data()
        })
      }
    }
    relayout()
    loadedVertices.value = cy.nodes().length
    loadedEdges.value = cy.edges().length
    isEmpty.value = cy.elements().length === 0
    emit('loaded', isEmpty.value)
  }

  function relayout() {
    if (!cy) return
    cy.layout({
      name: 'cose',
      animate: true,
      animationThreshold: 250,
      fit: true,
      padding: 30,
      randomize: false,
      componentSpacing: 40,
      nodeRepulsion: () => 2048,
      idealEdgeLength: () => 48,
    }).run()
  }

  watch(
    () => props.docUuid,
    (val) => {
      if (val) {
        resetForDoc()
        nextTick(() => loadGraph())
      }
    }
  )

  onMounted(() => {
    nextTick(() => {
      initCy()
      loadGraph()
    })
  })

  onUnmounted(destroyCy)
</script>

<template>
  <div class="flex gap-4">
    <div class="flex-1 flex flex-col">
      <div
        ref="containerRef"
        class="border border-gray-200 rounded bg-white"
        :style="{ height: `${height}px` }"
      ></div>
      <div v-if="totalVertices > 0" class="flex items-center gap-3 mt-2 text-xs text-gray-500">
        <span>
          已加载实体 {{ loadedVertices }} / {{ totalVertices }}，关系 {{ loadedEdges }} /
          {{ totalEdges }}
        </span>
        <NButton v-if="hasMore" size="tiny" type="info" ghost :loading="loading" @click="loadGraph">
          加载更多
        </NButton>
      </div>
    </div>
    <div
      class="w-72 border border-gray-200 rounded p-3 overflow-y-auto bg-gray-50"
      :style="{ height: `${height}px` }"
    >
      <div class="flex justify-between items-center mb-2">
        <span class="font-medium text-sm">图谱检查器</span>
        <NButton size="tiny" :loading="loading" type="info" ghost @click="relayout">
          重新布局
        </NButton>
      </div>
      <NFlex v-if="selectedVertex" vertical :size="6">
        <NDivider title-placement="left" style="margin: 8px 0">实体</NDivider>
        <div>
          <NTag type="info" size="small">{{ selectedVertex.name }}</NTag>
        </div>
        <NDivider title-placement="left" style="margin: 8px 0">实体说明</NDivider>
        <div class="text-xs whitespace-pre-wrap text-gray-700">
          {{ selectedVertex.description || '无说明' }}
        </div>
      </NFlex>
      <NFlex v-else-if="selectedEdge" vertical :size="6">
        <NDivider title-placement="left" style="margin: 8px 0">关系</NDivider>
        <div class="text-xs font-medium">
          {{ selectedEdge.sourceName }} → {{ selectedEdge.targetName }}
        </div>
        <NDivider title-placement="left" style="margin: 8px 0">关系说明</NDivider>
        <div class="text-xs whitespace-pre-wrap text-gray-700">
          {{ selectedEdge.description || '无说明' }}
        </div>
      </NFlex>
      <div v-else class="text-xs text-gray-400 mt-6">
        点击画布中的实体节点或关系连线查看详细属性。
      </div>
    </div>
  </div>
</template>
