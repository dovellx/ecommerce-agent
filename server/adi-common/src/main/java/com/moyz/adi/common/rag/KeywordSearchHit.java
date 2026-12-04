package com.moyz.adi.common.rag;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * PostgreSQL {@code pg_trgm} 关键词检索命中条目。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KeywordSearchHit {
    private Long segmentId;
    private String segmentUuid;
    private String kbUuid;
    private String docUuid;
    /**
     * 返回给 LLM 的正文（text 分段正文 / qa 答案正文）
     */
    private String content;
    /**
     * 实际命中的文本（qa 模式下为命中的问题原文，text 模式下可为空）
     */
    private String matchedText;
    /**
     * text | qa
     */
    private String segmentMode;
    /**
     * pg_trgm 相似度得分（0~1）
     */
    private Double score;
}
