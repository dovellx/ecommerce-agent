package com.moyz.adi.cs.action;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 存储在 Redis（{@code cs:action:confirm:{actionToken}}）的待确认写操作草稿。
 * <p>
 * 仅内部持久化与校验使用，不直接原样对外暴露内部 {@code customerId}/{@code sessionId}。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsPendingActionDraft {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    private String actionToken;
    private String actionType;
    private String status;

    private Long sessionId;
    private String sessionUuid;
    private Long customerId;
    private String customerUuid;
    private String buyerId;

    private String title;
    private String summary;
    private String orderNo;

    // Risk / Escalation markers (e.g. >500 CNY refund or >7 days dispute)
    private String riskLevel;
    private boolean requiresHumanReview;
    private boolean suggestHandoff;
    private boolean suggestTicket;
    @Builder.Default
    private List<String> riskReasons = new ArrayList<>();

    // Action-specific fields
    private String afterSaleType;
    private String reason;
    private BigDecimal refundAmount;
    @Builder.Default
    private List<String> evidenceImages = new ArrayList<>();
    private String visionAssessment;

    private String receiverName;
    private String receiverPhone;
    private String shippingAddress;
    private String oldShippingAddress;

    // Lifecycle & Idempotent execution result cache
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime executedAt;
    private JsonNode resultData;
    private String executionMessage;
}
