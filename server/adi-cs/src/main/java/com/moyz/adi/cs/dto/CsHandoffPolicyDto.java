package com.moyz.adi.cs.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 客服机器人转人工策略配置 DTO（持久化到 cs_bot.handoff_policy JSONB 时严格映射为 snake_case 键）。
 */
@Data
public class CsHandoffPolicyDto {

    @DecimalMin(value = "0.01", message = "低置信度阈值需大于 0")
    @DecimalMax(value = "1.00", message = "低置信度阈值不能超过 1")
    private Double lowScoreThreshold = 0.55;

    @DecimalMin(value = "0.01", message = "FAQ 快筛阈值需大于 0")
    @DecimalMax(value = "1.00", message = "FAQ 快筛阈值不能超过 1")
    private Double faqFastThreshold = 0.88;

    @Min(value = 1, message = "连续点踩次数阈值至少为 1")
    private Integer maxConsecutiveDislikes = 2;

    private Boolean enableSentimentHandoff = true;

    @DecimalMin(value = "1", message = "大额退款人工复核门槛需大于 0")
    private BigDecimal highValueRefundThreshold = new BigDecimal("500");

    private List<String> explicitKeywords = new ArrayList<>();
}
