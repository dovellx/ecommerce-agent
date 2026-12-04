package com.moyz.adi.common.rag;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Hybrid Search（pgvector + pg_trgm RRF + Rerank）统一召回结果对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HybridSearchResult {
    private String key;
    private String segmentUuid;
    private String kbUuid;
    private String docUuid;
    private String content;
    private String matchedQuestion;
    private String segmentMode;
    /**
     * 召回来源：VECTOR | KEYWORD | HYBRID
     */
    private String retrievalSource;
    private Double vectorScore;
    private Double keywordScore;
    private Double rrfScore;
    private Double rerankScore;
    /**
     * 归一化综合置信度（0~1）：优先 rerankScore，其次 max(vectorScore, keywordScore)
     */
    private Double confidenceScore;
}
