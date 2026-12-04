package com.moyz.adi.cs.engine.postcheck;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * L4 后置置信度与安全校验结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostCheckResult {
    private String sanitizedReply;
    private boolean handoffSuggested;
    private boolean suggestTicket;
    private String handoffReason;
    private int consecutiveDislikes;
    @Builder.Default
    private List<String> triggeredRules = new ArrayList<>();
}
