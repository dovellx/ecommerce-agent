package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsQueueStatusResp {
    private String sessionUuid;
    private String status;
    private String skillGroup;
    private int position;
    private long queueLength;
    private int estimatedWaitSeconds;
    private String assignedAgentUuid;
    private String assignedAgentName;
    private int onlineAgentCount;
    private boolean suggestTicket;
    private String reason;
}
