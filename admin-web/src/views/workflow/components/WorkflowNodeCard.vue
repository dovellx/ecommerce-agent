<script lang="ts" setup>
  import { computed } from 'vue'
  import { Handle, Position } from '@vue-flow/core'
  import type { NodeProps } from '@vue-flow/core'
  import SvgIcon from '@/components/SvgIcon/index.vue'
  import type { OperatorItem, WorkflowInfo, WorkflowNode } from '../workflow-types'
  import {
    getColorByComponentName,
    getIconByComponentName,
    getInputLabelFromParamName,
    getOperatorDesc,
  } from '../workflow-util'

  const props = defineProps<
    NodeProps & {
      workflow: WorkflowInfo
      operators: OperatorItem[]
    }
  >()

  const emit = defineEmits<{
    (e: 'deleteNode', nodeUuid: string): void
  }>()

  const wfNode = computed(() => props.data as WorkflowNode)
  const compName = computed(() => wfNode.value?.wfComponent?.name || '')
  const headerColor = computed(() => getColorByComponentName(compName.value))

  function switcherCaseTop(caseIdx: number): number {
    let top = 56
    const cases = wfNode.value?.nodeConfig?.cases || []
    for (let i = 0; i < caseIdx; i++) {
      const condCount = Math.max(1, (cases[i]?.conditions || []).length)
      top += 34 + condCount * 30 + 6
    }
    return top + 14
  }

  const switcherDefaultTop = computed(() => {
    const cases = wfNode.value?.nodeConfig?.cases || []
    return switcherCaseTop(cases.length)
  })
</script>

<template>
  <div class="wf-card">
    <!-- Target handle for all non-Start nodes -->
    <Handle v-if="compName !== 'Start'" type="target" :position="Position.Left" />
    <!-- Default single source handle for non-End / non-Switcher / non-Classifier nodes -->
    <Handle
      v-if="compName !== 'End' && compName !== 'Switcher' && compName !== 'Classifier'"
      type="source"
      :position="Position.Right"
    />

    <!-- Header -->
    <div class="wf-card-header">
      <div class="wf-card-title-wrap">
        <SvgIcon
          :icon="getIconByComponentName(compName)"
          :style="{ color: headerColor, fontSize: '16px', flexShrink: 0 }"
        />
        <span class="wf-card-title" :title="wfNode.title">{{ wfNode.title }}</span>
      </div>
      <span
        v-if="compName !== 'Start'"
        class="wf-card-del"
        title="删除节点"
        @click.stop="emit('deleteNode', wfNode.uuid)"
      >
        ×
      </span>
    </div>

    <!-- Body by component type -->
    <div class="wf-card-body">
      <!-- Start -->
      <template v-if="compName === 'Start'">
        <div
          v-for="inp in wfNode.inputConfig?.user_inputs || []"
          :key="inp.uuid || inp.name"
          class="wf-pill-row"
        >
          <span class="wf-pill-key">{{ inp.name }}</span>
          <span class="wf-pill-val" :title="inp.title">{{ inp.title }}</span>
        </div>
        <div v-if="!(wfNode.inputConfig?.user_inputs || []).length" class="wf-empty-tip">
          暂无入参定义
        </div>
      </template>

      <!-- Switcher -->
      <template v-else-if="compName === 'Switcher'">
        <div
          v-for="(wfCase, idx) in wfNode.nodeConfig?.cases || []"
          :key="wfCase.uuid"
          class="wf-branch-block"
        >
          <div class="wf-branch-head">
            <span>分支 {{ Number(idx) + 1 }}</span>
            <Handle
              :id="wfCase.uuid"
              type="source"
              :position="Position.Right"
              :style="{ top: `${switcherCaseTop(Number(idx))}px` }"
            />
          </div>
          <div v-for="cond in wfCase.conditions || []" :key="cond.uuid" class="wf-cond-row">
            <span class="truncate max-w-[74px]">
              {{ getInputLabelFromParamName(workflow, cond.node_uuid, cond.node_param_name) }}
            </span>
            <span class="text-blue-600">{{ getOperatorDesc(operators, cond.operator) }}</span>
            <span class="truncate flex-1 text-gray-600">{{ cond.value }}</span>
          </div>
        </div>
        <div class="wf-branch-head wf-branch-default">
          <span>保底分支 (Else)</span>
          <Handle
            id="default_handle"
            type="source"
            :position="Position.Right"
            :style="{ top: `${switcherDefaultTop}px` }"
          />
        </div>
      </template>

      <!-- Classifier -->
      <template v-else-if="compName === 'Classifier'">
        <div class="wf-pill-row">
          <span class="wf-pill-key">模型</span>
          <span class="wf-pill-val">{{ wfNode.nodeConfig?.model_name || '未选择' }}</span>
        </div>
        <div
          v-for="(cat, idx) in wfNode.nodeConfig?.categories || []"
          :key="cat.category_uuid"
          class="wf-branch-head"
        >
          <span class="truncate">{{ cat.category_name || `分类 ${Number(idx) + 1}` }}</span>
          <Handle
            :id="cat.category_uuid"
            type="source"
            :position="Position.Right"
            :style="{ top: `${92 + Number(idx) * 34}px` }"
          />
        </div>
      </template>

      <!-- Template -->
      <template v-else-if="compName === 'Template'">
        <div class="wf-text-preview">
          {{ wfNode.nodeConfig?.template || '点击配置模板内容...' }}
        </div>
      </template>

      <!-- End -->
      <template v-else-if="compName === 'End'">
        <div class="wf-text-preview">
          {{ wfNode.nodeConfig?.result || '配置流程最终输出...' }}
        </div>
      </template>

      <!-- KnowledgeRetrieval -->
      <template v-else-if="compName === 'KnowledgeRetrieval'">
        <div class="wf-pill-row">
          <span class="wf-pill-key">知识库</span>
          <span class="wf-pill-val">
            {{
              wfNode.nodeConfig?.knowledge_base_name ||
              wfNode.nodeConfig?.knowledge_base_uuid ||
              '未选择'
            }}
          </span>
        </div>
        <div class="wf-pill-row">
          <span class="wf-pill-key">TopN / 分数</span>
          <span class="wf-pill-val">
            {{ wfNode.nodeConfig?.top_n ?? 3 }} / {{ wfNode.nodeConfig?.score ?? 0.6 }}
          </span>
        </div>
      </template>

      <!-- HttpRequest -->
      <template v-else-if="compName === 'HttpRequest'">
        <div class="wf-pill-row">
          <span class="wf-pill-key">{{ wfNode.nodeConfig?.method || 'GET' }}</span>
          <span class="wf-pill-val">{{ wfNode.nodeConfig?.url || '未配置 URL' }}</span>
        </div>
      </template>

      <!-- Answer / KeywordExtractor / FaqExtractor -->
      <template
        v-else-if="
          compName === 'Answer' || compName === 'KeywordExtractor' || compName === 'FaqExtractor'
        "
      >
        <div class="wf-pill-row">
          <span class="wf-pill-key">模型</span>
          <span class="wf-pill-val">{{ wfNode.nodeConfig?.model_name || '未选择' }}</span>
        </div>
        <div v-if="wfNode.nodeConfig?.prompt" class="wf-text-preview">
          {{ wfNode.nodeConfig.prompt }}
        </div>
      </template>

      <!-- HumanFeedback -->
      <template v-else-if="compName === 'HumanFeedback'">
        <div class="wf-text-preview">
          {{ wfNode.nodeConfig?.tip || '等待人工输入反馈...' }}
        </div>
      </template>

      <!-- Agent -->
      <template v-else-if="compName === 'Agent'">
        <div class="wf-pill-row">
          <span class="wf-pill-key">模型</span>
          <span class="wf-pill-val">{{ wfNode.nodeConfig?.model_name || '跟随角色' }}</span>
        </div>
        <div class="wf-text-preview">
          {{ wfNode.nodeConfig?.prompt || wfNode.remark || '点击配置智能体节点' }}
        </div>
      </template>

      <!-- Other nodes (DocumentExtractor / Google / MailSend / Custom) -->
      <template v-else>
        <div class="wf-text-preview">
          {{ wfNode.remark || wfNode.wfComponent?.remark || compName }}
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
  .wf-card {
    width: 240px;
    background: #ffffff;
    border: 1px solid #e5e7eb;
    border-radius: 10px;
    padding: 10px 12px;
    box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
    position: relative;
  }
  .wf-card-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding-bottom: 8px;
    margin-bottom: 8px;
    border-bottom: 1px solid #f1f5f9;
  }
  .wf-card-title-wrap {
    display: flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
  }
  .wf-card-title {
    font-size: 13px;
    font-weight: 600;
    color: #111827;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .wf-card-del {
    cursor: pointer;
    color: #9ca3af;
    font-size: 16px;
    line-height: 1;
    padding: 0 4px;
  }
  .wf-card-del:hover {
    color: #ef4444;
  }
  .wf-card-body {
    display: flex;
    flex-direction: column;
    gap: 6px;
    font-size: 12px;
  }
  .wf-pill-row {
    display: flex;
    align-items: center;
    gap: 6px;
    background: #f8fafc;
    border-radius: 6px;
    padding: 4px 8px;
  }
  .wf-pill-key {
    color: #475569;
    font-weight: 500;
    flex-shrink: 0;
  }
  .wf-pill-val {
    color: #1e293b;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    flex: 1;
  }
  .wf-branch-block {
    display: flex;
    flex-direction: column;
    gap: 4px;
  }
  .wf-branch-head {
    height: 28px;
    line-height: 28px;
    background: #e2e8f0;
    border-radius: 6px;
    padding: 0 8px;
    font-weight: 500;
    color: #1e293b;
    display: flex;
    align-items: center;
  }
  .wf-branch-default {
    background: #dbeafe;
    color: #1e40af;
  }
  .wf-cond-row {
    height: 26px;
    display: flex;
    align-items: center;
    gap: 4px;
    background: #f1f5f9;
    border-radius: 5px;
    padding: 0 6px;
    font-size: 11px;
  }
  .wf-text-preview {
    background: #f8fafc;
    border-radius: 6px;
    padding: 6px 8px;
    color: #475569;
    font-size: 12px;
    line-height: 1.4;
    display: -webkit-box;
    -webkit-line-clamp: 3;
    -webkit-box-orient: vertical;
    overflow: hidden;
    word-break: break-word;
  }
  .wf-empty-tip {
    color: #9ca3af;
    text-align: center;
    padding: 4px 0;
  }
</style>
