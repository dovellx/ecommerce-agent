package com.moyz.adi.cs.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 管理端创建或更新客服机器人配置请求。
 */
@Data
public class CsBotSaveReq {

    private String uuid;

    @NotBlank(message = "机器人名称不能为空")
    @Size(max = 120, message = "机器人名称不能超过 120 字符")
    private String name;

    @Size(max = 512, message = "头像地址不能超过 512 字符")
    private String avatar;

    private String welcomeMessage;

    private List<String> quickQuestions;

    private String systemPrompt;

    private Long chatModelId;

    private Long fastModelId;

    private List<String> kbUuids;

    private List<String> toolCodes;

    @Size(max = 32, message = "售后工作流 UUID 非法")
    private String afterSaleWorkflowUuid;

    @Valid
    private CsHandoffPolicyDto handoffPolicy;

    @Valid
    private CsGuardrailConfigDto guardrailConfig;

    private Boolean isDefault;

    private Boolean isEnable;
}
