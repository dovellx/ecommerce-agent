import { v4 as uuidv4 } from 'uuid'
import type {
  OperatorItem,
  UIWorkflow,
  WorkflowComponent,
  WorkflowEdge,
  WorkflowInfo,
  WorkflowNode,
} from './workflow-types'

export function shortUuid(): string {
  return uuidv4().replace(/-/g, '')
}

export function buildUiWorkflow(workflow: WorkflowInfo): UIWorkflow {
  const nodes = (workflow.nodes || []).map((node, idx) => ({
    id: node.uuid,
    type: 'wfnode',
    data: node,
    position: {
      x: node.positionX || 60 + 260 * idx,
      y: node.positionY || 120,
    },
  }))
  const nodeIds = new Set(nodes.map((n) => n.id))
  const edges = (workflow.edges || [])
    .filter((e) => e.sourceNodeUuid && e.targetNodeUuid && nodeIds.has(e.sourceNodeUuid))
    .map((wfEdge) => ({
      id: wfEdge.uuid,
      source: wfEdge.sourceNodeUuid,
      target: wfEdge.targetNodeUuid,
      sourceHandle: wfEdge.sourceHandle || undefined,
      type: 'special',
      animated: true,
      data: wfEdge,
    }))
  return { nodes, edges }
}

export function createNewNode(
  workflow: WorkflowInfo,
  uiWorkflow: UIWorkflow,
  component: WorkflowComponent,
  position: { x: number; y: number },
  defaultModel?: { platform: string; name: string }
): WorkflowNode {
  const newNode: WorkflowNode = {
    uuid: shortUuid(),
    workflowId: workflow.id,
    workflowUuid: workflow.uuid,
    workflowComponentId: component.id,
    wfComponent: component,
    title: getComponentLabel(component.name, component.title),
    remark: component.remark || '',
    inputConfig: { user_inputs: [], ref_inputs: [] },
    nodeConfig: buildDefaultNodeConfig(workflow, component.name, defaultModel),
    outputConfig: {},
    positionX: Math.round(position.x),
    positionY: Math.round(position.y),
  }
  workflow.nodes.push(newNode)
  uiWorkflow.nodes.push({
    id: newNode.uuid,
    type: 'wfnode',
    data: newNode,
    position: { x: newNode.positionX, y: newNode.positionY },
  })
  return newNode
}

function buildDefaultNodeConfig(
  workflow: WorkflowInfo,
  compName: string,
  defaultModel?: { platform: string; name: string }
): Record<string, any> {
  const modelPlatform = defaultModel?.platform || ''
  const modelName = defaultModel?.name || ''
  switch (compName) {
    case 'Answer':
      return { model_platform: modelPlatform, model_name: modelName, prompt: '' }
    case 'Classifier':
      return {
        model_platform: modelPlatform,
        model_name: modelName,
        categories: [
          { category_uuid: shortUuid(), category_name: '分类1', target_node_uuid: '' },
          { category_uuid: shortUuid(), category_name: '分类2', target_node_uuid: '' },
        ],
      }
    case 'Switcher': {
      const startNode = workflow.nodes.find((n) => n.wfComponent?.name === 'Start')
      const firstParam = startNode?.inputConfig?.user_inputs?.[0]?.name || ''
      return {
        default_target_node_uuid: '',
        cases: [
          {
            uuid: shortUuid(),
            operator: 'and',
            target_node_uuid: '',
            conditions: [
              {
                uuid: shortUuid(),
                node_uuid: startNode?.uuid || '',
                node_param_name: firstParam,
                operator: '=',
                value: '',
              },
            ],
          },
        ],
      }
    }
    case 'Template':
      return { template: '' }
    case 'End':
      return { result: '' }
    case 'KnowledgeRetrieval':
      return {
        knowledge_base_uuid: '',
        knowledge_base_name: '',
        score: 0.6,
        top_n: 3,
        is_strict: true,
        default_response: '',
      }
    case 'KeywordExtractor':
    case 'FaqExtractor':
      return { model_platform: modelPlatform, model_name: modelName, top_n: 5 }
    case 'Google':
      return { query: '', country: 'cn', language: 'zh-cn', top_n: 5 }
    case 'HumanFeedback':
      return { tip: '' }
    case 'MailSend':
      return {
        sender_type: 1,
        cc_mails: '',
        to_mails: '',
        subject: '',
        content: '',
        smtp: { host: '', port: 465 },
        sender: { name: '', mail: '', password: '' },
      }
    case 'HttpRequest':
      return {
        method: 'GET',
        url: '',
        content_type: 'application/json',
        headers: [{ name: 'Accept', value: '*/*' }],
        params: [],
        text_body: '',
        json_body: {},
        form_data_body: [],
        form_urlencoded_body: [],
        timeout: 10,
        retry_times: 0,
        clear_html: false,
      }
    case 'Agent':
      return {
        character_uuid: '',
        model_platform: modelPlatform,
        model_name: modelName,
        prompt: '',
        enable_rag: true,
        enable_mcp: true,
        enable_web_search: false,
      }
    default:
      return {}
  }
}

export function createNewEdge(params: {
  workflow: WorkflowInfo
  uiWorkflow: UIWorkflow
  source: string
  sourceHandle: string
  target: string
}) {
  // Prevent duplicate identical edge
  const duplicate = params.workflow.edges.find(
    (e) =>
      e.sourceNodeUuid === params.source &&
      (e.sourceHandle || '') === (params.sourceHandle || '') &&
      e.targetNodeUuid === params.target
  )
  if (duplicate) return

  const wfEdge: WorkflowEdge = {
    uuid: shortUuid(),
    workflowId: params.workflow.id,
    workflowUuid: params.workflow.uuid,
    sourceNodeUuid: params.source,
    sourceHandle: params.sourceHandle || '',
    targetNodeUuid: params.target,
  }
  params.workflow.edges.push(wfEdge)
  if (params.target) {
    params.uiWorkflow.edges.push({
      id: wfEdge.uuid,
      source: wfEdge.sourceNodeUuid,
      target: wfEdge.targetNodeUuid,
      type: 'special',
      animated: true,
      sourceHandle: wfEdge.sourceHandle || undefined,
      data: wfEdge,
    })
  }
  syncBranchTargetFromEdge(params.workflow, params.source, params.sourceHandle, params.target)
}

export function upsertEdgeBySourceHandle(params: {
  workflow: WorkflowInfo
  uiWorkflow: UIWorkflow
  source: string
  sourceHandle: string
  target: string
}) {
  const existingIdx = params.workflow.edges.findIndex(
    (e) =>
      e.sourceNodeUuid === params.source && (e.sourceHandle || '') === (params.sourceHandle || '')
  )
  if (existingIdx > -1) {
    const wfEdge = params.workflow.edges[existingIdx]
    if (!params.target) {
      deleteEdgeByUuid(params.workflow, params.uiWorkflow, wfEdge.uuid)
      return
    }
    wfEdge.targetNodeUuid = params.target
    const uiIdx = params.uiWorkflow.edges.findIndex((e) => e.id === wfEdge.uuid)
    if (uiIdx > -1) params.uiWorkflow.edges.splice(uiIdx, 1)
    params.uiWorkflow.edges.push({
      id: wfEdge.uuid,
      source: wfEdge.sourceNodeUuid,
      target: wfEdge.targetNodeUuid,
      type: 'special',
      animated: true,
      sourceHandle: wfEdge.sourceHandle || undefined,
      data: wfEdge,
    })
  } else if (params.target) {
    createNewEdge(params)
  }
}

export function deleteEdgeByUuid(workflow: WorkflowInfo, uiWorkflow: UIWorkflow, edgeUuid: string) {
  const idx = workflow.edges.findIndex((e) => e.uuid === edgeUuid)
  if (idx > -1) {
    const [removed] = workflow.edges.splice(idx, 1)
    if (removed.id) {
      workflow.deleteEdges.push(removed.uuid)
    }
    syncBranchTargetFromEdge(workflow, removed.sourceNodeUuid, removed.sourceHandle, '')
  }
  const uiIdx = uiWorkflow.edges.findIndex((e) => e.id === edgeUuid)
  if (uiIdx > -1) {
    uiWorkflow.edges.splice(uiIdx, 1)
  }
}

export function deleteEdgesBySourceHandle(
  workflow: WorkflowInfo,
  uiWorkflow: UIWorkflow,
  source: string,
  sourceHandle: string
) {
  const matching = workflow.edges
    .filter((e) => e.sourceNodeUuid === source && e.sourceHandle === sourceHandle)
    .map((e) => e.uuid)
  matching.forEach((uuid) => deleteEdgeByUuid(workflow, uiWorkflow, uuid))
}

export function deleteNodeByUuid(workflow: WorkflowInfo, uiWorkflow: UIWorkflow, nodeUuid: string) {
  const connectedEdges = workflow.edges
    .filter((e) => e.sourceNodeUuid === nodeUuid || e.targetNodeUuid === nodeUuid)
    .map((e) => e.uuid)
  connectedEdges.forEach((edgeUuid) => deleteEdgeByUuid(workflow, uiWorkflow, edgeUuid))

  const idx = workflow.nodes.findIndex((n) => n.uuid === nodeUuid)
  if (idx > -1) {
    const [removed] = workflow.nodes.splice(idx, 1)
    if (removed.id) {
      workflow.deleteNodes.push(removed.uuid)
    }
  }
  const uiIdx = uiWorkflow.nodes.findIndex((n) => n.id === nodeUuid)
  if (uiIdx > -1) {
    uiWorkflow.nodes.splice(uiIdx, 1)
  }
}

function syncBranchTargetFromEdge(
  workflow: WorkflowInfo,
  sourceNodeUuid: string,
  sourceHandle: string,
  targetNodeUuid: string
) {
  const node = workflow.nodes.find((n) => n.uuid === sourceNodeUuid)
  if (!node) return
  if (node.wfComponent?.name === 'Switcher') {
    if (sourceHandle === 'default_handle') {
      node.nodeConfig.default_target_node_uuid = targetNodeUuid
    } else if (Array.isArray(node.nodeConfig.cases)) {
      node.nodeConfig.cases.forEach((c: any) => {
        if (c.uuid === sourceHandle) c.target_node_uuid = targetNodeUuid
      })
    }
  } else if (node.wfComponent?.name === 'Classifier' && Array.isArray(node.nodeConfig.categories)) {
    node.nodeConfig.categories.forEach((cat: any) => {
      if (cat.category_uuid === sourceHandle) cat.target_node_uuid = targetNodeUuid
    })
  }
}

export function getInputLabelFromParamName(
  workflow: WorkflowInfo,
  nodeUuid: string,
  nodeParamName: string
): string {
  const node = workflow.nodes.find((n) => n.uuid === nodeUuid)
  if (!node) return nodeParamName || ''
  if (node.wfComponent?.name === 'Start') {
    const input = node.inputConfig?.user_inputs?.find((i) => i.name === nodeParamName)
    return input?.title || nodeParamName || ''
  }
  return node.title || nodeParamName || ''
}

export function getOperatorDesc(operators: OperatorItem[], name: string): string {
  return operators.find((op) => op.name === name)?.desc || name
}

export function getNameByInputType(type: number): string {
  switch (type) {
    case 1:
      return '文本'
    case 2:
      return '数字'
    case 3:
      return '下拉选项'
    case 4:
      return '文件列表'
    case 5:
      return '布尔值'
    default:
      return '文本'
  }
}

export function getComponentLabel(name: string, fallback?: string): string {
  const map: Record<string, string> = {
    Start: '开始',
    End: '结束',
    Answer: '生成回答',
    Classifier: '内容分类',
    Switcher: '条件分支',
    Template: '内容模板',
    KnowledgeRetrieval: '知识检索',
    DocumentExtractor: '文档提取',
    KeywordExtractor: '关键词提取',
    FaqExtractor: 'FAQ提取',
    Google: 'Google搜索',
    HumanFeedback: '人工反馈',
    MailSend: '邮件发送',
    HttpRequest: 'HTTP请求',
    Agent: '智能体',
  }
  return map[name] || fallback || name
}

export function getIconByComponentName(name: string): string {
  switch ((name || '').toLowerCase()) {
    case 'answer':
      return 'carbon:question-answering'
    case 'classifier':
      return 'carbon:type-pattern'
    case 'knowledgeretrieval':
      return 'carbon:connect-target'
    case 'documentextractor':
      return 'carbon:ibm-knowledge-catalog-standard'
    case 'keywordextractor':
      return 'carbon:api-key'
    case 'faqextractor':
      return 'fluent-mdl2:book-answers'
    case 'switcher':
      return 'oui:logstash-if'
    case 'template':
      return 'carbon:prompt-template'
    case 'google':
      return 'ri:google-line'
    case 'humanfeedback':
      return 'covid:transmission-virus-human-transmit-2'
    case 'mailsend':
      return 'carbon:mail-all'
    case 'httprequest':
      return 'carbon:http'
    case 'agent':
      return 'carbon:bot'
    case 'end':
      return 'carbon:closed-caption'
    case 'start':
      return 'carbon:play-outline'
    default:
      return 'carbon:cube'
  }
}

export function getColorByComponentName(name: string): string {
  switch ((name || '').toLowerCase()) {
    case 'start':
      return '#1d4ed8'
    case 'end':
      return '#c2410c'
    case 'switcher':
      return '#a16207'
    case 'classifier':
      return '#6d28d9'
    case 'template':
      return '#0369a1'
    case 'answer':
      return '#15803d'
    case 'knowledgeretrieval':
      return '#0f766e'
    case 'httprequest':
      return '#334155'
    case 'agent':
      return '#4338ca'
    case 'humanfeedback':
      return '#be123c'
    default:
      return '#374151'
  }
}
