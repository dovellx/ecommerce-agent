package com.moyz.adi.cs.action;

import com.moyz.adi.cs.dto.CsMessageResp;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 确定性写操作确认执行响应（严格不暴露数据库自增 id）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsActionConfirmResp {
    private String actionToken;
    private String actionType;
    /**
     * EXECUTED | CANCELLED
     */
    private String status;
    private boolean idempotentReplay;
    private String sessionUuid;
    private String orderNo;
    private String message;
    private boolean requiresHumanReview;
    private boolean suggestHandoff;
    private boolean suggestTicket;
    @Builder.Default
    private List<String> riskReasons = new ArrayList<>();
    private JsonNode resultData;
    private CsMessageResp systemMessage;
    private LocalDateTime executedAt;
}
