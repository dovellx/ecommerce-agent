package com.moyz.adi.cs.engine.faq;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * L2 高置信 FAQ 快筛命中结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FaqMatchResult {
    private boolean hit;
    private double score;
    private String matchedQuestion;
    private String answerContent;
    private String segmentUuid;
    private String kbUuid;
    private String docUuid;
    /**
     * 匹配来源：VECTOR_QA | TRGM_QA
     */
    private String matchSource;
    @Builder.Default
    private List<String> followUpQuestions = new ArrayList<>();

    public static FaqMatchResult miss() {
        return FaqMatchResult.builder().hit(false).score(0.0).build();
    }
}
