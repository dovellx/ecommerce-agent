package com.moyz.adi.cs.dto;

import lombok.Data;

@Data
public class CsTicketAssignReq {

    /**
     * Target staff user UUID or agent profile UUID
     */
    private String assigneeUuid;

    private String remark;
}
