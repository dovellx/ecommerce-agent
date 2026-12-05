package com.moyz.adi.cs.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 管理端客服机器人完整配置响应（严格遵循 UUID-only 契约，不暴露 cs_bot.id）。
 */
@Data
public class CsBotAdminResp {

    private String uuid;

    private String name;

    private String avatar;

    private String welcomeMessage;

    private List<String> quickQuestions = new ArrayList<>();

    private String systemPrompt;

    private Long chatModelId;

    private String chatModelName;

    private String chatModelTitle;

    private Long fastModelId;

    private String fastModelName;

    private String fastModelTitle;

    private List<String> kbUuids = new ArrayList<>();

    private List<String> toolCodes = new ArrayList<>();

    private String afterSaleWorkflowUuid;

    private String afterSaleWorkflowTitle;

    private CsHandoffPolicyDto handoffPolicy;

    private CsGuardrailConfigDto guardrailConfig;

    private Boolean isDefault;

    private Boolean isEnable;

    private Long instructionCount;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
