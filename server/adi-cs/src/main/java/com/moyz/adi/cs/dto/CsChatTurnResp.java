package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * C 端客服单轮 AI 对话编排响应对象（严格不暴露数据库自增 id）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsChatTurnResp {
    private CsMessageResp customerMessage;
    @Builder.Default
    private List<CsMessageResp> replyMessages = new ArrayList<>();
    private String sessionUuid;
    private String sessionStatus;
    private String intentCategory;
    private boolean faqFastHit;
    private boolean handoffSuggested;
    private boolean suggestTicket;
    private String handoffReason;
    private String skillGroup;
    private double confidenceScore;
    private double sentimentScore;
    private long elapsedMs;
}
