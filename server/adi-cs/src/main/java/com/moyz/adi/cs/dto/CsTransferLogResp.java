package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsTransferLogResp {
    private String uuid;
    private String sessionUuid;
    private String fromType;
    private String fromAgentUuid;
    private String toType;
    private String toAgentUuid;
    private String toSkillGroup;
    private String reason;
    private LocalDateTime createTime;
}
