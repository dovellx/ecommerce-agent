package com.moyz.adi.cs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import tools.jackson.databind.JsonNode;

@Data
public class CsMessageSendReq {
    /**
     * 消息类型：默认 TEXT，支持 IMAGE / AUDIO 等基础消息持久化。
     */
    private String msgType;

    @NotBlank(message = "消息内容不能为空")
    private String content;

    /**
     * 富媒体/附件载荷 JSON（可选）
     */
    private JsonNode payload;
}
