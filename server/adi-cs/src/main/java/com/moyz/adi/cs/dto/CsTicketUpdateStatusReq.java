package com.moyz.adi.cs.dto;

import lombok.Data;

import java.util.List;

@Data
public class CsTicketUpdateStatusReq {

    /**
     * Target status: OPEN | ASSIGNED | IN_PROGRESS | PENDING_CUSTOMER | RESOLVED | CLOSED
     */
    private String status;

    private String remark;

    private String resolution;

    private List<String> attachments;
}
