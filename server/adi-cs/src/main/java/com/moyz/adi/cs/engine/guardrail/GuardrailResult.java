package com.moyz.adi.cs.engine.guardrail;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * L1 前置护栏与信号探测结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GuardrailResult {
    private boolean sensitiveBlocked;
    private String sensitiveReply;

    private boolean forceHandoff;
    private String handoffReason;
    private String recommendedSkillGroup;

    /**
     * 情绪评分：[-1.0, 1.0]，<= -0.65 视为强愤怒/投诉情绪
     */
    private double sentimentScore;

    /**
     * 从文本中抽取出的结构化实体信号
     */
    private String extractedOrderNo;
    private String extractedAfterSaleNo;
    private String extractedSpuCode;

    private boolean hasDamageOrActionSignal;

    @Builder.Default
    private List<String> matchedKeywords = new ArrayList<>();
}
