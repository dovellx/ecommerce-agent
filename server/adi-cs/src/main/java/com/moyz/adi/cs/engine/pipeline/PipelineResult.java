package com.moyz.adi.cs.engine.pipeline;

import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 4 条专业电商子链路统一返回结构。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PipelineResult {
    private String replyText;
    @Builder.Default
    private List<CardAttachment> cards = new ArrayList<>();
    private double confidenceScore;
    private boolean hitKb;
    private double kbTopScore;
    @Builder.Default
    private List<Map<String, Object>> refSources = new ArrayList<>();
    private boolean requiresHumanReview;
    private boolean suggestHandoff;
    private boolean suggestTicket;
    private String handoffReason;
    private String skillGroup;
    private String resolvedOrderNo;

    @Data
    @AllArgsConstructor
    public static class CardAttachment {
        private CsMessageTypeEnum msgType;
        private ObjectNode payload;
    }
}
