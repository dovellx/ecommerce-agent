package com.moyz.adi.cs.dto;

import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 客服消息对外响应对象（严格仅暴露 uuid / sessionUuid / senderUuid，不暴露数据库自增 id）。
 */
@Data
public class CsMessageResp {
    private String uuid;
    private String sessionUuid;
    private String senderType;
    private String senderUuid;
    private String msgType;
    private String content;
    private JsonNode payload;
    private JsonNode refSources;
    private JsonNode toolCalls;
    private String feedback;
    private Boolean isHitKb;
    private BigDecimal kbTopScore;
    private LocalDateTime createTime;
}
