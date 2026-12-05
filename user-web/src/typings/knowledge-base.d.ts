declare namespace KnowledgeBase {
  interface Info {
    id: string
    uuid: string
    title: string
    remark: string
    isPublic: boolean
    isStrict: boolean
    starCount: number
    ownerUuid: string
    ownerName: string
    loadingRecords?: boolean
    itemCount: number
    embeddingCount: number
    ingestMaxOverlapSize: number
    ingestSplitStrategy: string
    ingestMaxSegmentSize: number
    ingestCustomSeparator: string
    ingestModelId: string
    ingestTokenEstimator: string
    retrieveMaxResults: number
    retrieveMinScore: number
    queryLlmTemperature: number
    querySystemMessage: string
    ingestModelName: string
  }
  interface InfoListResp {
    total: number
    records: Info[]
  }
  interface KbEdge {
    sourceName: string
    targetName: string
    description: string
    weight?: number
  }
  interface RefGraphEdge {
    id?: string
    startId?: string
    endId?: string
    sourceName?: string
    targetName?: string
    label?: string
    description: string
    weight?: number
  }
  interface KbVertex {
    id?: string
    name: string
    description: string
  }
  interface KbItemGraphResp {
    vertices: KbVertex[]
    edges: KbEdge[]
    totalVertices?: number
    totalEdges?: number
  }
  interface QaRecordEmbeddingRef {
    embeddingId: string
    text: string
    /** 命中的向量化单元：qa=命中问题，parent_child=命中子块；text 模式不填 */
    matchedText?: string
    /** 引用来源文档的分段模式：text | qa | parent_child */
    segmentMode?: string
  }
  interface QaRecordGraphRef {
    vertices: KbVertex[]
    edges: RefGraphEdge[]
  }
}
