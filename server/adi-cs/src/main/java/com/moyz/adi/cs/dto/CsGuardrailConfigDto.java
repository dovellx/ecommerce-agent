package com.moyz.adi.cs.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 客服机器人安全护栏配置 DTO（持久化到 cs_bot.guardrail_config JSONB 时严格映射为 snake_case 键）。
 */
@Data
public class CsGuardrailConfigDto {

    private Boolean enableSensitiveFilter = true;

    private Boolean strictPolicyGrounding = true;

    private List<String> sensitiveWords = new ArrayList<>();

    private List<String> forbiddenPromises = new ArrayList<>();
}
