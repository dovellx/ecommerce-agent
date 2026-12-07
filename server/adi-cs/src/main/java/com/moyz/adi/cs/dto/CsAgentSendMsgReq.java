package com.moyz.adi.cs.dto;

import lombok.Data;
import tools.jackson.databind.JsonNode;

@Data
public class CsAgentSendMsgReq {
    private String msgType;
    private String content;
    private JsonNode payload;
}
