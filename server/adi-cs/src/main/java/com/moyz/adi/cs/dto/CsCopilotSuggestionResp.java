package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 坐席 AI Copilot 辅助建议（会话摘要 + 1~3 条候选回复与引用知识）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsCopilotSuggestionResp {

    private String sessionUuid;
    private String triggerMessageUuid;
    private String summary;
    @Builder.Default
    private List<SuggestionItem> suggestions = new ArrayList<>();
    private boolean usedFastModel;
    private LocalDateTime generatedAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SuggestionItem {
        private String reply;
        private String tag;
        private double confidence;
        @Builder.Default
        private List<Map<String, Object>> refSources = new ArrayList<>();
    }
}
