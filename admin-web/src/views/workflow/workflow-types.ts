import type { Edge, Node } from '@vue-flow/core'

export interface WorkflowComponent {
  id: string | number
  uuid: string
  name: string
  title: string
  remark: string
  displayOrder: number
  isEnable: boolean
}

export interface NodeIODefinition {
  uuid: string
  type: number
  name: string
  title: string
  required: boolean
  limit?: number
  multiple?: boolean
}

export interface NodeIORefDefinition {
  uuid: string
  name: string
  node_param_name: string
  node_uuid: string
}

export interface WorkflowNode {
  id?: string | number
  uuid: string
  workflowId?: string | number
  workflowComponentId: string | number
  title: string
  remark?: string
  inputConfig: {
    user_inputs: NodeIODefinition[]
    ref_inputs: NodeIORefDefinition[]
  }
  nodeConfig: Record<string, any>
  outputConfig?: Record<string, any>
  positionX: number
  positionY: number
  workflowUuid?: string
  wfComponent: WorkflowComponent
}

export interface WorkflowEdge {
  id?: string | number
  uuid: string
  workflowId?: string | number
  sourceNodeUuid: string
  sourceHandle: string
  targetNodeUuid: string
  workflowUuid?: string
}

export interface WorkflowInfo {
  id?: string | number
  uuid: string
  title: string
  remark: string
  isPublic: boolean
  isEnable?: boolean
  nodes: WorkflowNode[]
  edges: WorkflowEdge[]
  userId?: string | number
  userUuid?: string
  userName?: string
  createTime?: string
  deleteNodes: string[]
  deleteEdges: string[]
}

export interface UIWorkflow {
  nodes: Node[]
  edges: Edge[]
}

export interface OperatorItem {
  name: string
  desc: string
}

export interface WfRuntimeNode {
  id?: string | number
  uuid: string
  workflowRuntimeId?: string | number
  nodeId?: string | number
  input: Record<string, any>
  output: Record<string, any>
  status: number
  statusRemark?: string
  createTime?: string
  duration?: number | null
  metadata?: Record<string, any> | null
  wfComponent?: WorkflowComponent
  wfRuntimeUuid?: string
  nodeUuid?: string
  nodeTitle?: string
}

export interface WfRuntime {
  id?: string | number
  uuid: string
  workflowId?: string | number
  input: Record<string, any>
  output: Record<string, any>
  status: number
  statusRemark?: string
  createTime?: string
  inputTokens?: number
  outputTokens?: number
  duration?: number
  wfUuid?: string
  nodes?: WfRuntimeNode[]
}
