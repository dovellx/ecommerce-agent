package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsAgentTransferReq {
    private String targetAgentUuid;
    private String targetSkillGroup;
    private String reason;
}
